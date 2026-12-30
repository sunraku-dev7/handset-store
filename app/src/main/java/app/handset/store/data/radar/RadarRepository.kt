package app.handset.store.data.radar

import kotlinx.coroutines.CancellationException
import app.handset.store.data.repo.GithubPage
import app.handset.store.data.repo.ReleaseLink
import app.handset.store.data.repo.LinkHost
import app.handset.store.data.remote.PlayStore
import app.handset.store.data.local.HandsetDao
import app.handset.store.data.local.RadarRepoEntity
import app.handset.store.data.model.EffortLevel
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.model.TrustTier
import app.handset.store.data.model.UpgradeCategory
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.remote.FdroidApp
import app.handset.store.data.remote.FdroidPage
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import android.os.Build
import app.handset.store.data.repo.ReleaseAssetNames
import java.util.Locale

enum class RadarSourceKind(val label: String) {
    GITHUB("GITHUB"),
    GITLAB("GITLAB"),
    CODEBERG("CODEBERG"),
    FDROID("F-DROID"),
    IZZY("IZZYONDROID"),
    WEB("WEB"),
    APKMIRROR("APKMIRROR"),
    PLAY(LinkHost.PLAY.label),
}

@Serializable
data class RadarBackupEntry(
    val name: String,
    val repoUrl: String,
    val packageName: String = "",
    val includePreReleases: Boolean = false,
    val assetFilter: String = "",
)

data class RadarDiscoveryPreset(
    val name: String,
    val author: String,
    val repoUrl: String,
    val packageName: String,
    val description: String,
)

/**
 * Custom upstream repository tracker (Radar): resolves APK releases directly from
 * GitHub, GitLab, Codeberg, and F-Droid repositories without a central server.
 */
class RadarRepository(private val dao: HandsetDao, private val play: PlayStore) {
    private val json = HttpClientProvider.json

    val discoveryPresets: List<RadarDiscoveryPreset> = listOf(
        RadarDiscoveryPreset("Obtainium", "ImranR98", "https://github.com/ImranR98/Obtainium", "dev.imranr.obtainium", "Get Android app updates straight from release pages"),
        RadarDiscoveryPreset("Image Toolbox", "T8RIN", "https://github.com/T8RIN/ImageToolbox", "ru.tech.imageresizershrinker", "All-in-one Material You image editor, OCR, and PDF converter"),
        RadarDiscoveryPreset("RikkaHub", "rikkahub", "https://github.com/rikkahub/rikkahub", "me.rerere.rikkahub", "Native multi-LLM chat client with MCP support"),
        RadarDiscoveryPreset("Fossify File Manager", "FossifyOrg", "https://github.com/FossifyOrg/File-Manager", "org.fossify.filemanager", "Clean open-source file manager without ads"),
        RadarDiscoveryPreset("Grayjay", "futo-org", "https://github.com/futo-org/grayjay-android", "com.futo.platformplayer", "Creator-first streaming app following channels across platforms"),
        RadarDiscoveryPreset("Breezy Weather", "breezy-weather", "https://github.com/breezy-weather/breezy-weather", "org.breezyweather", "Material weather companion powered by open providers"),
        RadarDiscoveryPreset("Seal", "JunkFood02", "https://github.com/JunkFood02/Seal", "com.junkfood.seal", "yt-dlp powered media downloader for Android"),
        RadarDiscoveryPreset("Shizuku", "RikkaApps", "https://github.com/RikkaApps/Shizuku", "moe.shizuku.privileged.api", "Use system APIs directly without root"),
    )

    fun observeRadarEntries(): Flow<List<RadarRepoEntity>> = dao.observeRadarRepos()

