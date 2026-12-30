package app.handset.store.data.repo

import java.net.UnknownHostException
import java.net.Inet6Address
import java.io.IOException
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.withTimeoutOrNull
import app.handset.store.data.network.BackupDns
import app.handset.store.BuildConfig
import app.handset.store.data.network.HttpClientProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Readable text and links pulled from a shared blog post or web page. */
data class WebPageContent(
    val url: String,
    val host: String,
    val title: String,
    val text: String,
)

/**
 * Fetches any public article or web page shared to Handset and pulls out its readable text
 * alongside resolved outbound app links (GitHub, GitLab, Codeberg, F-Droid, IzzyOnDroid, Google Play).
 */
object WebPageApps {
    private const val MOST_BYTES = 3L * 1024 * 1024
    private const val MOST_HOPS = 6
    private const val MOST_WORDS = 100_000
    private val anyUrl = Regex("""https?://[^\s<>"')\]]+""", RegexOption.IGNORE_CASE)

    private val scriptOrNav = Regex("""<(script|style|noscript|svg|nav)\b[^>]*>.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val headComment = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
    private val articleTag = Regex("""<article\b[^>]*>(.*?)</article>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val mainTag = Regex("""<main\b[^>]*>(.*?)</main>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val bodyTag = Regex("""<body\b[^>]*>(.*?)</body>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ogTitle = Regex("""<meta\b[^>]*?(?:property|name)=["'](?:og:title|twitter:title)["'][^>]*?content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ogTitleRev = Regex("""<meta\b[^>]*?content=["']([^"']+)["'][^>]*?(?:property|name)=["'](?:og:title|twitter:title)["']""", RegexOption.IGNORE_CASE)
    private val titleTag = Regex("""<title\b[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val anchorTag = Regex("""<a\b([^>]*)>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val hrefAttr = Regex("""\bhref\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
    private val blockBreak = Regex("""</?(?:p|div|li|tr|h[1-6]|br|section|blockquote|dd|dt)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val anyTag = Regex("""<[^>]+>""")
    private val hiddenPlay = Regex("""play\.google\.com[\\/]+store[\\/]+apps[\\/]+details[^"'<>\s]{0,80}?\bid(?:=|\\u003[dD])([A-Za-z]\w*(?:\.\w+)+)""")
    private val multiSpace = Regex("""[ \t\u00A0]+""")
    private val multiNewline = Regex("""\n{3,}""")
    private val htmlNumEntity = Regex("""&#(x?)([0-9a-fA-F]+);""")

    private val web: OkHttpClient by lazy {
        HttpClientProvider.imageOkHttpClient.newBuilder()
            .callTimeout(6, TimeUnit.SECONDS)
            .dns { host -> publicOnly(host, BackupDns.lookup(host)) }
            // Followed by hand in [open], so no address is contacted before it was checked.
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /** First web page URL inside [text] that isn't Reddit, a standalone forge release, or a single Play Store link. */
    fun findUrl(text: String): String? = anyUrl.findAll(text)
        .map { it.value.trimEnd('.', ',', ';', ':', '!', '?', '*') }
        .firstOrNull { url ->
            !AppsInText.isFromReddit(url) &&
                ReleaseLink.read(url) == null &&
                SwapFinder.packageIn(url) == null &&
                isPublicWebUrl(url)
        }

    fun hostOf(url: String): String = runCatching {
        URI(url).host.orEmpty().lowercase(Locale.ROOT).removePrefix("www.")
    }.getOrDefault("")

    suspend fun read(text: String, subjectHint: String = ""): WebPageContent? = withTimeoutOrNull(12_000) { fetch(text, subjectHint) }

    private suspend fun fetch(text: String, subjectHint: String): WebPageContent? = try {
        runInterruptible(Dispatchers.IO) {
            val target = findUrl(text) ?: return@runInterruptible null
            open(target, web).use { response ->
                if (!response.isSuccessful) return@runInterruptible null
                val finalUrl = response.request.url.toString()
                val type = response.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (type.isNotEmpty() && "html" !in type && "text/plain" !in type && "xml" !in type) {
                    return@runInterruptible null
                }
                val source = response.body.source()
                if (source.request(MOST_BYTES)) return@runInterruptible null
                extract(source.readUtf8(), finalUrl, subjectHint)
            }
        }
    } catch (stopped: CancellationException) {
        throw stopped
    } catch (_: Exception) {
        null
    }

    /** A shared link may forward to a router or another device at home, so every step has to be a public address. */
    internal fun open(start: String, client: OkHttpClient): Response {
        var url = start
        repeat(MOST_HOPS) {
            if (!isPublicWebUrl(url)) throw IOException("Not a public address")
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (compatible; HandsetStore/${BuildConfig.VERSION_NAME})")
                .header("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9")
                .build()
            val response = client.newCall(request).execute()
            if (!response.isRedirect) return response
            url = response.use { it.request.url.resolve(it.header("Location").orEmpty()) }?.toString() ?: throw IOException("Leads nowhere")
        }
        throw IOException("Too many redirects")
    }

    /** A public name can still point into the home network. */
    internal fun publicOnly(host: String, addresses: List<InetAddress>): List<InetAddress> =
        if (addresses.any(::isPrivate)) throw UnknownHostException("Private address: $host") else addresses

    private fun isPrivate(ip: InetAddress) = ip.isAnyLocalAddress || ip.isLoopbackAddress || ip.isSiteLocalAddress ||
        ip.isLinkLocalAddress || ip.isMulticastAddress || ip is Inet6Address && ip.address[0].toInt() and 0xfe == 0xfc

    /** Pure parser that turns HTML (or plain text) and its base URL into structured links + prose. */
    internal fun extract(raw: String, pageUrl: String, subjectHint: String = ""): WebPageContent {
        val rawTitle = ogTitle.find(raw)?.groupValues?.get(1)
            ?: ogTitleRev.find(raw)?.groupValues?.get(1)
            ?: titleTag.find(raw)?.groupValues?.get(1)
            ?: subjectHint
        val cleanTitle = decodeEntities(rawTitle)
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { hostOf(pageUrl) }

        // Teasers for other stories are articles too. The longest one is the story, unless most of the page is outside it.
        val main = mainTag.find(raw)?.groupValues?.get(1).orEmpty()
        val mainRegion = articleTag.findAll(raw).map { it.groupValues[1] }.maxByOrNull { it.length }?.takeIf { it.length > 200 && it.length * 3 > main.length }
            ?: main.takeIf { it.length > 200 }
            ?: bodyTag.find(raw)?.groupValues?.get(1)
            ?: raw

        val cleaned = mainRegion
            .replace(headComment, " ")
            .replace(scriptOrNav) { match -> if (match.groupValues[1].equals("nav", ignoreCase = true)) " " else hiddenPlayLinks(match.value) }

        val baseUri = runCatching { URI(pageUrl) }.getOrNull()
        val withUnwrappedLinks = anchorTag.replace(cleaned) { match ->
            val attrs = match.groupValues[1]
            val innerText = decodeEntities(match.groupValues[2].replace(anyTag, " ")).trim()
            val href = hrefAttr.find(attrs)?.let { m ->
                m.groupValues[1].ifEmpty { m.groupValues[2] }.ifEmpty { m.groupValues[3] }
            }?.let { decodeEntities(it).trim() }.orEmpty()
            val resolved = resolveLink(href, baseUri)
            when {
                resolved.isNotEmpty() && innerText.isNotEmpty() -> " $innerText\n$resolved\n"
                resolved.isNotEmpty() -> "\n$resolved\n"
                else -> " $innerText "
            }
        }

        val plain = withUnwrappedLinks
            .replace(blockBreak) { hiddenPlayLinks(it.value) + "\n" }
            .replace(anyTag) { hiddenPlayLinks(it.value) }
            .let(::decodeEntities)
            .replace(multiSpace, " ")
            .replace(Regex(""" *\n *"""), "\n")
            .replace(multiNewline, "\n\n")
            .trim()
            .take(MOST_WORDS)

        return WebPageContent(
            url = pageUrl,
            host = hostOf(pageUrl),
            title = cleanTitle.take(160),
            text = AppsInText.withoutReddit(plain),
        )
    }

    /** Many blogs draw their Play Store buttons from a script or an attribute, where the slashes are escaped. */
    private fun hiddenPlayLinks(code: String): String {
        if ("play.google.com" !in code) return " "
        return hiddenPlay.findAll(code).map { it.groupValues[1] }.distinct()
            .joinToString("", prefix = " ") { "\nhttps://play.google.com/store/apps/details?id=$it\n" }
    }

    internal fun resolveLink(href: String, baseUri: URI?): String {
        if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript:", ignoreCase = true) ||
            href.startsWith("mailto:", ignoreCase = true) || href.startsWith("tel:", ignoreCase = true)
        ) {
            return ""
        }
        val candidate = runCatching {
            val raw = URI(href)
            if (raw.isAbsolute) raw else baseUri?.resolve(raw)
        }.getOrNull()?.toString() ?: return ""
        return unwrapRedirect(candidate)
    }

    internal fun unwrapRedirect(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val host = uri.host.orEmpty().lowercase(Locale.ROOT)
        val path = uri.path.orEmpty()
        val query = uri.rawQuery.orEmpty()
        val wrappedParam = when {
            (host == "www.google.com" || host == "google.com") && path == "/url" -> queryParam(query, "q") ?: queryParam(query, "url")
            host == "l.facebook.com" || host == "lm.facebook.com" -> queryParam(query, "u")
            host == "l.instagram.com" -> queryParam(query, "u")
            host == "out.reddit.com" -> queryParam(query, "url")
            SwapFinder.packageIn(url) != null || ReleaseLink.read(url) != null -> null
            // Shops and trackers wrap the store's address in their own.
            else -> query.split('&').mapNotNull { queryParam(it, it.substringBefore('=')) }
                .firstOrNull { SwapFinder.packageIn(it) != null || ReleaseLink.read(it) != null }
        }
        return wrappedParam?.takeIf { it.startsWith("https://") || it.startsWith("http://") || it.startsWith("market://") } ?: url
    }

    private fun queryParam(rawQuery: String, name: String): String? {
        if (rawQuery.isEmpty()) return null
        return rawQuery.split('&').firstNotNullOfOrNull { pair ->
            val key = pair.substringBefore('=')
            if (key == name && '=' in pair) {
                runCatching { URLDecoder.decode(pair.substringAfter('='), "UTF-8") }.getOrNull()
            } else {
                null
            }
        }
    }

    /** Reads the address the way OkHttp does. Names are looked at again in [publicOnly], once they have an address. */
    internal fun isPublicWebUrl(raw: String): Boolean {
        val host = raw.toHttpUrlOrNull()?.host?.trimEnd('.') ?: return false
        if (host == "localhost" || listOf(".localhost", ".local", ".internal").any(host::endsWith)) return false
        val isNumber = ':' in host || host.all { it.isDigit() || it == '.' }
        return !isNumber || runCatching { !isPrivate(InetAddress.getByName(host)) }.getOrDefault(false)
    }

    internal fun decodeEntities(input: String): String {
        if ('&' !in input) return input
        val named = input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace("&ndash;", "-")
            .replace("&mdash;", "-")
        return htmlNumEntity.replace(named) { m ->
            val code = m.groupValues[2].toIntOrNull(if (m.groupValues[1].isNotEmpty()) 16 else 10)
            if (code != null && code in 32..0x10FFFF) String(Character.toChars(code)) else m.value
        }
    }
}
