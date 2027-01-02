package app.handset.store.data.repo

import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.Dispatchers
import app.handset.store.data.model.HandsetAppItem
import kotlinx.serialization.json.JsonArray
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.remote.PlayPage
import io.ktor.client.request.head
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
    /** Where that APK is, when its host says so. */
    val apkUrl: String = "",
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
        val path = when {
            host == "f-droid.org" ->
                parts.getOrNull(parts.indexOf("packages") + 1)?.takeIf { "packages" in parts }
            host == "gitlab.com" ->
                parts.takeWhile { it != "-" }.takeIf { it.size >= 2 }?.joinToString("/")?.removeSuffix(".git")
            else ->
                parts.takeIf { it.size >= 2 }?.take(2)?.joinToString("/")?.removeSuffix(".git")
        }
        path?.let { host to it }
    }.getOrNull()

    /**
     * The store app a link leads to, if any. `findListed` on the server follows the same rules.
     * A project that was renamed keeps its owner and package. The same package from another owner is a fork, which may be suggested.
     */
    fun listed(link: String, packageName: String, apps: List<HandsetAppItem>): HandsetAppItem? {
        val (host, path) = target(link) ?: return null
        val wanted = packageName.ifEmpty { if (host == "f-droid.org") path else "" }
        return apps.firstOrNull { app ->
            if (app.id.startsWith("radar:")) return@firstOrNull false
            val (appHost, appPath) = target(app.page.ifEmpty { app.projectUrl }) ?: return@firstOrNull false
            val sameOwner = host == appHost && path.substringBefore('/').equals(appPath.substringBefore('/'), ignoreCase = true)
            (host == appHost && path.equals(appPath, ignoreCase = true)) ||
                (wanted.isNotEmpty() && app.packageName.equals(wanted, ignoreCase = true) &&
                    (host == "f-droid.org" || appHost == "f-droid.org" || sameOwner))
        }
    }

    private val markdownImage = Regex("""!\[([^\]]*)]\(\s*<?([^)\s>]+)""")
    private val htmlImgTag = Regex("""<img\b[^>]+>""", RegexOption.IGNORE_CASE)
    private val attrSrc = Regex("""\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val attrAlt = Regex("""\balt\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val headingLine = Regex("""^\s*(#{1,4}\s|<h[1-4]\b)""", RegexOption.IGNORE_CASE)
    private val shotHeading = Regex("""screen|preview|gallery|showcase|demo""", RegexOption.IGNORE_CASE)
    private val shotName = Regex("""screenshot|screen_|/screens?/|preview|phonescreenshots|user-attachments/assets/|user-images\.githubusercontent\.com/""", RegexOption.IGNORE_CASE)
    private val skipImage = Regex("""shields\.io|badge|trendshift|capsule-render|readme-typing-svg|skillicons\.dev|count\.getloli|ko-fi|paypal|buymeacoffee|contributors|\.svg(\?|$)|logo|banner|get-?it|ic_launcher""", RegexOption.IGNORE_CASE)

    /** Images in a readme that look like screenshots, as full https links. Badges and logos are left out. */
    fun readmeImages(markdown: String, base: String): List<String> {
        val found = LinkedHashSet<String>()
        var under = false
        for (line in markdown.lines()) {
            if (headingLine.containsMatchIn(line)) {
                under = shotHeading.containsMatchIn(line)
            }
            val candidates = sequence {
                for (m in markdownImage.findAll(line)) {
                    yield(m.groupValues[1] to m.groupValues[2])
                }
                for (tag in htmlImgTag.findAll(line)) {
                    val rawTag = tag.value
                    val src = attrSrc.find(rawTag)?.groupValues?.get(1) ?: continue
                    val alt = attrAlt.find(rawTag)?.groupValues?.get(1).orEmpty()
                    yield(alt to src)
                }
            }
            for ((alt, rawUrl) in candidates) {
                val clean = rawUrl.replace("&amp;", "&").replace(" ", "%20")
                val resolved = runCatching { URI(base).resolve(clean).toString() }.getOrNull() ?: continue
                val normalized = resolved.replace(Regex("""github\.com/([^/]+/[^/]+)/blob/"""), "raw.githubusercontent.com/$1/")
                if (!normalized.startsWith("https://")) continue
                if (skipImage.containsMatchIn(normalized)) continue
                if (under || shotName.containsMatchIn(normalized) || shotName.containsMatchIn(alt)) {
                    found += normalized
                    if (found.size >= MAX_SHOTS) return found.toList()
                }
            }
        }
        return found.toList()
    }

    private val pictureSuffix = """\.(png|jpe?g|webp)$"""
    private val treeFolders = listOf(
        Regex("""(^|/)metadata/(android/)?[^/]+/(images/)?phoneScreenshots/[^/]+$pictureSuffix""", RegexOption.IGNORE_CASE),
        Regex("""(^|/)listings/[^/]+/(graphics/)?phone-screenshots/[^/]+$pictureSuffix""", RegexOption.IGNORE_CASE),
        Regex("""(^|/)(screenshots?|screens|docs/img|docs/images)/([^/]+/)?[^/]+$pictureSuffix""", RegexOption.IGNORE_CASE),
        Regex("""(^|/)screenshot[^/]*$pictureSuffix""", RegexOption.IGNORE_CASE),
    )
    private val skipTreePath = Regex("""(^|/)(src/(androidTest|test)|node_modules|third_party|vendor)/|golden|snapshot""", RegexOption.IGNORE_CASE)
    private val digitRun = Regex("""(\d+)""")

    private fun naturalSortKey(path: String): String =
        digitRun.replace(path.lowercase(Locale.ROOT)) { it.value.padStart(6, '0') }

    // apps-zh.webp is left out when apps-en.webp is there too.
    private val otherLanguage =
        Regex("""([-_])(ar|de|es|fa|fr|hi|id|it|ja|ko|nl|pl|pt|ru|tr|uk|vi|zh)([-_][a-z]{2,4})?(?=\.[a-z]+$)""")

    /** Screenshot URLs discovered inside a repository's file tree. */
    fun treeShots(paths: List<String>, base: String): List<String> {
        val present = paths.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        val candidates = paths.filterNot { path ->
            val name = path.lowercase(Locale.ROOT)
            skipTreePath.containsMatchIn(path) ||
                (otherLanguage.containsMatchIn(name) && otherLanguage.replace(name, "$1en") in present)
        }
        for (pattern in treeFolders) {
            val matches = candidates.filter { pattern.containsMatchIn(it) }
            if (matches.isEmpty()) continue
            val preferred = matches.firstOrNull { "/en-us/" in it.lowercase(Locale.ROOT) }
                ?: matches.minWithOrNull(compareBy<String> { it.count { ch -> ch == '/' } }.thenBy { it.length })
                ?: continue
            val dir = preferred.substringBeforeLast('/', "")
            val prefix = if (dir.isEmpty()) "" else "$dir/"
            return matches
                .filter { if (prefix.isEmpty()) '/' !in it else it.startsWith(prefix) && '/' !in it.removePrefix(prefix) }
                .sortedBy(::naturalSortKey)
                .take(MAX_SHOTS)
                .map { base + it.replace(" ", "%20") }
        }
        return emptyList()
    }

    private val gradleFiles = listOf(
        "app/build.gradle.kts",
        "app/build.gradle",
        "android/app/build.gradle.kts",
        "android/app/build.gradle",
        "build.gradle.kts",
        "build.gradle",
    )
    private val appIdRegex = Regex("""\bapplicationId\s*=?\s*["']([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)["']""")
    private val namespaceRegex = Regex("""\bnamespace\s*=?\s*["']([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)["']""")

    /** Reads the Android package id from the first matching Gradle file in [paths]. */
    private suspend fun gradlePackageName(paths: List<String>, base: String): String {
        val byLower = paths.associateBy { it.lowercase(Locale.ROOT) }
        val file = gradleFiles.firstNotNullOfOrNull { target ->
            byLower[target.lowercase(Locale.ROOT)]
                ?: paths.firstOrNull { it.endsWith("/$target", ignoreCase = true) }
        } ?: return ""
        val content = textOrNull(base + file.replace(" ", "%20")) ?: return ""
        return (appIdRegex.find(content) ?: namespaceRegex.find(content))
            ?.groupValues?.getOrNull(1)
            ?.takeIf { '$' !in it }
            .orEmpty()
    }

    /** The newest APK among a list of releases, from the GitHub or Codeberg API. */
    fun apkIn(releases: String): String? = runCatching {
        Json.parseToJsonElement(releases).jsonArray
            .flatMap { it.jsonObject["assets"]!!.jsonArray }
            .map { it.jsonObject.string("name") }
            .firstOrNull { it.endsWith(".apk", ignoreCase = true) }.orEmpty()
    }.getOrNull()

    /** The address of the newest APK in the same list. Of several, the one for every phone or the smallest. */
    fun apkUrlIn(releases: String): String = runCatching {
        Json.parseToJsonElement(releases).jsonArray.firstNotNullOfOrNull { release ->
            release.jsonObject["assets"]!!.jsonArray.map { it.jsonObject }
                .filter { it.string("name").endsWith(".apk", ignoreCase = true) }
                .minByOrNull { it.string("size").toLongOrNull() ?: Long.MAX_VALUE }?.string("browser_download_url")
        }.orEmpty()
    }.getOrDefault("")

    // The store listing icon first, then the launcher icon from the largest folder. worker/src/owner.js has the same list.
    private val iconFiles = listOf(
        "(^|/)metadata/(android/)?en-US/images/icon\\.(png|webp|jpg)$",
        "(^|/)listings/en-US/(graphics/)?icon/[^/]+\\.(png|webp|jpg)$",
        "(^|/)ic_launcher-playstore\\.png$",
        "(^|/)res/(mipmap|drawable)-xxxhdpi[^/]*/(ic_launcher|app_?icon|launcher_icon)\\.(png|webp)$",
        "(^|/)res/(mipmap|drawable)-xxhdpi[^/]*/(ic_launcher|app_?icon|launcher_icon)\\.(png|webp)$",
        "(^|/)res/(mipmap|drawable)-xhdpi[^/]*/(ic_launcher|app_?icon|launcher_icon)\\.(png|webp)$",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    // For projects whose launcher icon is only a drawing in code.
    private val logoFiles = listOf(
        "^([^/]+/){0,3}(app[-_]?)?icon\\.(png|webp|svg)$",
        "^([^/]+/){0,3}(app[-_]?)?logo\\.(png|webp|svg)$",
        "(^|/)res/(mipmap|drawable)[^/]*/ic_launcher[^/]*(artwork|foreground)[^/]*\\.(png|webp)$",
        // Listings in other languages, round launcher icons, and the large copy some tools export.
        "(^|/)metadata/(android/)?[^/]+/(images/)?icon\\.(png|webp|jpg)$",
        "(^|/)ic_launcher(-web|[-_]round)?\\.(png|webp)$",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    // Bundled libraries and their samples bring icons of their own.
    private val notTheApp = Regex(
        "(^|/)(samples?|demos?|examples?|third[-_]?party|external|vendor|node_modules|jni|libs?|submodules|debug|test|androidTest|wear|tv)/",
        RegexOption.IGNORE_CASE,
    )

    /** Where most projects keep their icon, for when the list of files cannot be read. */
    private val usualIcons = listOf(
        "fastlane/metadata/android/en-US/images/icon.png",
        "metadata/en-US/images/icon.png",
        "app/src/main/ic_launcher-playstore.png",
        "app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
        "app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
        "android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
        "assets/icon.png",
        "assets/images/icon.png",
        "assets/logo.png",
        "icon.png",
        "logo.png",
    )

    /** The first picture in a readme named as an icon or logo, by its file or by the words that describe it. */
    fun readmeIcon(markdown: String, base: String): String =
        (markdownImage.findAll(markdown).map { Triple(it.range.first, it.groupValues[1], it.groupValues[2]) } +
            htmlImgTag.findAll(markdown).mapNotNull { tag ->
                attrSrc.find(tag.value)?.let { Triple(tag.range.first, attrAlt.find(tag.value)?.groupValues?.get(1).orEmpty(), it.groupValues[1]) }
            })
            .sortedBy { it.first }
            .filterNot { (_, words, link) -> notALogo.containsMatchIn(words) || notALogo.containsMatchIn(link) }
            .mapNotNull { (_, words, link) -> runCatching { words to URI(base).resolve(link.replace(" ", "%20")).toString() }.getOrNull() }
            .map { (words, link) -> words to link.replace(Regex("github\\.com/([^/]+/[^/]+)/blob/"), "raw.githubusercontent.com/$1/") }
            .firstOrNull { (words, link) ->
                link.startsWith("https://") && (logoName.containsMatchIn(link.substringBefore('?')) || logoWord.containsMatchIn(words) && pictureName.containsMatchIn(link.substringBefore('?')))
            }?.second.orEmpty()

    private val logoName = Regex("(icon|logo|ic_launcher)[^/]*\\.(png|webp|jpe?g|svg)$", RegexOption.IGNORE_CASE)
    private val logoWord = Regex("\\b(icon|logo|launcher)\\b", RegexOption.IGNORE_CASE)
    private val pictureName = Regex("\\.(png|webp|jpe?g|svg)$", RegexOption.IGNORE_CASE)
    private val notALogo = Regex("shields\\.io|badge|get-?it|skillicons|ko-fi|paypal|buymeacoffee|f-?droid|play-?store|obtainium", RegexOption.IGNORE_CASE)

    /** The app's own icon, or empty. Its owner's picture is never used, because that is a person's face. */
    private suspend fun iconFrom(paths: List<String>, base: String, project: String, readme: String?): String = coroutineScope {
        iconIn(paths, project)?.let { return@coroutineScope base + it.replace(" ", "%20") }
        if (paths.isEmpty()) {
            usualIcons.map { file -> async { (base + file).takeIf { exists(it) } } }.awaitAll().firstNotNullOfOrNull { it }
                ?.let { return@coroutineScope it }
        }
        readme?.let { readmeIcon(it, base) }.orEmpty()
    }

    /** What the app's page in F-Droid or on Google Play shows as its icon. */
    private suspend fun storeIcon(pkg: String): String {
        if (pkg.isBlank()) return ""
        val shelf = textOrNull("https://f-droid.org/en/packages/$pkg/")?.let { meta(it, "image") }.orEmpty()
        // F-Droid's own logo stands in for a missing icon.
        if (shelf.startsWith("https://") && "/assets/" !in shelf) return shelf
        return PlayPage.read(pkg)?.icon.orEmpty()
    }

    private suspend fun exists(url: String): Boolean = try {
        HttpClientProvider.client.head(url).status.isSuccess()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    /** The app's own icon among a repository's files, or null when it keeps none as a picture. */
    fun iconIn(paths: List<String>, project: String = ""): String? {
        // Some keep only a vector launcher icon, and a logo file named after the project.
        val named = project.takeIf { it.isNotBlank() }?.let {
            Regex("(^|/)${Regex.escape(it)}[-_](logo|icon)\\.(svg|png|webp)$", RegexOption.IGNORE_CASE)
        }
        val own = paths.filterNot(notTheApp::containsMatchIn)
        return (iconFiles + listOfNotNull(named) + logoFiles).firstNotNullOfOrNull { wanted ->
            own.filter(wanted::containsMatchIn).minWithOrNull(compareBy({ "src/main/" !in it }, { it.length }))
        }
    }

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

    /** Used when the API refuses: it allows 60 requests an hour per network. */
    private suspend fun githubPage(path: String, readme: String?): LinkInfo = coroutineScope {
        val newest = async { runCatching { runInterruptible(Dispatchers.IO) { GithubPage.release(path) } }.getOrNull()?.second?.firstOrNull() }
        val page = text("https://github.com/$path")
        val base = "https://raw.githubusercontent.com/$path/HEAD/"
        val owner = path.substringBefore('/')
        LinkInfo(
            path.substringAfter('/'), githubDescription(page, path),
            readme?.let { readmeImages(it, base) }.orEmpty(),
            author = owner, icon = iconFrom(emptyList(), base, path.substringAfter('/'), readme),
            // Only the newest release was looked at, so none there does not mean the project has none.
            apk = newest.await()?.name, apkUrl = newest.await()?.url.orEmpty(),
        )
    }

    private val fdroidShotAttr = Regex("""(?:href|src)\s*=\s*["']([^"']+/(?:phone|sevenInch)Screenshots/[^"']+)["']""", RegexOption.IGNORE_CASE)
    private val playShotTag = Regex("""<img\b[^>]+>""", RegexOption.IGNORE_CASE)
    private val playShotSrc = Regex("""\bsrc\s*=\s*["'](https://play-lh\.googleusercontent\.com/[^"'=]+)""", RegexOption.IGNORE_CASE)
    private val playShotAlt = Regex("""\balt\s*=\s*["']Screenshot(?:\s+image|\s+\d)""", RegexOption.IGNORE_CASE)

    fun fdroidImages(page: String, base: String): List<String> =
        fdroidShotAttr.findAll(page)
            .map { it.groupValues[1].replace("&amp;", "&").replace(" ", "%20") }
            .mapNotNull { runCatching { URI(base).resolve(it).toString() }.getOrNull() }
            .filter { it.startsWith("https://") }
            .distinct()
            .take(MAX_SHOTS)
            .toList()
            .ifEmpty { readmeImages(page, base) }

    fun playImages(page: String): List<String> =
        playShotTag.findAll(page)
            .filter { playShotAlt.containsMatchIn(it.value) }
            .mapNotNull { playShotSrc.find(it.value)?.groupValues?.get(1)?.plus("=w720") }
            .distinct()
            .take(MAX_SHOTS)
            .toList()

    private suspend fun fdroidShots(pkg: String): List<String> {
        if (pkg.isBlank()) return emptyList()
        val base = "https://f-droid.org/en/packages/$pkg/"
        return textOrNull(base)?.let { fdroidImages(it, base) }.orEmpty()
    }

    private suspend fun playShots(pkg: String): List<String> {
        if (pkg.isBlank()) return emptyList()
        return textOrNull("https://play.google.com/store/apps/details?hl=en&id=$pkg")
            ?.let(::playImages).orEmpty()
    }

    private suspend fun fallbackStoreShots(pkg: String): List<String> =
        if (pkg.isBlank()) emptyList() else fdroidShots(pkg).ifEmpty { playShots(pkg) }

    // Store listings kept in the repository are the best screenshots.
    private suspend fun listedShots(path: String): List<String> =
        textOrNull("https://api.github.com/repos/$path/contents/fastlane/metadata/android/en-US/images/phoneScreenshots")
            ?.let { body ->
                runCatching {
                    Json.parseToJsonElement(body).jsonArray.map { it.jsonObject.string("download_url") }
                        .filter { it.startsWith("https://") }.take(MAX_SHOTS)
                }.getOrNull()
            }.orEmpty()

    private suspend fun githubTreePaths(path: String): List<String> =
        textOrNull("https://api.github.com/repos/$path/git/trees/HEAD?recursive=1")?.let(::treePaths).orEmpty()

    private suspend fun gitlabTreePaths(encoded: String): List<String> =
        textOrNull("https://gitlab.com/api/v4/projects/$encoded/repository/tree?recursive=true&per_page=100")
            ?.let { body ->
                runCatching {
                    Json.parseToJsonElement(body).jsonArray.mapNotNull { el ->
                        el.jsonObject["path"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content
                    }
                }.getOrNull()
            }.orEmpty()

    private fun apkInGitlab(releases: String): String? = runCatching {
        Json.parseToJsonElement(releases).jsonArray.firstNotNullOfOrNull { rel ->
            val obj = rel.jsonObject
            val links = (obj["assets"] as? JsonObject)?.get("links") as? JsonArray
            val fromLinks = links.orEmpty().mapNotNull { linkEl ->
                val link = linkEl.jsonObject
                val u = link.string("direct_asset_url").ifBlank { link.string("url") }
                link.string("name").ifBlank { u.substringAfterLast('/') }
            }.firstOrNull { it.endsWith(".apk", ignoreCase = true) }
            fromLinks ?: Regex("""([^/\s"')]+\.apk)\b""", RegexOption.IGNORE_CASE)
                .find(obj.string("description"))?.groupValues?.get(1)
        }.orEmpty()
    }.getOrNull()

    /** Screenshots for a listed GitHub project that shipped without any. */
    suspend fun shots(path: String): List<String> {
        val base = "https://raw.githubusercontent.com/$path/HEAD/"
        return listedShots(path).ifEmpty {
            treeShots(githubTreePaths(path), base)
        }.ifEmpty {
            textOrNull(base + "README.md")?.let { readmeImages(it, base) }.orEmpty()
        }
    }

    /** Finds screenshots from the app's repository host or store page when none are stored yet. */
    suspend fun shotsFor(repoSlug: String, downloadUrl: String, packageName: String): List<String> {
        val slug = repoSlug.trim()
        val fromRepo = when {
            slug.isNotBlank() && "gitlab.com" in downloadUrl -> {
                val encoded = URLEncoder.encode(slug, "UTF-8")
                val project = textOrNull("https://gitlab.com/api/v4/projects/$encoded")?.let(::parseObject)
                val branch = project?.string("default_branch")?.ifBlank { "main" } ?: "main"
                val base = "https://gitlab.com/$slug/-/raw/$branch/"
                treeShots(gitlabTreePaths(encoded), base).ifEmpty {
                    val readme = project?.string("readme_url")?.replace("/-/blob/", "/-/raw/").orEmpty()
                    if (readme.isNotBlank()) textOrNull(readme)?.let { readmeImages(it, readme) }.orEmpty() else emptyList()
                }
            }
            slug.isNotBlank() && "codeberg.org" in downloadUrl -> {
                val repo = textOrNull("https://codeberg.org/api/v1/repos/$slug")?.let(::parseObject)
                val branch = repo?.string("default_branch")?.ifBlank { "main" } ?: "main"
                val base = "https://codeberg.org/$slug/raw/branch/$branch/"
                val paths = textOrNull("https://codeberg.org/api/v1/repos/$slug/git/trees/$branch?recursive=true&per_page=1000")
                    ?.let(::treePaths).orEmpty()
                treeShots(paths, base).ifEmpty {
                    textOrNull(base + "README.md")?.let { readmeImages(it, base) }.orEmpty()
                }
            }
            slug.count { it == '/' } == 1 && (!downloadUrl.startsWith("https://") || "github.com" in downloadUrl) ->
                shots(slug)
            else -> emptyList()
        }
        return fromRepo.ifEmpty { fallbackStoreShots(packageName) }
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
            // A team's picture is its logo.
            author = repo.owner("login"), icon = if (repo.owner("type") == "Organization") repo.owner("avatar_url") else "", topics = repo.topics(),
        )
        onBasic(basic.copy(icon = ""))
        val paths = tree.await()?.let(::treePaths).orEmpty()
        val pkg = gradlePackageName(paths, base)
        val shots = listed.await()
            .ifEmpty { treeShots(paths, base) }
            .ifEmpty { readme.await()?.let { readmeImages(it, base) }.orEmpty() }
            .ifEmpty { fallbackStoreShots(pkg) }
        val icon = iconFrom(paths, base, path.substringAfterLast('/'), readme.await())
        basic.copy(
            screenshots = shots,
            icon = icon.ifEmpty { storeIcon(pkg) }.ifEmpty { basic.icon },
            apk = release.await()?.let(::apkIn),
            apkUrl = release.await()?.let(::apkUrlIn).orEmpty(),
            packageName = pkg,
        )
    }

    private suspend fun gitlab(path: String): LinkInfo = coroutineScope {
        val encoded = URLEncoder.encode(path, "UTF-8")
        val release = async { textOrNull("https://gitlab.com/api/v4/projects/$encoded/releases") }
        val tree = async { gitlabTreePaths(encoded) }
        val project = parseObject(text("https://gitlab.com/api/v4/projects/$encoded"))
        val branch = project.string("default_branch").ifBlank { "main" }
        val base = "https://gitlab.com/$path/-/raw/$branch/"
        val paths = tree.await()
        val pkg = gradlePackageName(paths, base)
        val readme = project.string("readme_url").replace("/-/blob/", "/-/raw/")
        val shots = treeShots(paths, base)
            .ifEmpty { if (readme.isBlank()) emptyList() else textOrNull(readme)?.let { readmeImages(it, readme) }.orEmpty() }
            .ifEmpty { fallbackStoreShots(pkg) }
        val namespace = project["namespace"] as? JsonObject
        val avatar = project.string("avatar_url")
            .ifBlank { namespace?.takeIf { it.string("kind") == "group" }?.string("avatar_url").orEmpty() }
            .let { if (it.startsWith("/")) "https://gitlab.com$it" else it }
        val icon = iconFrom(paths, base, path.substringAfterLast('/'), null).ifEmpty { storeIcon(pkg) }.ifEmpty { avatar }
        LinkInfo(
            project.string("name"), project.string("description"), shots,
            author = namespace?.string("name").orEmpty(), icon = icon,
            apk = release.await()?.let(::apkInGitlab), packageName = pkg, topics = project.topics(),
        )
    }

    private suspend fun codeberg(path: String, onBasic: (LinkInfo) -> Unit): LinkInfo = coroutineScope {
        val release = async { textOrNull("https://codeberg.org/api/v1/repos/$path/releases?limit=5") }
        val repo = parseObject(text("https://codeberg.org/api/v1/repos/$path"))
        val branch = repo.string("default_branch").ifBlank { "main" }
        val base = "https://codeberg.org/$path/raw/branch/$branch/"
        val basic = LinkInfo(
            repo.string("name"), repo.string("description"), emptyList(),
            author = repo.owner("login"), topics = repo.topics(),
        )
        onBasic(basic)
        val readme = async { textOrNull(base + "README.md") }
        val tree = async { textOrNull("https://codeberg.org/api/v1/repos/$path/git/trees/$branch?recursive=true&per_page=1000") }
        val paths = tree.await()?.let(::treePaths).orEmpty()
        val pkg = gradlePackageName(paths, base)
        val shots = treeShots(paths, base)
            .ifEmpty { readme.await()?.let { readmeImages(it, base) }.orEmpty() }
            .ifEmpty { fallbackStoreShots(pkg) }
        basic.copy(
            screenshots = shots,
            icon = iconFrom(paths, base, path.substringAfterLast('/'), readme.await()).ifEmpty { storeIcon(pkg) },
            apk = release.await()?.let(::apkIn),
            apkUrl = release.await()?.let(::apkUrlIn).orEmpty(),
            packageName = pkg,
        )
    }

    private suspend fun fdroid(pkg: String): LinkInfo {
        val base = "https://f-droid.org/en/packages/$pkg/"
        val page = text(base)
        val title = meta(page, "title").substringBefore(" | F-Droid").trim()
        require(title.isNotBlank())
        val shots = fdroidImages(page, base).ifEmpty { playShots(pkg) }
        return LinkInfo(
            title, meta(page, "description"), shots,
            author = "F-Droid", icon = meta(page, "image"), apk = "$pkg.apk", packageName = pkg,
        )
    }
}