    fun toAppItem(e: RadarRepoEntity): HandsetAppItem {
        val slug = parseSlug(e.repoUrl) ?: e.repoUrl
        val fromPlay = detectKind(e.repoUrl) == RadarSourceKind.PLAY
        val shortAuthor = e.author.ifBlank { slug.substringBefore('/').ifBlank { "Radar" } }
        return HandsetAppItem(
            id = e.id,
            name = e.name,
            packageName = e.packageName,
            author = shortAuthor,
            summary = e.description.ifBlank { "Tracked in Radar ($slug)" },
            iconUrl = e.iconUrl,
            category = StoreCategory.UTILITY,
            upgradeCategory = UpgradeCategory.OPEN_SOURCE,
            version = e.latestVersion.ifBlank { "Latest" },
            sizeLabel = e.sizeLabel,
            // APKMirror pages are opened in a browser, so there is no repository to resolve.
            repoSlug = if (fromPlay || ApkMirror.isApkMirror(e.repoUrl)) "" else slug,
            // Names the site, or the same owner/name on GitHub, which can be someone else's, would be asked first.
            downloadUrl = e.downloadUrl.ifBlank {
                e.repoUrl.takeIf { it.startsWith("https://gitlab.com/") || it.startsWith("https://codeberg.org/") || fromPlay } ?: "#"
            },
            fileMatch = e.assetFilter,
            screenshots = emptyList(),
            replaces = emptyList(),
            replacesLabel = "",
            effort = EffortLevel.NEEDS_SIDELOAD,
            tradeoffGain = if (fromPlay) "Updates come from Google Play without an account." else "Direct upstream releases tracked privately in Radar.",
            tradeoffLoss = if (fromPlay) "Not open source, as far as we know." else "Added manually from upstream repository.",
            trustTier = if (fromPlay) TrustTier.EXTERNAL_CARTRIDGE else TrustTier.VERIFIED_SOURCE,
            signingFingerprint = "",
            savingsKey = null,
            shortCode = "rdr",
            license = if (fromPlay) "" else "Upstream",
            permissionsNote = if (fromPlay) "Downloaded from Google Play." else "Custom tracked repository.",
            cartridgeName = "Radar",
            isCurated = false,
            isRecommended = false,
        )
    }

    suspend fun addOrUpdateRepo(
        rawUrl: String,
        customName: String = "",
        customPackage: String = "",
        includePre: Boolean = false,
        assetFilter: String? = null,
    ): Result<RadarRepoEntity> = lookUp(rawUrl, customName, customPackage, includePre, assetFilter)
        .onSuccess { withContext(Dispatchers.IO) { dao.upsertRadarRepo(it) } }

    /** What following an address would give, without saving it. A null [assetFilter] keeps the one already chosen. */
    suspend fun lookUp(
        rawUrl: String,
        customName: String = "",
        customPackage: String = "",
        includePre: Boolean = false,
        assetFilter: String? = null,
    ): Result<RadarRepoEntity> = withContext(Dispatchers.IO) {
        runCatching {
            // Shared Play links carry the language and who shared them.
            val cleanUrl = normalizeRepoUrl(rawUrl).let { url -> playPackage(url)?.let { ReleaseLink(LinkHost.PLAY, it).source } ?: url }
            val kind = detectKind(cleanUrl)
            val slug = parseSlug(cleanUrl) ?: error("Invalid repository URL or owner/repo")
            val radarId = "radar:${slug.lowercase(Locale.ROOT)}"
            val existing = dao.getRadarRepos().firstOrNull { it.id == radarId }
            val filter = assetFilter?.trim() ?: existing?.assetFilter.orEmpty()
            val resolved = probeLatestRelease(kind, slug, includePre, filter)
            // The file found under another filter is not the one asked for now.
            val before = existing?.takeIf { it.assetFilter == filter }

            val name = customName.trim().ifBlank {
                existing?.name ?: resolved?.repoTitle?.ifBlank { null } ?: slug.substringAfter('/')
            }
            val author = resolved?.author?.ifBlank { null }
                ?: slug.removePrefix("apkmirror:").removePrefix("play:").substringBefore('/').ifBlank { "Upstream" }
            val defaultPackage = when (kind) {
                RadarSourceKind.FDROID, RadarSourceKind.IZZY -> slug
                RadarSourceKind.PLAY -> slug.removePrefix("play:")
                else -> ""
            }
            val packageName = customPackage.trim()
                .ifBlank { existing?.packageName.orEmpty() }
                .ifBlank { defaultPackage }
            RadarRepoEntity(
                id = existing?.id ?: radarId,
                name = name,
                author = author,
                repoUrl = cleanUrl,
                sourceKind = kind.label,
                packageName = packageName,
                latestVersion = resolved?.version?.ifBlank { null } ?: before?.latestVersion ?: "Latest",
                sizeLabel = resolved?.sizeLabel?.ifBlank { null } ?: before?.sizeLabel.orEmpty(),
                downloadUrl = resolved?.apkUrl?.ifBlank { null } ?: before?.downloadUrl?.ifBlank { null }
                    ?: cleanUrl.takeIf { kind == RadarSourceKind.APKMIRROR }.orEmpty(),
                iconUrl = resolved?.iconUrl?.ifBlank { null } ?: existing?.iconUrl.orEmpty(),
                description = resolved?.description?.ifBlank { null } ?: existing?.description.orEmpty(),
                includePreReleases = includePre,
                releaseDate = resolved?.date?.ifBlank { null } ?: existing?.releaseDate.orEmpty(),
                notes = resolved?.notes?.ifBlank { null } ?: existing?.notes.orEmpty(),
                addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                lastCheckedAt = System.currentTimeMillis(),
                assetFilter = filter,
            )
        }.onFailure { if (it is CancellationException) throw it }
    }

