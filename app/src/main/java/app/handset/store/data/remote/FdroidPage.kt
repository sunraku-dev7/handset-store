package app.handset.store.data.remote

import android.os.Build
import app.handset.store.data.model.ResolvedReleaseAsset
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.repo.WebSearch
import app.handset.store.data.repo.readableNotes
import app.handset.store.data.repo.sizeLabel
import io.ktor.client.request.head
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

class FdroidApp(
    val name: String,
    val about: String,
    val icon: String,
    val news: String,
    val sizeLabel: String,
    val file: ResolvedReleaseAsset,
)

/**
 * An app's public page on F-Droid or IzzyOnDroid. Their own APIs name one "suggested" file without saying which
 * processor it is for, and for apps split by processor that is often the x86 one.
 */
object FdroidPage {
    private val version = Regex("""<b>Version ([^<]+)</b>""")
    private val cpu = Regex("""package-nativecode">([^<]+)<""")
    private val apk = Regex("""href="(https://f-droid\.org/(?:repo|archive)/[^"/]+\.apk)"""")
    private val size = Regex("""(\d+(?:\.\d+)?) ([KMG])iB""")
    private val news = Regex("""new-in-version">.*?</div>\s*<div[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)

    private const val IZZY = "https://apt.izzysoft.de"
    private val izzyVersion = Regex("""^\d+'>Version (\S+)""")
    private val izzyCpus = Regex("""ABIs: ([^<]+)<""")
    private val izzyApk = Regex("""href='(/fdroid/repo/[^'/]+\.apk)'""")
    private val izzyNews = Regex("""<div class="whatsnew"><p><b>[^<]*</b></p>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)

    private class Version(val name: String, val cpus: List<String>, val url: String, val size: String = "")

    private const val REPO = "https://f-droid.org/repo/"
    // One of F-Droid's own mirrors, for when its site is slow or down.
    private const val MIRROR = "https://mirror.fcix.net/fdroid/repo/"
    private val unfinished = Regex("alpha|beta|rc|preview", RegexOption.IGNORE_CASE)
    private val namedCpus = listOf(
        "arm64-v8a" to Regex("arm64"),
        "armeabi-v7a" to Regex("""armeabi-v7a|armv7|android-arm(?!64)"""),
        "x86_64" to Regex("""x86[_-]64|android-x64"""),
        "x86" to Regex("""x86(?![_-]64)"""),
    )

    /** Null when no version there runs on this phone. */
    suspend fun read(packageName: String): FdroidApp? = firstAnswer(
        first = {
            parse(HttpClientProvider.fetchAbsoluteText("https://f-droid.org/en/packages/$packageName/"), Build.SUPPORTED_ABIS.toList())
        },
        second = { fromData(packageName) },
    )

    /** The same file on a mirror, or nothing for files F-Droid does not host. */
    fun mirrorOf(url: String): String = if (url.startsWith(REPO)) MIRROR + url.removePrefix(REPO) else ""

    /** F-Droid's build recipes and search are served apart from its site, which can take half a minute to answer. */
    private suspend fun fromData(packageName: String): FdroidApp? = coroutineScope {
        val search = async {
            attempt { WebSearch.readFdroid(HttpClientProvider.fetchAbsoluteText("https://search.f-droid.org/api/search_apps?q=$packageName")) }
                .getOrNull()?.firstOrNull { it.url.trimEnd('/').endsWith("/$packageName") }
        }
        val recipe = HttpClientProvider.fetchAbsoluteText("https://gitlab.com/fdroid/fdroiddata/-/raw/master/metadata/$packageName.yml")
        // A recipe can be ahead of what is published.
        val (build, published) = newestBuilds(recipe, Build.SUPPORTED_ABIS.toList()).firstNotNullOfOrNull { build ->
            val reply = HttpClientProvider.client.head("$MIRROR${packageName}_${build.code}.apk")
            if (reply.status.isSuccess()) build to reply else null
        } ?: run {
            search.cancel()
            return@coroutineScope null
        }
        val name = "${packageName}_${build.code}.apk"
        val bytes = published.headers["Content-Length"]?.toLongOrNull() ?: 0L
        val found = search.await()
        FdroidApp(
            name = found?.name ?: build.app,
            about = found?.about.orEmpty(),
            icon = found?.icon.orEmpty(),
            news = "",
            sizeLabel = sizeLabel(bytes),
            file = ResolvedReleaseAsset(build.version, name, REPO + name, bytes, build.cpu, "F-Droid Official"),
        )
    }

    internal class Recipe(val app: String, val version: String, val code: String, val cpu: String)

    /** The builds for this phone, the current version first. A version whose recipe does not make that clear is left out. */
    internal fun newestBuilds(recipe: String, phoneCpus: List<String>): List<Recipe> {
        fun field(name: String) = first(Regex("(?m)^$name: *(.+)$"), recipe).trim().trim('\'', '"')
        fun versionOf(build: String) = build.substringBefore('\n').trim().trim('\'', '"')
        val current = field("CurrentVersion").ifEmpty { return emptyList() }
        val app = field("Name").ifEmpty { field("AutoName") }
        val builds = recipe.split("\n  - versionName: ").drop(1).map { it.substringBefore("\n\n") }
        // Later ones are betas. Earlier ones stand in while the current one is not published yet.
        return builds.take(builds.indexOfLast { versionOf(it) == current } + 1)
            .filter { "\n    disable:" !in it && (versionOf(it) == current || !unfinished.containsMatchIn(versionOf(it))) }
            .groupBy(::versionOf).entries.reversed().take(3)
            .mapNotNull { (version, same) -> forPhone(same, phoneCpus)?.let { (code, cpu) -> Recipe(app, version, code, cpu) } }
    }

    private fun forPhone(sameVersion: List<String>, phoneCpus: List<String>): Pair<String, String>? {
        val builds = sameVersion.map { build ->
            first(Regex("""\n    versionCode: (\d+)"""), build) to namedCpus.filter { (_, rule) -> rule.containsMatchIn(build) }.map { it.first }
        }
        if (builds.any { it.first.isEmpty() }) return null
        builds.singleOrNull()?.let { (code, cpus) -> return (code to "universal").takeIf { cpus.isEmpty() || cpus.any(phoneCpus::contains) } }
        // One file for each processor, so every one has to say which.
        if (builds.any { it.second.size != 1 }) return null
        return phoneCpus.firstNotNullOfOrNull { cpu -> builds.lastOrNull { it.second[0] == cpu } }?.let { it.first to it.second[0] }
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = runCatching { block() }.onFailure { if (it is CancellationException) throw it }

    /** [second] is asked only when [first] fails or takes longer than [patience], and then whichever answers first counts. */
    internal suspend fun <T : Any> firstAnswer(patience: Long = 1_200L, first: suspend () -> T?, second: suspend () -> T?): T? = coroutineScope {
        val main = async { attempt(first) }
        withTimeoutOrNull(patience) { main.join() }
        if (main.isCompleted && main.await().isSuccess) return@coroutineScope main.await().getOrThrow()
        val other = async { attempt(second).getOrNull() }
        val early = select<T?> {
            main.onAwait { it.getOrNull() }
            other.onAwait { it }
        }
        val answer = early ?: other.await() ?: main.await().getOrThrow()
        coroutineContext.cancelChildren()
        answer
    }

    suspend fun readIzzy(packageName: String): FdroidApp? = parseIzzy(
        HttpClientProvider.fetchAbsoluteText("$IZZY/fdroid/index/apk/$packageName"),
        Build.SUPPORTED_ABIS.toList(),
    )

    internal fun parse(page: String, phoneCpus: List<String>): FdroidApp? {
        val blocks = page.split("<li class=\"package-version\"").drop(1)
        // Versions above the suggested one can be betas.
        val offered = blocks.drop(blocks.indexOfFirst { "suggested-badge" in it }.coerceAtLeast(0)).map { block ->
            Version(
                name = first(version, block),
                cpus = cpu.findAll(block).map { it.groupValues[1].trim() }.toList(),
                url = first(apk, block),
                size = size.find(block)?.let { "${it.groupValues[1]} ${it.groupValues[2]}B" }.orEmpty(),
            )
        }
        val pick = bestOf(offered, phoneCpus) ?: return null
        return app(pick, plain(meta(page, "title").substringBefore(" | F-Droid")), page, meta(page, "image"), first(news, page), "F-Droid Official")
    }

    internal fun parseIzzy(page: String, phoneCpus: List<String>): FdroidApp? {
        val offered = page.split("toggle='pkg").drop(1).map { block ->
            Version(
                name = first(izzyVersion, block),
                cpus = first(izzyCpus, block).split(',').map { it.trim() }.filter { "arm" in it || "x86" in it || "riscv" in it || "mips" in it },
                url = first(izzyApk, block).let { if (it.isEmpty()) "" else IZZY + it },
            )
        }
        val pick = bestOf(offered, phoneCpus) ?: return null
        val name = plain(page.substringAfter("<h2>", "").substringBefore("</h2>"))
        return app(pick, name, page, meta(page, "image").let { if (it.startsWith("/")) IZZY + it else it }, first(izzyNews, page), "IzzyOnDroid")
    }

    /** The first version is the one offered. An older one is taken only when nothing of the first runs here. */
    private fun bestOf(offered: List<Version>, phoneCpus: List<String>): Version? {
        val fitting = offered.filter { v -> v.url.isNotEmpty() && (v.cpus.isEmpty() || v.cpus.any(phoneCpus::contains)) }
        return fitting.filter { it.name == offered.first().name }.minByOrNull { v -> phoneCpus.indexOfFirst { it in v.cpus } }
            ?: fitting.firstOrNull()
    }

    private fun app(pick: Version, name: String, page: String, icon: String, news: String, host: String) = FdroidApp(
        name = name,
        about = plain(meta(page, "description")),
        icon = icon,
        news = readableNotes(plain(news.replace(Regex("<br ?/?>"), "\n"))),
        sizeLabel = pick.size,
        file = ResolvedReleaseAsset(
            versionTag = pick.name,
            assetName = pick.url.substringAfterLast('/'),
            downloadUrl = pick.url,
            sizeBytes = 0L,
            abiMatch = pick.cpus.singleOrNull() ?: "universal",
            hostLabel = host,
        ),
    )

    private fun first(rule: Regex, text: String) = rule.find(text)?.groupValues?.get(1).orEmpty()

    private fun meta(page: String, name: String) = first(Regex("""property="og:$name" content="([^"]*)""""), page)

    private fun plain(text: String) = text.replace("&bull;", "-").replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&#34;", "\"")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").trim()
}
