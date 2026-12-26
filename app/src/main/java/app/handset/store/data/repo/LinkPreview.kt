package app.handset.store.data.repo

import kotlinx.serialization.json.JsonArray
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.network.HttpClientProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

data class LinkInfo(
    val title: String,
    val description: String,
    val screenshots: List<String>,
    val author: String = "",
    val icon: String = "",
    /** An APK from a recent release, "" when there is none, null when it could not be checked. */
    val apk: String? = null,
    val packageName: String = "",
    /** The tags the project gives itself. */
    val topics: String = "",
)

/** Reads the name, description and screenshots behind a source or F-Droid link. */
object LinkPreview {
    private const val MAX_SHOTS = 6
    private val hosts = setOf("github.com", "gitlab.com", "codeberg.org", "f-droid.org")

    /** The host and path of a supported https link, such as `github.com` and `owner/repo`. */
    fun target(link: String): Pair<String, String>? = runCatching {
        val uri = URI(link.trim())
        val host = uri.host.lowercase(Locale.ROOT).removePrefix("www.")
        if (uri.scheme != "https" || host !in hosts) return null
        val parts = uri.path.split('/').filter { it.isNotBlank() }
        val path = if (host == "f-droid.org") {
            parts.getOrNull(parts.indexOf("packages") + 1)?.takeIf { "packages" in parts }
        } else {
            parts.takeIf { it.size >= 2 }?.take(2)?.joinToString("/")?.removeSuffix(".git")
        }
        path?.let { host to it }
    }.getOrNull()