    suspend fun refreshAll(): Int = withContext(Dispatchers.IO) {
        val current = dao.getRadarRepos()
        if (current.isEmpty()) return@withContext 0
        coroutineScope {
            current.map { entry ->
                async {
                    val kind = RadarSourceKind.entries.firstOrNull { it.label == entry.sourceKind } ?: detectKind(entry.repoUrl)
                    val slug = parseSlug(entry.repoUrl) ?: return@async false
                    val probe = probeLatestRelease(kind, slug, entry.includePreReleases, entry.assetFilter) ?: return@async false
                    val next = entry.copy(
                        latestVersion = probe.version.ifBlank { entry.latestVersion },
                        sizeLabel = probe.sizeLabel.ifBlank { entry.sizeLabel },
                        downloadUrl = probe.apkUrl.ifBlank { entry.downloadUrl },
                        iconUrl = probe.iconUrl.ifBlank { entry.iconUrl },
                        description = probe.description.ifBlank { entry.description },
                        releaseDate = probe.date.ifBlank { entry.releaseDate },
                        notes = probe.notes.ifBlank { entry.notes },
                        lastCheckedAt = System.currentTimeMillis(),
                    )
                    // It may have been removed while this was looking it up.
                    if (dao.getRadarRepos().none { it.id == entry.id }) return@async false
                    dao.upsertRadarRepo(next)
                    true
                }
            }.awaitAll().count { it }
        }
    }

    /** Puts back what was just removed. */
    suspend fun restore(entry: RadarRepoEntity) = withContext(Dispatchers.IO) { dao.upsertRadarRepo(entry) }

    suspend fun removeRepo(id: String) = withContext(Dispatchers.IO) {
        dao.deleteRadarRepo(id)
    }

    suspend fun fillPackageNameIfBlank(id: String, packageName: String) = withContext(Dispatchers.IO) {
        if (packageName.isBlank()) return@withContext
        val existing = dao.getRadarRepos().firstOrNull { it.id == id } ?: return@withContext
        if (existing.packageName.isBlank()) {
            dao.upsertRadarRepo(existing.copy(packageName = packageName))
        }
    }

