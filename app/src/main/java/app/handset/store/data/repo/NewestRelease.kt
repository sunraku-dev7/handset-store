package app.handset.store.data.repo

import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.repo.CatalogRepository.CandidateAsset
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The version in [now], read the way the catalog read [version] out of [was]. Null when the two are not named alike,
 * which is how another app from the same project shows itself (`mail-v2.0` after `calendar-v1.9`).
 */
internal fun versionNow(version: String, was: String, now: String): String? {
    val at = if (version.isBlank()) -1 else was.indexOf(version)
    if (at < 0) return null
    val before = was.take(at)
    val after = was.drop(at + version.length)
    if (now.length <= before.length + after.length || !now.startsWith(before) || !now.endsWith(after)) return null
    return now.substring(before.length, now.length - after.length).takeIf { it.trimStart('v', 'V').first().isDigit() }
}

/** The tag in `github.com/owner/name/releases/tag/…` or `…/releases/download/…/file.apk`. Empty when there is none. */
internal fun tagIn(address: String): String {
    val path = address.toHttpUrlOrNull()?.pathSegments.orEmpty()
    return when {
        path.size < 5 || path[2] != "releases" -> ""
        path[3] == "tag" -> path.drop(4).joinToString("/")
        path[3] == "download" -> path.drop(4).dropLast(1).joinToString("/")
        else -> ""
    }
}

/** GitHub's own web pages, which have no hourly limit, unlike its API. */
internal object GithubPage {
    private val file = Regex("""href="([^"]+\.apk)"""", RegexOption.IGNORE_CASE)

    /**
     * The tag and APK files of the release [wantedTag], or of the newest finished one. Null when the project has none.
     * Throws when GitHub did not answer, which says nothing about the project.
     */
    fun release(repo: String, wantedTag: String = ""): Pair<String, List<CandidateAsset>>? {
        // GitHub sends "latest" on to the release's own page, or to the list when there is no finished release.
        val tag = wantedTag.ifEmpty { read("https://github.com/$repo/releases/latest") { tagIn(it.request.url.toString()) }.orEmpty() }
        if (tag.isEmpty()) return null
        val html = read("https://github.com/$repo/releases/expanded_assets/${inAddress(tag)}") { it.body.string() } ?: return null
        return tag to files(html)
    }

    internal fun files(html: String): List<CandidateAsset> = file.findAll(html).map { found ->
        val link = found.groupValues[1]
        val url = if (link.startsWith("http")) link else "https://github.com$link"
        CandidateAsset(name = url.substringAfterLast('/'), size = 0L, url = url)
    }.distinctBy { it.url }.toList()

    private fun <T> read(url: String, use: (okhttp3.Response) -> T): T? {
        val request = okhttp3.Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36").build()
        return HttpClientProvider.downloadOkHttpClient.newCall(request).execute().use { reply ->
            if (reply.code == 404) return null
            check(reply.isSuccessful) { "HTTP ${reply.code} for $url" }
            use(reply)
        }
    }
}

/** `twitter-piko-v` of `twitter-piko-v12.19.1-arm64-v8a.apk`: the app and who patched it. */
internal fun patchedName(file: String): String? = Regex("^(.*?-v)\\d").find(file)?.groupValues?.get(1)

/** NullForge's own list of its builds. */
@Serializable
internal data class PatchedIndex(val apps: List<App> = emptyList()) {
    @Serializable
    data class App(val brands: List<Brand> = emptyList())

    @Serializable
    data class Brand(val builds: List<Build> = emptyList())

    @Serializable
    data class Build(val releaseType: String? = null, val publishedAt: String? = null, val version: String? = null, val assets: List<Asset> = emptyList())

    @Serializable
    data class Asset(
        val name: String,
        @SerialName("browser_download_url") val url: String,
        val size: Long = 0,
        val version: String? = null,
    )

    /** The newest finished build of each app by each maker, or the newest beta where there is nothing else. Same choice as `nullforge.py`. */
    fun newest(): Map<String, Patched> {
        val found = HashMap<String, Pair<Build, Patched>>()
        val order = compareBy<Build>({ it.releaseType == "stable" }, { it.publishedAt.orEmpty() })
        for (build in apps.flatMap { it.brands }.flatMap { it.builds }) {
            if (build.releaseType != "stable" && build.releaseType != "beta") continue
            build.assets.filter { it.name.endsWith(".apk") && "-module-" !in it.name }.groupBy { patchedName(it.name) }.forEach { (name, files) ->
                val version = files.first().version ?: build.version
                if (name == null || version.isNullOrBlank()) return@forEach
                if (found[name]?.let { order.compare(it.first, build) >= 0 } == true) return@forEach
                found[name] = build to Patched(version, files.map { CandidateAsset(it.name, it.size, it.url) })
            }
        }
        return found.mapValues { it.value.second }
    }
}

internal class Patched(val version: String, val files: List<CandidateAsset>)