    private val markdownImage = Regex("""!\[[^\]]*]\(\s*<?([^)\s>]+)""")
    private val htmlImage = Regex("""<img[^>]+src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val shotName = Regex("screenshot|screen_|/screens?/|preview|phonescreenshots", RegexOption.IGNORE_CASE)

    /** Images in a readme that look like screenshots, as full https links. Badges and logos are left out. */
    fun readmeImages(markdown: String, base: String): List<String> =
        (markdownImage.findAll(markdown) + htmlImage.findAll(markdown))
            .map { it.groupValues[1] }
            .mapNotNull { runCatching { URI(base).resolve(it.replace(" ", "%20")).toString() }.getOrNull() }
            .filter { it.startsWith("https://") && shotName.containsMatchIn(it) && "shields.io" !in it && !it.endsWith(".svg") }
            // A file page on GitHub is not the picture itself.
            .map { it.replace(Regex("""github\.com/([^/]+/[^/]+)/blob/"""), "raw.githubusercontent.com/$1/") }
            .distinct()
            .take(MAX_SHOTS)
            .toList()

    /** The newest APK among a list of releases, from the GitHub or Codeberg API. */
    fun apkIn(releases: String): String? = runCatching {
        Json.parseToJsonElement(releases).jsonArray
            .flatMap { it.jsonObject["assets"]!!.jsonArray }
            .map { it.jsonObject.string("name") }
            .firstOrNull { it.endsWith(".apk", ignoreCase = true) }.orEmpty()
    }.getOrNull()

    // The store listing icon first, then the launcher icon from the largest folder.
    private val iconFiles = listOf(
        "(^|/)metadata/(android/)?en-US/images/icon\\.(png|webp|jpg)$",
        "(^|/)src/main/ic_launcher-playstore\\.png$",
        "(^|/)src/main/res/(mipmap|drawable)-xxxhdpi[^/]*/ic_launcher\\.(png|webp)$",
        "(^|/)src/main/res/(mipmap|drawable)-xxhdpi[^/]*/ic_launcher\\.(png|webp)$",
        "(^|/)src/main/res/(mipmap|drawable)-xhdpi[^/]*/ic_launcher\\.(png|webp)$",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    /** The app's own icon among a repository's files, or null when it keeps none as a picture. */
    fun iconIn(paths: List<String>): String? =
        iconFiles.firstNotNullOfOrNull { wanted -> paths.filter(wanted::containsMatchIn).minByOrNull { it.length } }

    /** The file paths in a git tree from the GitHub or Codeberg API. */
    private fun treePaths(body: String): List<String> = runCatching {
        parseObject(body)["tree"]!!.jsonArray.map { it.jsonObject.string("path") }
    }.getOrDefault(emptyList())

    // Narrow kinds come first, so they win a tie.
    private val categoryWords = listOf(
        StoreCategory.MANGA to "manga|manhwa|manhua|comics?|webtoon",
        StoreCategory.ANIME to "anime|myanimelist|anilist",
        StoreCategory.BROWSERS to "browser",
        StoreCategory.MUSIC to "music|podcast|songs?|lyrics|spotify|audio player",
        StoreCategory.MEDIA to "video|youtube|media player|gallery|photos?|camera|movies?|iptv|stream",
        StoreCategory.READING to "e-?books?|epub|pdf|books?|rss|news",
        StoreCategory.HEALTH to "health|fitness|workout|sleep|meditat|diet|calorie",
        StoreCategory.EDUCATION to "learn|study|flashcard|dictionary|math|education",
        StoreCategory.PRIVACY to "privacy|encrypt|vpn|firewall|password|2fa|authenticator|tracker|ad-?block|security",
        StoreCategory.SOCIAL to "social|chat|messag|matrix|mastodon|telegram|reddit|forum|fediverse|e-?mail",
        StoreCategory.DEVELOPMENT to "developer|terminal|code editor|git\\b|ssh|compiler|debug",
        StoreCategory.CUSTOMIZATION to "launcher|icon pack|wallpaper|widget|customi[sz]|keyboard",
        StoreCategory.PRODUCTIVITY to "notes?\\b|note-taking|to-?do|tasks?|calendar|productivity|office|habit|clipboard|timer",
        StoreCategory.UTILITY to "file manager|utility|backup|cleaner|installer|scanner|qr",
    ).map { (category, words) -> category to Regex("\\b(?:$words)", RegexOption.IGNORE_CASE) }

    /** The category the project's own words point to, or null when they say nothing useful. */
    fun category(info: LinkInfo): StoreCategory? {
        // Tags are chosen on purpose, so they count twice.
        val text = "${info.title} ${info.description} ${info.topics} ${info.topics}"
        return categoryWords.map { (category, words) -> category to words.findAll(text).count() }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }?.first
    }

    /** Null when the link is not supported or its page cannot be read. */
    suspend fun fetch(link: String, onBasic: (LinkInfo) -> Unit = {}): LinkInfo? {
        val (host, path) = target(link) ?: return null
        return try {
            when (host) {
                "github.com" -> github(path, onBasic)
                "gitlab.com" -> gitlab(path)
                "codeberg.org" -> codeberg(path, onBasic)
                else -> fdroid(path)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun text(url: String) = HttpClientProvider.fetchAbsoluteText(url)

    private suspend fun textOrNull(url: String): String? = try {
        text(url)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun JsonObject.string(key: String): String =
        this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content.orEmpty()

    private fun JsonObject.owner(key: String): String = (this["owner"] as? JsonObject)?.string(key).orEmpty()

    private fun JsonObject.topics(): String =
        (this["topics"] as? JsonArray)?.joinToString(" ") { it.jsonPrimitive.content }.orEmpty()

    private fun parseObject(body: String) = Json.parseToJsonElement(body).jsonObject

    /** The `og:` value a page declares for link previews. */
    private fun meta(page: String, name: String) = Regex("""<meta[^>]+property="og:$name"[^>]+content="([^"]*)"""")
        .find(page)?.groupValues?.get(1).orEmpty()
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

    /** A repository's description, read from its public page. */
    fun githubDescription(page: String, path: String): String {
        val text = meta(page, "description")
        // GitHub fills the gap with its own sentence when a project has no description.
        if (text.startsWith("Contribute to ")) return ""
        val suffix = " - $path"
        return if (text.endsWith(suffix, ignoreCase = true)) text.dropLast(suffix.length) else text
    }

    /** Used when the API refuses: it allows 60 requests an hour per network. The APK stays unchecked. */
    private suspend fun githubPage(path: String, readme: String?): LinkInfo {
        val page = text("https://github.com/$path")
        val base = "https://raw.githubusercontent.com/$path/HEAD/"
        val owner = path.substringBefore('/')
        return LinkInfo(
            path.substringAfter('/'), githubDescription(page, path),
            readme?.let { readmeImages(it, base) }.orEmpty(),
            author = owner, icon = "https://github.com/$owner.png",
        )
    }

    // Store listings kept in the repository are the best screenshots.
    private suspend fun listedShots(path: String): List<String> =
        textOrNull("https://api.github.com/repos/$path/contents/fastlane/metadata/android/en-US/images/phoneScreenshots")
            ?.let { body ->
                runCatching {
                    Json.parseToJsonElement(body).jsonArray.map { it.jsonObject.string("download_url") }
                        .filter { it.startsWith("https://") }.take(MAX_SHOTS)
                }.getOrNull()
            }.orEmpty()

    /** Screenshots for a listed GitHub project that shipped without any. */
    suspend fun shots(path: String): List<String> = listedShots(path).ifEmpty {
        val base = "https://raw.githubusercontent.com/$path/HEAD/"
        textOrNull(base + "README.md")?.let { readmeImages(it, base) }.orEmpty()
    }

    // The requests run side by side, and the name is shown before the slower ones finish.
    private suspend fun github(path: String, onBasic: (LinkInfo) -> Unit): LinkInfo = coroutineScope {
        val base = "https://raw.githubusercontent.com/$path/HEAD/"
        val readme = async { textOrNull(base + "README.md") }
        val listed = async { listedShots(path) }
        val release = async { textOrNull("https://api.github.com/repos/$path/releases?per_page=5") }
        val tree = async { textOrNull("https://api.github.com/repos/$path/git/trees/HEAD?recursive=1") }
        val repo = textOrNull("https://api.github.com/repos/$path")?.let(::parseObject)
        if (repo == null) {
            listed.cancel()
            release.cancel()
            tree.cancel()
            return@coroutineScope githubPage(path, readme.await())
        }
        val basic = LinkInfo(
            repo.string("name"), repo.string("description"), emptyList(),
            author = repo.owner("login"), icon = repo.owner("avatar_url"), topics = repo.topics(),
        )
        onBasic(basic)
        val shots = listed.await().ifEmpty { readme.await()?.let { readmeImages(it, base) }.orEmpty() }
        // Without one in the files, the owner's picture stays.
        val icon = tree.await()?.let { iconIn(treePaths(it)) }?.let { base + it.replace(" ", "%20") }
        basic.copy(screenshots = shots, icon = icon ?: basic.icon, apk = release.await()?.let(::apkIn))
    }

    private suspend fun gitlab(path: String): LinkInfo {
        val project = parseObject(text("https://gitlab.com/api/v4/projects/${URLEncoder.encode(path, "UTF-8")}"))
        val readme = project.string("readme_url").replace("/-/blob/", "/-/raw/")
        val shots = if (readme.isBlank()) emptyList() else textOrNull(readme)?.let { readmeImages(it, readme) }.orEmpty()
        val namespace = project["namespace"] as? JsonObject
        val icon = project.string("avatar_url")
            .ifBlank { namespace?.string("avatar_url").orEmpty() }
            .let { if (it.startsWith("/")) "https://gitlab.com$it" else it }
        return LinkInfo(
            project.string("name"), project.string("description"), shots,
            author = namespace?.string("name").orEmpty(), icon = icon, topics = project.topics(),
        )
    }

    private suspend fun codeberg(path: String, onBasic: (LinkInfo) -> Unit): LinkInfo = coroutineScope {
        val release = async { textOrNull("https://codeberg.org/api/v1/repos/$path/releases?limit=5") }
        val repo = parseObject(text("https://codeberg.org/api/v1/repos/$path"))
        val branch = repo.string("default_branch").ifBlank { "main" }
        val base = "https://codeberg.org/$path/raw/branch/$branch/"
        val basic = LinkInfo(
            repo.string("name"), repo.string("description"), emptyList(),
            author = repo.owner("login"), icon = repo.owner("avatar_url"), topics = repo.topics(),
        )
        onBasic(basic)
        val tree = async { textOrNull("https://codeberg.org/api/v1/repos/$path/git/trees/$branch?recursive=true&per_page=1000") }
        val shots = textOrNull(base + "README.md")?.let { readmeImages(it, base) }.orEmpty()
        val icon = tree.await()?.let { iconIn(treePaths(it)) }?.let { base + it.replace(" ", "%20") }
        basic.copy(screenshots = shots, icon = icon ?: basic.icon, apk = release.await()?.let(::apkIn))
    }

    private suspend fun fdroid(pkg: String): LinkInfo {
        val base = "https://f-droid.org/en/packages/$pkg/"
        val page = text(base)
        val title = meta(page, "title").substringBefore(" | F-Droid")
        require(title.isNotBlank())
        return LinkInfo(
            title, meta(page, "description"), readmeImages(page, base),
            icon = meta(page, "image"), apk = "$pkg.apk", packageName = pkg,
        )
    }
}