    suspend fun importJson(raw: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val list = json.decodeFromString<List<RadarBackupEntry>>(raw)
            var count = 0
            list.forEach { item ->
                if (addOrUpdateRepo(item.repoUrl, item.name, item.packageName, item.includePreReleases, item.assetFilter).isSuccess) {
                    count++
                }
            }
            count
        }
    }

    private data class ProbeResult(
        val version: String,
        val apkUrl: String,
        val sizeLabel: String,
        val date: String,
        val notes: String,
        val description: String = "",
        val iconUrl: String = "",
        val repoTitle: String = "",
        val author: String = "",
    )

    private suspend fun probeLatestRelease(
        kind: RadarSourceKind,
        slug: String,
        includePre: Boolean,
        filter: String,
    ): ProbeResult? = when (kind) {
        RadarSourceKind.GITHUB -> probeGitHub(slug, includePre, filter)
        RadarSourceKind.CODEBERG -> probeCodeberg(slug, includePre, filter)
        RadarSourceKind.GITLAB -> probeGitLab(slug, filter)
        RadarSourceKind.FDROID -> probeFDroid { FdroidPage.read(slug) }
        RadarSourceKind.IZZY -> probeFDroid { FdroidPage.readIzzy(slug) }
        RadarSourceKind.WEB -> null
        RadarSourceKind.APKMIRROR -> probeApkMirror(slug.removePrefix("apkmirror:"), includePre)
        RadarSourceKind.PLAY -> probePlay(slug.removePrefix("play:"))
    }

    private suspend fun probePlay(packageName: String): ProbeResult? = try {
        play.offers(listOf(packageName)).firstOrNull()?.entry?.let {
            ProbeResult(it.latestVersion, it.downloadUrl, it.sizeLabel, it.releaseDate, it.notes, it.description, it.iconUrl, it.name, it.author)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private suspend fun probeApkMirror(path: String, includePre: Boolean): ProbeResult? = runCatching {
        val xml = HttpClientProvider.fetchAbsoluteText(ApkMirror.feedUrl(path))
        ApkMirror.parseFeed(xml, includePre)?.let {
            ProbeResult(
                version = it.version,
                apkUrl = it.pageUrl,
                sizeLabel = "",
                date = it.date,
                notes = "",
                description = "Tracked on APKMirror. Downloads open in your browser.",
                repoTitle = path.substringAfter('/').replace('-', ' ').replaceFirstChar { c -> c.uppercase() },
            )
        }
    }.getOrNull()

    private suspend fun githubReleases(slug: String): JsonArray =
        json.decodeFromString(HttpClientProvider.fetchAbsoluteText("https://api.github.com/repos/$slug/releases?per_page=10"))

    private suspend fun pageFile(slug: String, filter: String): Pair<String, String>? =
        runInterruptible(Dispatchers.IO) { GithubPage.release(slug) }?.let { (tag, files) ->
            val best = pickBestName(files.map { it.name }, filter)
            files.firstOrNull { it.name == best }?.let { tag to it.url }
        }

    /**
     * The newest version of a GitHub project and its file for this phone, or null when it has none. Asks the web page
     * first, so that a search through many projects leaves the API's hourly questions alone. Throws when GitHub did not answer.
     */
    suspend fun newestFile(url: String): Pair<String, String>? {
        val slug = parseSlug(url) ?: return null
        val release = try {
            runInterruptible(Dispatchers.IO) { GithubPage.release(slug) } ?: return null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        release?.second?.let { files ->
            val best = pickBestName(files.map { it.name }, "")
            files.firstOrNull { it.name == best }?.let { return release.first to it.url }
        }
        // The newest release may be for computers only, with the app in an older one.
        githubReleases(slug).map { it.jsonObject }.forEach { one ->
            if (one["draft"]?.jsonPrimitive?.booleanOrNull == true || one["prerelease"]?.jsonPrimitive?.booleanOrNull == true) return@forEach
            val file = pickBestAsset(one["assets"]?.jsonArray.orEmpty().map { it.jsonObject }, "") ?: return@forEach
            return one["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty() to file["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        }
        return null
    }

    private suspend fun probeGitHub(slug: String, includePre: Boolean, filter: String): ProbeResult? = runCatching {
        val parts = slug.split("/")
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1]
        val arr = try {
            githubReleases(slug)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (refused: Exception) {
            // The page knows only finished releases, so an older one would take the place of a beta.
            if (includePre) throw refused
            val (tag, file) = pageFile(slug, filter) ?: return null
            return ProbeResult(tag, file, sizeLabel = "", date = "", notes = "", iconUrl = "https://github.com/$owner.png?size=160", repoTitle = repo)
        }
        val chosen = arr.firstOrNull { el ->
            val obj = el.jsonObject
            val draft = obj["draft"]?.jsonPrimitive?.booleanOrNull == true
            val pre = obj["prerelease"]?.jsonPrimitive?.booleanOrNull == true
            !draft && (includePre || !pre) && pickBestAsset(obj["assets"]?.jsonArray.orEmpty().map { it.jsonObject }, filter) != null
        }?.jsonObject ?: return null

        val tag = chosen["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val notes = chosen["body"]?.jsonPrimitive?.contentOrNull.orEmpty().take(1500)
        val date = chosen["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty().take(10)
        val assets = chosen["assets"]?.jsonArray.orEmpty().map { it.jsonObject }
        val apkAsset = pickBestAsset(assets, filter)
        val url = apkAsset?.get("browser_download_url")?.jsonPrimitive?.contentOrNull.orEmpty()
        val sizeBytes = apkAsset?.get("size")?.jsonPrimitive?.longOrNull ?: 0L
        val avatar = "https://github.com/$owner.png?size=160"

        ProbeResult(
            version = tag.ifBlank { "Latest" },
            apkUrl = url,
            sizeLabel = formatBytes(sizeBytes),
            date = date,
            notes = notes,
            iconUrl = avatar,
            repoTitle = repo,
        )
    }.getOrNull()

    private suspend fun probeCodeberg(slug: String, includePre: Boolean, filter: String): ProbeResult? = runCatching {
        val resp = HttpClientProvider.client.get("https://codeberg.org/api/v1/repos/$slug/releases?limit=8") {
            header("User-Agent", "HandsetStore/1.0")
        }
        if (!resp.status.isSuccess()) return null
        val arr = json.decodeFromString<JsonArray>(resp.bodyAsText())
        val chosen = arr.firstOrNull { el ->
            val obj = el.jsonObject
            val pre = obj["prerelease"]?.jsonPrimitive?.booleanOrNull == true
            (includePre || !pre) && pickBestAsset(obj["assets"]?.jsonArray.orEmpty().map { it.jsonObject }, filter) != null
        }?.jsonObject ?: return null
        val tag = chosen["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val assets = chosen["assets"]?.jsonArray.orEmpty().map { it.jsonObject }
        val apkAsset = pickBestAsset(assets, filter)
        val url = apkAsset?.get("browser_download_url")?.jsonPrimitive?.contentOrNull.orEmpty()
        val sizeBytes = apkAsset?.get("size")?.jsonPrimitive?.longOrNull ?: 0L
        ProbeResult(
            version = tag.ifBlank { "Latest" },
            apkUrl = url,
            sizeLabel = formatBytes(sizeBytes),
            date = chosen["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty().take(10),
            notes = chosen["body"]?.jsonPrimitive?.contentOrNull.orEmpty().take(1500),
            repoTitle = slug.substringAfter('/'),
        )
    }.getOrNull()

    private suspend fun probeGitLab(slug: String, filter: String): ProbeResult? = runCatching {
        val encoded = java.net.URLEncoder.encode(slug, "UTF-8")
        val resp = HttpClientProvider.client.get("https://gitlab.com/api/v4/projects/$encoded/releases?per_page=5")
        if (!resp.status.isSuccess()) return null
        val arr = json.decodeFromString<JsonArray>(resp.bodyAsText())
        val chosen = arr.firstOrNull()?.jsonObject ?: return null
        val tag = chosen["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val links = chosen["assets"]?.jsonObject?.get("links")?.jsonArray.orEmpty().map { it.jsonObject }
        val url = links.firstOrNull {
            val n = it["name"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase(Locale.ROOT)
            val u = it["direct_asset_url"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase(Locale.ROOT)
            (n.endsWith(".apk") || u.endsWith(".apk")) && (n.contains(filter, true) || u.contains(filter, true))
        }?.get("direct_asset_url")?.jsonPrimitive?.contentOrNull.orEmpty()
        ProbeResult(
            version = tag.ifBlank { "Latest" },
            apkUrl = url,
            sizeLabel = "",
            date = chosen["released_at"]?.jsonPrimitive?.contentOrNull.orEmpty().take(10),
            notes = chosen["description"]?.jsonPrimitive?.contentOrNull.orEmpty().take(1500),
            repoTitle = slug.substringAfter('/'),
        )
    }.getOrNull()

    private suspend fun probeFDroid(read: suspend () -> FdroidApp?): ProbeResult? = runCatching {
        read()?.let { page ->
            ProbeResult(
                version = page.file.versionTag.ifBlank { "Latest" },
                apkUrl = page.file.downloadUrl,
                sizeLabel = page.sizeLabel,
                date = "",
                notes = page.news,
                description = page.about,
                iconUrl = page.icon,
                repoTitle = page.name,
            )
        }
    }.getOrNull()

    private fun pickBestAsset(assets: List<JsonObject>, filter: String): JsonObject? {
        val best = pickBestName(assets.map { it["name"]?.jsonPrimitive?.contentOrNull.orEmpty() }, filter) ?: return null
        return assets.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull == best }
    }

    private fun pickBestName(names: List<String>, filter: String): String? {
        val apps = names.filter {
            val n = it.lowercase(Locale.ROOT)
            n.contains(filter, ignoreCase = true) &&
                ((n.endsWith(".apk") && !ReleaseAssetNames.isLinuxPackage(n)) || n.endsWith(".apks") || n.endsWith(".xapk") || n.endsWith(".apkm"))
        }
        return bestFile(apps, Build.SUPPORTED_ABIS.orEmpty().toList())
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }

    companion object {
        internal fun bestFile(files: List<String>, phone: List<String>): String? {
            // F-Droid flavors can ship under a different package name, so use the regular build when both
            // exist, unless the F-Droid one is all this phone can run.
            val regular = files.filter { "fdroid" !in it.lowercase(Locale.ROOT) && "huawei" !in it.lowercase(Locale.ROOT) }
            val pool = if (regular.any { cpuFit(it, phone) > 0 }) regular else files
            return pool.maxByOrNull { cpuFit(it, phone) }
        }

        /** How well a file suits a phone: made for its processor, then for every processor, then for another. */
        internal fun cpuFit(file: String, phone: List<String>): Int {
            val cpus = ReleaseAssetNames.cpus(file)
            return when {
                phone.firstOrNull() in cpus -> 3
                cpus.isEmpty() -> 2
                phone.any { it in cpus } -> 1
                else -> 0
            }
        }

        fun normalizeRepoUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            return when {
                trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
                trimmed.count { it == '/' } == 1 && '.' !in trimmed -> "https://github.com/$trimmed"
                else -> "https://$trimmed"
            }
        }

        private fun playPackage(url: String): String? =
            if (url.startsWith("https://play.google.com/store/apps/details?")) ApkMirror.playPackage(url) else null

        fun detectKind(url: String): RadarSourceKind {
            val lower = url.lowercase(Locale.ROOT)
            return when {
                ApkMirror.isApkMirror(url) -> RadarSourceKind.APKMIRROR
                playPackage(url) != null -> RadarSourceKind.PLAY
                "apt.izzysoft.de" in lower -> RadarSourceKind.IZZY
                "github.com" in lower -> RadarSourceKind.GITHUB
                "gitlab.com" in lower -> RadarSourceKind.GITLAB
                "codeberg.org" in lower -> RadarSourceKind.CODEBERG
                "f-droid.org" in lower -> RadarSourceKind.FDROID
                else -> RadarSourceKind.WEB
            }
        }

        fun parseSlug(url: String): String? {
            ApkMirror.appPath(url)?.let { return "apkmirror:$it" }
            playPackage(url)?.let { return "play:$it" }
            val clean = url.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
            val lower = clean.lowercase(Locale.ROOT)
            if ("apt.izzysoft.de" in lower) {
                return clean.replace("/index/apk/", "/packages/").substringAfterLast("/packages/", "").substringBefore('/').takeIf { it.isNotBlank() }
            }
            if ("f-droid.org" in lower) {
                return clean.substringAfterLast("/packages/", "").substringBefore('/').takeIf { it.isNotBlank() }
            }
            val path = clean.substringAfter('/', "")
            val segs = path.split('/').filter { it.isNotBlank() }
            // Projects on GitLab can sit in groups inside groups. A dash ends the name.
            if (lower.startsWith("gitlab.com/") && segs.size > 2) return segs.takeWhile { it != "-" }.joinToString("/")
            if (segs.size >= 2) return "${segs[0]}/${segs[1]}"
            if (!clean.contains('.') && clean.count { it == '/' } == 1) return clean
            return null
        }
    }
}
