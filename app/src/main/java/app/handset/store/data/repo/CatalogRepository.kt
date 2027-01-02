package app.handset.store.data.repo

import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.CancellationException
import app.handset.store.HandsetApp
import java.security.MessageDigest
import android.provider.Settings
import android.annotation.SuppressLint
import app.handset.store.engine.DeviceScannerEngine
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.model.TrackerReport
import android.content.Context
import android.os.Build
import app.handset.store.BuildConfig
import app.handset.store.data.catalog.Shelf
import app.handset.store.data.local.CachedAppEntity
import app.handset.store.data.local.CartridgeEntity
import app.handset.store.data.local.PlanItemEntity
import app.handset.store.data.local.RadarRepoEntity
import app.handset.store.data.local.UserPreferences
import app.handset.store.data.local.HandsetDao
import app.handset.store.data.model.AbiChoice
import app.handset.store.data.model.AppTierDetail
import app.handset.store.data.model.CartridgeFeed
import app.handset.store.data.model.CatalogAppRecord
import app.handset.store.data.model.EffortLevel
import app.handset.store.data.model.FeedbackPromptConfig
import app.handset.store.data.model.HandsetAppItem
import io.ktor.client.request.head
import app.handset.store.data.model.HandsetOverlay
import app.handset.store.data.model.PatchChoice
import app.handset.store.data.model.MorpheCatalog
import app.handset.store.data.model.PriceEntry
import app.handset.store.data.model.ResolvedReleaseAsset
import app.handset.store.data.model.SelfUpdateReleaseInfo
import app.handset.store.data.model.StarterCollection
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.model.TrustTier
import app.handset.store.data.model.UpgradeCategory
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.remote.FdroidPage
import app.handset.store.data.remote.Prompt
import app.handset.store.data.remote.PromptFeed
import app.handset.store.data.remote.RemoteControls
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class CatalogRepository(
    private val context: Context,
    private val dao: HandsetDao,
) {
    private val json = HttpClientProvider.json
    private val play get() = (context.applicationContext as HandsetApp).play
    private val cachedDetails = ConcurrentHashMap<String, AppTierDetail>()

    // id to the APKs of its release. An empty list means the catalog link is the only one.
    private val releaseFiles = ConcurrentHashMap<String, List<CandidateAsset>>()

    // id to (added, updated). Kept in memory + a small JSON cache so the Room schema stays untouched.
    private val catalogDates = ConcurrentHashMap<String, Pair<String, String>>()
    private val datesCache: File get() = File(context.filesDir, "catalog_dates.json")
    private var datesLoaded = false

    private fun ensureCatalogDatesLoaded() = synchronized(DATES_LOCK) {
        if (!datesLoaded) {
            runCatching {
                if (datesCache.isFile) {
                    decodeCatalogDates(datesCache.readText(), json).forEach { (id, pair) -> catalogDates.putIfAbsent(id, pair) }
                }
            }
            datesLoaded = true
        }
    }

    private fun saveCatalogDates() = synchronized(DATES_LOCK) {
        // Load first, or a start without the screen would save only what it just added.
        ensureCatalogDatesLoaded()
        runCatching { writeAtomically(datesCache, encodeCatalogDates(catalogDates, json).toByteArray()) }
    }

    private fun writeAtomically(file: File, bytes: ByteArray) {
        val temp = File(file.path + ".tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(file)) file.writeBytes(bytes)
    }

    private class Extras(val choices: List<PatchChoice>, val notes: String, val needs: String, val stars: Int)

    private val extras = ConcurrentHashMap<String, Extras>()
    private val chosenBuilds = UserPreferences(context).chosenBuildsFlow

    @Volatile
    var morpheRepoSlug: String = DEFAULT_MORPHE_BUILDS_REPO

    @Volatile
    var abiPreference: AbiChoice = AbiChoice.AUTO

    private val newsBoard = NewsBoard.get(context)

    /** What the owner dashboard changes: from the signed notices, or the server when this build has no key for them. */
    private suspend fun ownerFile(path: String, deadHosts: MutableSet<String>? = null): String {
        if (newsBoard == null) {
            val hosts = if (HandsetApi.configured) listOf(HandsetApi.fileBase) else HttpClientProvider.FRESH_MIRRORS
            return HttpClientProvider.fetchWithFailover(hosts, path, deadHosts).decodeToString()
        }
        val part = when (path) {
            "catalog/approved" -> newsBoard.file("approved")
            else -> newsBoard.news()?.get(path.removeSuffix(".json"))
        }
        return checkNotNull(part) { "No notices yet" }.toString()
    }

    val hasNewsBoard: Boolean get() = newsBoard != null

    suspend fun latestNews(): News? = newsBoard?.news()?.let { json.decodeFromJsonElement(News.serializer(), it) }

    private val controlsCache: File get() = File(context.filesDir, "controls.json")
    private val remoteControls = MutableStateFlow<RemoteControls?>(null)
    @Volatile
    private var diskControls: RemoteControls? = null
    private val diskControlsLoaded = AtomicBoolean(false)

    private val votesCache: File get() = File(context.filesDir, "votes.json")
    private val remoteVotes = MutableStateFlow<Map<String, Int>?>(null)
    @Volatile
    private var diskVotes: Map<String, Int>? = null
    private val diskVotesLoaded = AtomicBoolean(false)

    private val shelf = Shelf(
        folder = context.filesDir,
        json = json,
        bundled = { context.assets.open("catalog.json").use { it.readBytes() } },
        read = { HttpClientProvider.fetchWithFailover(HttpClientProvider.SHELF_MIRRORS, it) },
    )

    private fun cachedVotes(): Map<String, Int> {
        remoteVotes.value?.let { return it }
        if (diskVotesLoaded.compareAndSet(false, true)) {
            diskVotes = runCatching { json.decodeFromString<Map<String, Int>>(votesCache.readText()) }.getOrNull()
        }
        return diskVotes.orEmpty()
    }

    private suspend fun refreshVotes(deadHosts: MutableSet<String>? = null) = withContext(Dispatchers.IO) {
        runCatching {
            val text = HttpClientProvider.fetchWithFailover(HttpClientProvider.FRESH_MIRRORS, "votes.json", deadHosts)
                .decodeToString()
            val votes = json.decodeFromString<Map<String, Int>>(text)
            writeAtomically(votesCache, text.toByteArray())
            diskVotes = votes
            diskVotesLoaded.set(true)
            remoteVotes.value = votes
        }
        Unit
    }

    private val acceptedCache: File get() = File(context.filesDir, "accepted.json")
    private val remoteAccepted = MutableStateFlow<AcceptedList?>(null)
    @Volatile
    private var diskAccepted: AcceptedList? = null
    private val diskAcceptedLoaded = AtomicBoolean(false)

    private fun cachedAccepted(): AcceptedList {
        remoteAccepted.value?.let { return it }
        if (diskAcceptedLoaded.compareAndSet(false, true)) {
            diskAccepted = runCatching { json.decodeFromString<AcceptedList>(acceptedCache.readText()) }.getOrNull()
        }
        return diskAccepted ?: AcceptedList()
    }

    /** Fetches what the owner has accepted, so it is in the store without waiting for a catalog build. */
    suspend fun refreshAccepted(deadHosts: MutableSet<String>? = null) = withContext(Dispatchers.IO) {
        if (HandsetApi.configured) {
            runCatching {
                val text = ownerFile("catalog/approved", deadHosts)
                val known = cachedAccepted().apps.associate { it.id to it.version }
                val list = json.decodeFromString<AcceptedList>(text)
                val apps = coroutineScope {
                    list.apps.map { app ->
                        async {
                            if (app.source.kind != "fdroid") return@async app
                            val pkg = app.`package`.ifBlank { app.source.`package` }
                            app.copy(version = resolveFromFdroid(pkg)?.versionTag ?: known[app.id].orEmpty())
                        }
                    }.awaitAll()
                }
                writeAtomically(acceptedCache, json.encodeToString(AcceptedList.serializer(), list.copy(apps = apps)).toByteArray())
                ensureCatalogDatesLoaded()
                apps.forEach { app ->
                    if (app.addedAt.isNotBlank()) {
                        catalogDates.putIfAbsent(app.id, app.addedAt to app.addedAt)
                    }
                }
                saveCatalogDates()
                diskAccepted = list.copy(apps = apps)
                diskAcceptedLoaded.set(true)
                remoteAccepted.value = diskAccepted
            }
        }
        Unit
    }

    private fun cachedControls(): RemoteControls {
        remoteControls.value?.let { return it }
        if (diskControlsLoaded.compareAndSet(false, true)) {
            diskControls = runCatching { json.decodeFromString<RemoteControls>(controlsCache.readText()) }.getOrNull()
        }
        return diskControls ?: RemoteControls()
    }

    /** Fetches the kill switch list. The last good copy stays in use when the host is unreachable. */
    suspend fun refreshRemoteControls(deadHosts: MutableSet<String>? = null) = withContext(Dispatchers.IO) {
        runCatching {
            val text = ownerFile("controls.json", deadHosts)
            val controls = json.decodeFromString<RemoteControls>(text)
            writeAtomically(controlsCache, text.toByteArray())
            diskControls = controls
            diskControlsLoaded.set(true)
            remoteControls.value = controls
        }
        Unit
    }

    data class MorpheRepoAsset(
        val tag: String,
        val assetName: String,
        val downloadUrl: String,
        val sizeBytes: Long,
        val sizeLabel: String,
        val repoSlug: String = DEFAULT_MORPHE_BUILDS_REPO,
    )

    val overlays: List<HandsetOverlay> by lazy {
        loadAsset("handset_overlay.json")
    }
    val bundledCatalog: List<CatalogAppRecord> by lazy {
        runCatching { loadAsset<List<CatalogAppRecord>>("catalog.json") }.getOrDefault(emptyList())
    }
    private val bundledAsEntities: List<CachedAppEntity> by lazy {
        bundledCatalog.map { a ->
            catalogDates.putIfAbsent(a.id, a.addedAt to a.updatedAt)
            val repo = a.repo.lowercase(Locale.ROOT)
            releaseFiles.putIfAbsent(a.id, a.releaseAssets())
            extras.putIfAbsent(a.id, Extras(a.choices, a.notes, a.needs, a.stars))
            if (a.screenshots.isNotEmpty() || a.description.isNotBlank() || a.officialSite.isNotBlank()) {
                cachedDetails.putIfAbsent(
                    a.id,
                    AppTierDetail(
                        description = a.description,
                        screenshots = a.screenshots,
                        officialSite = a.officialSite,
                    ),
                )
            }
            CachedAppEntity(
                id = a.id,
                name = a.name,
                packageName = a.packageName,
                author = a.author,
                description = a.description,
                iconUrl = a.icon,
                category = a.category,
                version = a.version,
                size = a.size,
                repo = repo,
                downloadUrl = a.downloadUrl,
                fileMatch = a.fileMatch,
            )
        }
    }
    private val bundledIcons: Map<String, String> by lazy {
        bundledCatalog.filter { it.icon.isNotBlank() }.associate { it.id to it.icon }
    }
    private val bundledShots: Map<String, List<String>> by lazy {
        bundledCatalog.filter { it.screenshots.isNotEmpty() }.associate { it.id to it.screenshots }
    }
    val overlayById: Map<String, HandsetOverlay> by lazy {
        overlays.associateBy { it.appId }
    }
    val overlayByPackage: Map<String, HandsetOverlay> by lazy {
        overlays.associateBy { it.packageName }
    }
    val prices: Map<String, PriceEntry> by lazy {
        loadNewest("prices.json")
    }

    /** The paid plan each app was checked to replace, by app id. The first one listed counts. */
    private val planOf: Map<String, String> by lazy {
        buildMap { prices.forEach { (key, price) -> price.saves.forEach { putIfAbsent(it, key) } } }
    }
    private val priceKeyByPackage: Map<String, String> by lazy {
        buildMap { prices.forEach { (key, price) -> if (price.app.isNotBlank()) putIfAbsent(price.app, key) } }
    }

    internal fun resolveSavingsKey(
        id: String,
        packageName: String,
        replaces: List<String>,
        tier: TrustTier,
        summary: String,
        job: SwapJob?,
    ): String? {
        planOf[id]?.let { return it }
        if (tier == TrustTier.UNOFFICIAL) {
            val pkgKey = priceKeyByPackage[packageName] ?: replaces.firstNotNullOfOrNull { priceKeyByPackage[it] }
            val entry = pkgKey?.let { prices[it] }
            if (pkgKey != null && entry != null && patchedUnlocksPlan(summary, entry)) return pkgKey
            return null
        }
        if (job != null && id in job.partly) return null
        replaces.firstNotNullOfOrNull { priceKeyByPackage[it] }?.let { return it }
        val jobPlan = job?.plan?.takeIf { it.isNotBlank() && it in prices }
        if (jobPlan != null) return jobPlan
        return null
    }
    val swaps: SwapFinder by lazy {
        SwapFinder(loadNewest("jobs.json"), runCatching { loadNewest<Map<String, Original>>("originals.json") }.getOrDefault(emptyMap()))
    }

    // Trying every rule on every app takes a moment, so the answers are kept until the rules change.
    private val jobsFile: File get() = File(context.cacheDir, "app-jobs.json")
    private val jobs: ConcurrentHashMap<String, String> by lazy {
        val rules = maxOf(downloaded("jobs.json").lastModified(), appUpdatedAt).toString()
        val saved = runCatching { json.decodeFromString<Map<String, String>>(jobsFile.readText()) }.getOrNull()
        ConcurrentHashMap(saved?.takeIf { it["rules"] == rules } ?: mapOf("rules" to rules))
    }
    @Volatile
    private var newJobs = false

    private fun jobOf(id: String, name: String, about: String): SwapJob? {
        val key = "$id ${name.hashCode() * 31 + about.hashCode()}"
        val job = jobs[key] ?: swaps.jobOf(id, name, about)?.job.orEmpty().also {
            jobs[key] = it
            newJobs = true
        }
        return if (job.isEmpty()) null else swaps.jobNamed(job)
    }

    private fun saveJobs() {
        if (!newJobs) return
        newJobs = false
        runCatching { writeAtomically(jobsFile, json.encodeToString<Map<String, String>>(jobs.toMap()).toByteArray()) }
    }

    /** The app that [app] takes the place of, as package and facts. Null when there is no such app. */
    fun originalOf(app: HandsetAppItem): Pair<String, Original>? =
        // An app taken from Google Play is no swap: it has its own ads and trackers.
        if (app.isFromPlay) null
        // The card names the plan, so what it says is gone must be about the app that sells it.
        else if (app.savingsKey != null && app.trustTier == TrustTier.VERIFIED_SOURCE) {
            prices[app.savingsKey]?.app?.let { pkg -> swaps.original(pkg)?.let { pkg to it } }
                ?: swaps.originalOf(app, jobOf(app.id, app.name, app.summary))
        } else swaps.originalOf(app, if (app.trustTier == TrustTier.VERIFIED_SOURCE) jobOf(app.id, app.name, app.summary) else null)

    /** What a well known paid app costs. Null when we have not checked its price. */
    fun priceOf(packageName: String): PriceEntry? = prices.values.firstOrNull { it.app == packageName }

    val trackers: Map<String, TrackerReport> by lazy {
        loadNewest("trackers.json")
    }
    val trust: TrustBook by lazy {
        runCatching { TrustBook(context.assets.open("trust.txt").bufferedReader().use { it.readLines() }.asSequence()) }.getOrDefault(TrustBook())
    }
    val diagnoses: Map<String, List<String>> by lazy {
        loadAsset("diagnoses.json")
    }
    val shizukuEntries: List<ShizukuEntry> by lazy {
        runCatching { loadAsset<List<ShizukuEntry>>("shizuku.json") }.getOrDefault(emptyList())
    }
    /** For lists built outside the store's own, which the owner can hide from too. */
    fun isHidden(app: HandsetAppItem): Boolean = cachedControls().hides(app.id, app.packageName)
    val collections: List<StarterCollection> by lazy {
        loadAsset("collections.json")
    }

    private val appUpdatedAt: Long by lazy {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
    }

    private fun downloaded(filename: String) = File(context.filesDir, filename)

    /** The copy from the data host, unless the one shipped with the app is newer. */
    private inline fun <reified T> loadNewest(filename: String): T {
        val fresh = downloaded(filename).takeIf { it.lastModified() > appUpdatedAt }
        return fresh?.let { runCatching { json.decodeFromString<T>(it.readText()) }.getOrNull() } ?: loadAsset(filename)
    }

    /** Prices and swap rules change between app updates. A new copy is used from the next start. */
    private suspend fun refreshSwapData(deadHosts: MutableSet<String>) {
        // Each file waits its own day, so one that could not be reached is asked for at the next sync.
        suspend fun save(filename: String, check: (String) -> Unit) = runCatching {
            val asked = File(context.cacheDir, "asked-$filename")
            if (System.currentTimeMillis() - asked.lastModified() < 24 * 60 * 60 * 1000L) return@runCatching
            val text = HttpClientProvider.fetchWithFailover(HttpClientProvider.FRESH_MIRRORS, filename, deadHosts).decodeToString()
            check(text)
            val file = downloaded(filename)
            if (!file.exists() || file.readText() != text) writeAtomically(file, text.toByteArray())
            asked.writeText("")
        }
        save("jobs.json") { check(json.decodeFromString<List<SwapJob>>(it).isNotEmpty()) }
        save("originals.json") { check(json.decodeFromString<Map<String, Original>>(it).isNotEmpty()) }
        save("prices.json") { check(json.decodeFromString<Map<String, PriceEntry>>(it).any { entry -> entry.value.saves.isNotEmpty() }) }
        save("trackers.json") { check(json.decodeFromString<Map<String, TrackerReport>>(it).isNotEmpty()) }
    }

    private inline fun <reified T> loadAsset(filename: String): T {
        val text = context.assets.open(filename).bufferedReader().use { it.readText() }
        return json.decodeFromString(text)
    }

    // Counts the catalogs read since the start. What the database has no column for changes with each.
    private val shelfReads = MutableStateFlow(0)

    /** One list for everybody who asks, because putting it together is the heaviest thing the app does. */
    private val everyApp: Flow<List<HandsetAppItem>> by lazy {
        buildAllApps().distinctUntilChanged()
            .shareIn(CoroutineScope(SupervisorJob() + Dispatchers.Default), SharingStarted.WhileSubscribed(5_000, 0), 1)
    }

    fun observeAllApps(): Flow<List<HandsetAppItem>> = everyApp

    private fun buildAllApps(): Flow<List<HandsetAppItem>> {
        val inputs = combine(
            dao.observeCachedApps(), dao.observeCartridges(), shelfReads,
            combine(remoteControls, remoteVotes, remoteAccepted) { controls, votes, accepted -> Triple(controls, votes, accepted) },
        ) { cached, cartridges, _, _ -> cached to cartridges }
        // Several things arrive at once after the start. What comes in while the list is being made counts for the next one.
        val listed = inputs.conflate().map { (cached, cartridges) ->
            ensureCatalogDatesLoaded()
            val votes = cachedVotes()
            val controls = cachedControls()
            val enabledCartridges = cartridges.filter { it.enabled }.map { it.title }.toSet()
            val merged = LinkedHashMap<String, HandsetAppItem>()

            // 1. Seed curated overlays so featured replacements work offline
            // Entries without a real download URL appear only once the catalog lists them.
            for (ov in overlays) {
                if (!ov.fallbackUrl.startsWith("https://")) continue
                merged[ov.appId] = buildFromOverlayOnly(ov)
            }

            // 2. Merge bundled catalog
            for (row in bundledAsEntities) {
                // A patched build shares its package with the original and must not replace that listing.
                val isSplitVariant = row.repo == DEFAULT_MORPHE_BUILDS_REPO || row.id.endsWith("-reseam")
                val ov = overlayById[row.id]
                    ?: overlayByPackage[row.packageName].takeIf { !isSplitVariant }
                val canonicalId = ov?.appId ?: row.id
                merged[canonicalId] = mergeCachedWithOverlay(row.copy(id = canonicalId), ov)
            }

            // 3. Overlay cached Room entries and enabled feeds
            for (row in cached) {
                if (row.cartridgeName != null && row.cartridgeName !in enabledCartridges) continue
                if (row.cartridgeName == null && row.repo in RETIRED_BUILD_REPOS) continue
                val isSplitVariant = row.repo == DEFAULT_MORPHE_BUILDS_REPO || row.id.endsWith("-reseam")
                val ov = overlayFor(row.cartridgeName, row.id, row.packageName, overlayById, overlayByPackage)
                    .takeIf { !isSplitVariant || it?.appId == row.id }
                val canonicalId = ov?.appId ?: row.id
                // The logos shipped with the app were checked; a published one may be dead or missing.
                val icon = bundledIcons[canonicalId]?.takeIf { row.cartridgeName == null } ?: row.iconUrl
                merged[canonicalId] = mergeCachedWithOverlay(row.copy(id = canonicalId, iconUrl = icon), ov)
            }

            // 4. Apps accepted on the dashboard, where nothing listed already covers them
            val (accepted, edits) = cachedAccepted()
            for (app in accepted) {
                if (app.addedAt.isNotBlank()) {
                    catalogDates.putIfAbsent(app.id, app.addedAt to app.addedAt)
                }
                if (app.screenshots.isNotEmpty()) {
                    cachedDetails.putIfAbsent(app.id, AppTierDetail(description = app.description.ifEmpty { app.summary }, screenshots = app.screenshots))
                }
            }
            for (row in acceptedRows(accepted, merged.values)) {
                merged[row.id] = mergeCachedWithOverlay(row, null)
            }
            for (edit in edits) if (merged[edit.id]?.let(edit::isFor) == true) cachedDetails[edit.id] = AppTierDetail(edit.description, edit.screenshots, edit.website)

            saveJobs()
            val foundFor = accepted.associateBy { it.id }
            val editFor = edits.associateBy { it.id }

            // Blocking runs last so it also covers overlay, bundled and feed entries.
            merged.values.filterNot { item ->
                item.id != HANDSET_STORE_APP_ID &&
                    (item.id in EXCLUDED_APP_IDS || controls.hides(item.id, item.packageName))
            }.map { item ->
                val dates = catalogDates[item.id]
                item.with(foundFor[item.id]?.takeIf { it.isFor(item) }, editFor[item.id]?.takeIf { it.isFor(item) }).copy(
                    addedAt = dates?.first.orEmpty(),
                    updatedAt = dates?.second.orEmpty(),
                    votes = votes[item.id] ?: 0,
                    screenshots = cachedDetails[item.id]?.screenshots.orEmpty(),
                )
            }.sortedWith(
                compareByDescending<HandsetAppItem> { it.isRecommended }
                    .thenByDescending { it.isCurated }
                    .thenBy { it.name.lowercase(Locale.ROOT) },
            )
        }
        return combine(listed, chosenBuilds, sizeChanges, InstalledAs.all(context)) { apps, chosen, _, names ->
            apps.map { withAskedSize(withExtras(it, chosen[it.id])).installedAs(names?.get(it.id)) }
        }
            .flowOn(Dispatchers.Default)
    }

    private fun withExtras(item: HandsetAppItem, chosen: String?): HandsetAppItem {
        val extra = extras[item.id] ?: return item
        val usual = extra.choices.firstOrNull()
        val known = item.copy(stars = extra.stars, notesUrl = extra.notes, patchChoices = extra.choices, patchKey = usual?.key.orEmpty(), needs = extra.needs, page = cachedDetails[item.id]?.officialSite.orEmpty())
        val pick = extra.choices.firstOrNull { it.key == chosen }
        return if (pick == null || pick == usual) known else known.withPatch(pick)
    }

    private fun buildFromOverlayOnly(ov: HandsetOverlay): HandsetAppItem {
        val tier = if (ov.trustTier == "UNOFFICIAL") TrustTier.UNOFFICIAL else TrustTier.VERIFIED_SOURCE
        val job = if (tier == TrustTier.VERIFIED_SOURCE && planOf[ov.appId] == null) {
            jobOf(ov.appId, ov.fallbackName, ov.fallbackSummary)
        } else null
        return HandsetAppItem(
            id = ov.appId,
            name = ov.fallbackName,
            packageName = ov.packageName,
            author = ov.fallbackAuthor,
            summary = ov.fallbackSummary,
            iconUrl = bundledIcons[ov.appId].orEmpty(),
            category = StoreCategory.fromId(ov.handsetCategory),
            upgradeCategory = UpgradeCategory.fromId(ov.upgradeCategory.ifBlank { ov.handsetCategory }),
            version = "Latest",
            sizeLabel = "Varies",
            repoSlug = ov.fallbackRepo.lowercase(Locale.ROOT),
            downloadUrl = ov.fallbackUrl.ifBlank { "#" },
            fileMatch = "",
            screenshots = emptyList(),
            replaces = ov.replaces,
            replacesLabel = normalizeReplacesLabel(ov.replacesLabel),
            effort = EffortLevel.fromId(ov.effort),
            tradeoffGain = ov.tradeoffGain,
            tradeoffLoss = ov.tradeoffLoss,
            trustTier = tier,
            signingFingerprint = ov.signingFingerprint,
            savingsKey = resolveSavingsKey(ov.appId, ov.packageName, ov.replaces, tier, ov.fallbackSummary, job),
            shortCode = ov.shortCode,
            license = ov.license,
            permissionsNote = ov.permissionsNote,
            cartridgeName = null,
            isCurated = true,
            isRecommended = ov.appId in RECOMMENDED_IDS,
        )
    }

    private fun mergeCachedWithOverlay(row: CachedAppEntity, ov: HandsetOverlay?): HandsetAppItem {
        val isCartridge = row.cartridgeName != null
        val tier = when {
            ov?.trustTier == "UNOFFICIAL" -> TrustTier.UNOFFICIAL
            ov != null -> TrustTier.VERIFIED_SOURCE
            isCartridge -> TrustTier.EXTERNAL_CARTRIDGE
            MorpheCatalog.matchesMorpheNaming(row.id, row.name, row.repo) ||
                row.id.endsWith("-reseam") ||
                row.name.contains("Mod", ignoreCase = true) -> TrustTier.UNOFFICIAL
            else -> TrustTier.VERIFIED_SOURCE
        }
        val summary = ov?.fallbackSummary?.ifBlank { row.description } ?: row.description.ifBlank { "Community Android release." }
        val replaces = ov?.replaces ?: emptyList()
        // A patched build replaces the app it was made from, and that is already in its name.
        val job = if (!isCartridge && tier == TrustTier.VERIFIED_SOURCE && (ov == null || planOf[row.id] == null)) {
            jobOf(row.id, row.name, summary)
        } else null
        val dynSwap = if (ov != null) null else DYNAMIC_APP_SWAPS[row.id]
            ?: job?.let { found -> (DYNAMIC_APP_SWAPS.values.firstOrNull { it.second == found.instead }?.first ?: return@let null) to found.instead }
        val storeCat = ov?.let { StoreCategory.fromId(it.handsetCategory) }
            ?: StoreCategory.mapCategory(row.category, row.name, row.description)
        val upCat = ov?.let { UpgradeCategory.fromId(it.upgradeCategory.ifBlank { it.handsetCategory }) }
            ?: dynSwap?.first
            ?: UpgradeCategory.fromStoreCategory(storeCat)
        val normalizedReplacesLabel = normalizeReplacesLabel(
            ov?.replacesLabel ?: dynSwap?.second ?: "Legacy Android App",
        )

        return HandsetAppItem(
            id = row.id,
            name = if (tier == TrustTier.UNOFFICIAL && !row.name.endsWith("*")) "${row.name}*" else row.name,
            packageName = row.packageName,
            author = row.author.ifBlank { ov?.fallbackAuthor.orEmpty() },
            summary = summary,
            iconUrl = row.iconUrl.ifBlank { bundledIcons[row.id].orEmpty() },
            category = storeCat,
            upgradeCategory = upCat,
            version = row.version,
            sizeLabel = row.size,
            repoSlug = row.repo.ifBlank { ov?.fallbackRepo.orEmpty() }.lowercase(Locale.ROOT),
            downloadUrl = row.downloadUrl.ifBlank { ov?.fallbackUrl ?: "#" },
            fileMatch = row.fileMatch,
            screenshots = emptyList(),
            replaces = replaces,
            replacesLabel = normalizedReplacesLabel,
            effort = ov?.let { EffortLevel.fromId(it.effort) } ?: EffortLevel.NEEDS_SIDELOAD,
            tradeoffGain = ov?.tradeoffGain ?: "Open / alternative Android release without Play Store lock-in.",
            tradeoffLoss = ov?.tradeoffLoss ?: if (tier == TrustTier.UNOFFICIAL) {
                "Unofficial community build; verify source before installing."
            } else {
                "Updates arrive via Handset or Obtainium instead of Play Store."
            },
            trustTier = tier,
            signingFingerprint = ov?.signingFingerprint.orEmpty(),
            savingsKey = resolveSavingsKey(row.id, row.packageName, replaces, tier, summary, job),
            shortCode = ov?.shortCode ?: "",
            license = ov?.license ?: if (tier == TrustTier.UNOFFICIAL) "Unofficial" else "FOSS / Public",
            permissionsNote = ov?.permissionsNote ?: "Inspect Android permissions during install.",
            cartridgeName = row.cartridgeName,
            isCurated = ov != null,
            isRecommended = row.id in RECOMMENDED_IDS ||
                (dynSwap != null && (row.name.contains("Morphe", true) || row.name.contains("Piko", true) || row.name.contains("Revanced", true))),
        )
    }

    /** Brings the catalog up to date, see [Shelf]. Without a network the copy on the phone stays. */
    suspend fun syncCatalogData(): Result<Int> = withContext(Dispatchers.IO) {
        coroutineScope {
            val deadHosts = ConcurrentHashMap.newKeySet<String>()
            val controlsJob = async { refreshRemoteControls(deadHosts) }
            val votesJob = async { refreshVotes(deadHosts) }
            val acceptedJob = async { refreshAccepted(deadHosts) }
            val swapDataJob = async { refreshSwapData(deadHosts) }
            moveSavedIds()
            // A list saved by 2.0.3 must not stay when the new one cannot be fetched yet.
            if (!shelf.started) runCatching { showCatalog(shelf.copy()) }
            val catalogResult = runCatching { showCatalog(shelf.refresh()) }.recover { bundledAsEntities.size }
            controlsJob.await()
            votesJob.await()
            acceptedJob.await()
            swapDataJob.await()
            catalogResult
        }
    }

    private suspend fun showCatalog(body: ByteArray): Int {
        val entities = json.decodeFromString<List<CatalogAppRecord>>(body.decodeToString()).map { a ->
            catalogDates[a.id] = a.addedAt to a.updatedAt
            releaseFiles[a.id] = a.releaseAssets()
            extras[a.id] = Extras(a.choices, a.notes, a.needs, a.stars)
            if (a.screenshots.isNotEmpty() || a.description.isNotBlank() || a.officialSite.isNotBlank()) {
                // The pictures shipped with the app were checked; published ones may be dead.
                cachedDetails[a.id] = AppTierDetail(
                    description = a.description,
                    screenshots = bundledShots[a.id] ?: a.screenshots,
                    officialSite = a.officialSite,
                )
            }
            CachedAppEntity(
                id = a.id,
                name = a.name,
                packageName = a.packageName,
                author = a.author,
                description = a.description,
                iconUrl = a.icon,
                category = a.category,
                version = a.version,
                size = a.size,
                repo = a.repo.lowercase(Locale.ROOT),
                downloadUrl = a.downloadUrl,
                fileMatch = a.fileMatch,
            )
        }
        if (entities.isNotEmpty()) {
            saveCatalogDates()
            dao.replacePrimaryCatalog(entities)
            shelfReads.update { it + 1 }
        }
        return entities.size
    }

    /** Plans and bookmarks saved by 2.0.3 and older keep working after an app got its new id. */
    private suspend fun moveSavedIds() {
        dao.savedIds().toSet().forEach { id -> renamedIds[id]?.let { dao.moveSavedId(id, it) } }
    }

    // Ids used up to 2.0.3 and what they are now.
    private val renamedIds: Map<String, String> by lazy {
        runCatching { loadAsset<Map<String, String>>("renamed.json") }.getOrDefault(emptyMap())
    }

    /** The id an app has now, for links shared from an older version. */
    fun currentId(id: String): String = renamedIds[id] ?: id

    /** The app's own GitHub project. A rebuilt app's repository belongs to the builder, so it has none. */
    fun githubProject(app: HandsetAppItem): String? = app.repoSlug.takeIf { slug ->
        slug.count { it == '/' } == 1 && slug != DEFAULT_MORPHE_BUILDS_REPO &&
            (!app.downloadUrl.startsWith("https://") || "github.com" in app.downloadUrl)
    }

    suspend fun projectShots(app: HandsetAppItem): List<String> = withContext(Dispatchers.IO) {
        val slug = if (app.repoSlug == DEFAULT_MORPHE_BUILDS_REPO) "" else app.repoSlug
        LinkPreview.shotsFor(slug, app.downloadUrl, app.packageName).also { found ->
            if (found.isNotEmpty()) {
                val current = cachedDetails[app.id]
                cachedDetails[app.id] = current?.copy(screenshots = found)
                    ?: AppTierDetail(description = app.summary, screenshots = found)
            }
        }
    }

    /** What the newest release says it changed, or empty when it says nothing. Throws when nobody could be asked. */
    suspend fun releaseNotes(app: HandsetAppItem): String = withContext(Dispatchers.IO) {
        val tagged = Regex("^https://github\\.com/([^/]+/[^/]+)/releases/tag/(.+)$").find(app.notesUrl)
        (tagged?.groupValues?.get(1) ?: githubProject(app))?.let { project ->
            return@withContext githubNotes(project, tagged?.groupValues?.get(2).orEmpty(), app.version)
        }
        val onFdroid = "f-droid.org" in app.downloadUrl
        val page = ReleaseLink.read(if (onFdroid) LinkHost.FDROID.address + app.packageName else app.downloadUrl)
            ?.takeIf { it.host != LinkHost.GITHUB } ?: return@withContext ""
        val asked = attempt { linkedRelease(page)?.entry?.notes.orEmpty() }
        asked.getOrNull()?.ifEmpty { null }?.let { return@withContext it }
        // F-Droid has notes only for some apps. Their GitHub projects often say more.
        val project = if (!onFdroid) null else context.assets.open("known_apps.txt").bufferedReader().useLines { lines ->
            lines.firstOrNull { it.startsWith("${app.packageName}\t") }?.substringAfterLast('\t')?.takeIf { it.count { c -> c == '/' } == 1 }
        }
        if (project != null) githubNotes(project, "", app.version) else asked.getOrThrow()
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = runCatching { block() }.onFailure { if (it is CancellationException) throw it }

    /** GitHub's API has an hourly limit and leaves pre-releases out. Its feed has neither, and some projects only keep a changelog file. */
    private suspend fun githubNotes(project: String, tag: String, version: String): String {
        val release = attempt {
            val which = if (tag.isEmpty()) "latest" else "tags/$tag"
            val text = HttpClientProvider.fetchAbsoluteText("https://api.github.com/repos/$project/releases/$which")
            readableNotes(json.decodeFromString<JsonObject>(text)["body"]?.jsonPrimitive?.contentOrNull.orEmpty())
        }
        release.getOrNull()?.ifEmpty { null }?.let { return it }
        val feed = attempt { feedNotes(HttpClientProvider.fetchAbsoluteText("https://github.com/$project/releases.atom"), tag, version) }
        feed.getOrNull()?.ifEmpty { null }?.let { return it }
        val log = attempt { changelogNotes(HttpClientProvider.fetchAbsoluteText("https://raw.githubusercontent.com/$project/HEAD/CHANGELOG.md"), version) }
        // The store server's copy of a release can come without notes, so only the feed proves there are none.
        return log.getOrNull()?.ifEmpty { null } ?: feed.getOrThrow()
    }

    // Sizes the catalog does not carry, kept on the phone so a page does not wait for them again.
    private val sizesCache: File get() = File(context.filesDir, "sizes.json")
    private val askedSizes: ConcurrentHashMap<String, AskedSize> by lazy {
        ConcurrentHashMap(runCatching { json.decodeFromString<Map<String, AskedSize>>(sizesCache.readText()) }.getOrDefault(emptyMap()))
    }
    private val sizeChanges = MutableStateFlow(0)

    private fun sizeKey(app: HandsetAppItem) = "${app.id} ${app.version} ${app.downloadUrl}"

    private fun withAskedSize(app: HandsetAppItem): HandsetAppItem =
        if (app.sizeLabel != "Varies") app else askedSizes[sizeKey(app)]?.let { app.copy(sizeLabel = sizeLabel(it.bytes)) } ?: app

    @Synchronized
    private fun keepSizes() {
        val now = System.currentTimeMillis()
        askedSizes.values.removeAll { it.isOlderThan(30, now) }
        runCatching { writeAtomically(sizesCache, json.encodeToString<Map<String, AskedSize>>(askedSizes.toMap()).toByteArray()) }
        sizeChanges.update { it + 1 }
    }

    /** Asks ahead for the sizes the catalog leaves out, so they are there when a page opens. */
    suspend fun warmSizes() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val missing = observeAllApps().first().filter { app ->
            val asked = askedSizes[sizeKey(app)]
            !app.isFromPlay && if (asked == null) app.sizeLabel == "Varies" else asked.isOlderThan(7, now)
        }
        // shortcut: 30 a start, because GitHub answers 60 questions an hour; the rest follow at the next start.
        val lanes = Semaphore(3)
        val found = coroutineScope {
            missing.take(30).map { app -> async { lanes.withPermit { askSize(app) } } }.awaitAll()
        }
        if (found.any { it > 0 }) keepSizes()
    }

    /** How big the download of [app] is, as its server says. Empty when it does not. */
    suspend fun downloadSize(app: HandsetAppItem): String = withContext(Dispatchers.IO) {
        askedSizes[sizeKey(app)]?.let { return@withContext sizeLabel(it.bytes) }
        val size = askSize(app)
        if (size > 0) keepSizes()
        sizeLabel(size)
    }

    private suspend fun askSize(app: HandsetAppItem): Long {
        val file = resolveBestApk(app).getOrNull() ?: return 0L
        val bytes = if (file.parts.isNotEmpty()) file.parts.sumOf { it.sizeBytes } else file.sizeBytes
        val size = if (bytes > 0) bytes else runCatching {
            HttpClientProvider.client.head(file.downloadUrl).headers["Content-Length"]?.toLongOrNull()
        }.getOrNull() ?: 0L
        if (size > 0) askedSizes[sizeKey(app)] = AskedSize(size, System.currentTimeMillis())
        return size
    }

    /** Earlier releases that carry an APK for this phone. Throws when GitHub cannot be asked. */
    suspend fun olderReleases(app: HandsetAppItem): List<ResolvedReleaseAsset> = withContext(Dispatchers.IO) {
        val slug = githubProject(app) ?: return@withContext emptyList()
        val text = HttpClientProvider.fetchAbsoluteText("https://api.github.com/repos/$slug/releases?per_page=15")
        olderOf(json.decodeFromString<JsonArray>(text)) { release ->
            val assets = release["assets"]?.jsonArray?.mapNotNull { element ->
                val o = element.jsonObject
                val name = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val url = o["browser_download_url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                CandidateAsset(name, o["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L, url)
            }.orEmpty()
            val tag = release["tag_name"]?.jsonPrimitive?.content ?: return@olderOf null
            pickBestApkAsset(assets, app.fileMatch)?.let { best ->
                ResolvedReleaseAsset(tag, best.name, best.url, best.size, best.abiLabel, "GitHub Releases", older = true)
            }
        }
    }

    /** Description and screenshots, as the catalog carries them. */
    fun fetchAppDetail(appId: String): AppTierDetail? {
        val local = cachedDetails[appId]
        val shipped = bundledShots[appId] ?: return local
        return local?.copy(screenshots = shipped) ?: AppTierDetail(screenshots = shipped)
    }

    /**
     * Queries GitHub Releases first for new Handset Store versions, falling back to
     * `release.json` across [HttpClientProvider.MAIN_MIRRORS] (including off-GitHub backup).
     */
    suspend fun fetchSelfUpdateReleaseInfo(): SelfUpdateReleaseInfo? = withContext(Dispatchers.IO) {
        val mirrorRelease = runCatching {
            val bytes = HttpClientProvider.fetchWithFailover(HttpClientProvider.FRESH_MIRRORS, "release.json")
            val obj = json.decodeFromString<JsonObject>(bytes.decodeToString())
            val tag = obj["tag_name"]?.jsonPrimitive?.content ?: return@runCatching null
            val body = obj["body"]?.jsonPrimitive?.content.orEmpty().trim()
            val url = obj["download_url"]?.jsonPrimitive?.content ?: return@runCatching null
            val fallback = obj["fallback_download_url"]?.jsonPrimitive?.content.orEmpty()
                .ifBlank { DEFAULT_SELF_UPDATE_FALLBACK_URL }
            val name = obj["asset_name"]?.jsonPrimitive?.content ?: url.substringAfterLast('/')
            val size = obj["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
            SelfUpdateReleaseInfo(
                versionTag = tag,
                releaseNotes = body,
                asset = ResolvedReleaseAsset(
                    versionTag = tag,
                    assetName = name,
                    downloadUrl = url,
                    sizeBytes = size,
                    abiMatch = "universal",
                    hostLabel = hostLabelFor(url),
                    fallbackDownloadUrl = fallback,
                ),
            )
        }.getOrNull()

        val ghRelease = runCatching {
            val ghText = HttpClientProvider.fetchAbsoluteText("https://api.github.com/repos/$HANDSET_STORE_REPO/releases/latest")
            val ghObj = json.decodeFromString<JsonObject>(ghText)
            val tag = ghObj["tag_name"]?.jsonPrimitive?.content ?: return@runCatching null
            val body = ghObj["body"]?.jsonPrimitive?.content.orEmpty().trim()
            val ghAssets = ghObj["assets"]?.jsonArray?.mapNotNull { el ->
                val o = el.jsonObject
                val n = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val u = o["browser_download_url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val s = o["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                CandidateAsset(n, s, u)
            }.orEmpty()
            val best = pickBestApkAsset(ghAssets, "apk") ?: return@runCatching null
            val fallbackApk = if (mirrorRelease?.versionTag == tag) {
                mirrorRelease.asset.fallbackDownloadUrl
            } else {
                DEFAULT_SELF_UPDATE_FALLBACK_URL
            }
            SelfUpdateReleaseInfo(
                versionTag = tag,
                releaseNotes = body,
                asset = ResolvedReleaseAsset(
                    versionTag = tag,
                    assetName = best.name,
                    downloadUrl = best.url,
                    sizeBytes = best.size,
                    abiMatch = best.abiLabel,
                    hostLabel = "GitHub Releases",
                    fallbackDownloadUrl = fallbackApk,
                ),
            )
        }.getOrNull()

        ghRelease ?: mirrorRelease
    }

    suspend fun fetchSelfUpdateRelease(): ResolvedReleaseAsset? = fetchSelfUpdateReleaseInfo()?.asset

    suspend fun fetchFeedbackConfig(): FeedbackPromptConfig? = withContext(Dispatchers.IO) {
        val remote = runCatching {
            val bytes = HttpClientProvider.fetchWithFailover(HttpClientProvider.FRESH_MIRRORS, "feedback.json")
            json.decodeFromString<FeedbackPromptConfig>(bytes.decodeToString())
        }.getOrNull()
        when {
            remote != null -> remote
            BuildConfig.HANDSET_FEEDBACK_URL.isNotBlank() -> FeedbackPromptConfig(
                endpointUrl = BuildConfig.HANDSET_FEEDBACK_URL,
                anonKey = BuildConfig.HANDSET_FEEDBACK_KEY,
            )
            else -> null
        }
    }

    /** Null when the server cannot be reached, which is not the same as having nothing to say. */
    suspend fun fetchPrompts(): PromptFeed? = withContext(Dispatchers.IO) {
        runCatching {
            json.decodeFromString<PromptFeed>(ownerFile("prompts.json"))
        }.getOrNull()
    }

    /**
     * The same for this phone until a factory reset, so clearing the app does not allow a second vote.
     * Hashed here, and only used for polls.
     */
    @SuppressLint("HardwareIds")
    private fun pollVoter(): String {
        val id = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        return MessageDigest.getInstance("SHA-256").digest("poll:$id".toByteArray()).joinToString("") { "%02x".format(it) }
    }

    suspend fun submitPollVote(prompt: Prompt, choice: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(prompt.endpointUrl.startsWith("https://")) { "Invalid poll endpoint" }
            val payload = buildJsonObject {
                put("prompt_id", prompt.id)
                put("choice", choice)
            }.toString()
            HttpClientProvider.postJson(prompt.endpointUrl, payload, mapOf("X-Device-Id" to pollVoter()))
        }
    }

    suspend fun submitFeedback(
        config: FeedbackPromptConfig,
        message: String,
        appVersion: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val endpoint = config.endpointUrl.trim()
            require(endpoint.startsWith("https://")) { "Invalid feedback endpoint" }
            val trimmed = message.trim()
            require(trimmed.isNotEmpty()) { "Feedback cannot be empty" }
            val payload = buildJsonObject {
                put("message", trimmed)
                put("prompt_id", config.id)
                put("app_version", appVersion)
                put("device_model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                put("android_sdk", Build.VERSION.SDK_INT)
            }.toString()
            val headers = buildMap {
                if (config.anonKey.isNotBlank()) {
                    put("apikey", config.anonKey)
                    put("Authorization", "Bearer ${config.anonKey}")
                }
                if ("/rest/v1/" in endpoint) {
                    put("Prefer", "return=minimal")
                }
            }
            HttpClientProvider.postJson(endpoint, payload, headers)
        }
    }

    fun selfStoreFallbackItem(): HandsetAppItem = HandsetAppItem(
        id = HANDSET_STORE_APP_ID,
        name = "Handset Store",
        packageName = HANDSET_STORE_PACKAGE,
        author = "sunraku-dev7",
        summary = "Open-source Android app store, local upgrade scanner, and direct GitHub release tracker.",
        iconUrl = "https://raw.githubusercontent.com/$HANDSET_STORE_REPO/main/fastlane/metadata/android/en-US/images/icon.png",
        category = StoreCategory.UTILITY,
        upgradeCategory = UpgradeCategory.OPEN_SOURCE,
        version = "1.0.2",
        sizeLabel = "2.7 MB",
        repoSlug = HANDSET_STORE_REPO,
        downloadUrl = "https://github.com/$HANDSET_STORE_REPO/releases/latest",
        fileMatch = "apk",
        screenshots = emptyList(),
        replaces = emptyList(),
        replacesLabel = "Play Store",
        effort = EffortLevel.NEEDS_SIDELOAD,
        tradeoffGain = "Direct open-source APK catalog and local device upgrade scanner.",
        tradeoffLoss = "Sideload updates arrive from GitHub Releases instead of Play Store.",
        trustTier = TrustTier.VERIFIED_SOURCE,
        signingFingerprint = "",
        savingsKey = null,
        shortCode = "HS",
        license = "GPL-3.0",
        permissionsNote = "Uses QUERY_ALL_PACKAGES locally to detect installed apps and available updates.",
        isCurated = true,
        isRecommended = false,
    )

    /**
     * The version each of these apps should have. The catalog is as old as its last build, so each app's own project is
     * asked too, unless that was done in the last [askAgainMs].
     */
    suspend fun checkLatestVersions(appIds: Collection<String>, askAgainMs: Long = 0): Map<String, String> = withContext(Dispatchers.IO) {
        val wanted = appIds.toSet()
        val listed = observeAllApps().first().filter { it.id in wanted }
        val out = ConcurrentHashMap<String, String>()
        val turns = Semaphore(8)
        coroutineScope {
            if (HANDSET_STORE_APP_ID in wanted) {
                launch { attempt { fetchSelfUpdateRelease() }.getOrNull()?.versionTag?.takeIf { it.isNotBlank() }?.let { out[HANDSET_STORE_APP_ID] = it } }
            }
            for (app in listed) {
                if (app.id == HANDSET_STORE_APP_ID) continue
                launch { out[app.id] = turns.withPermit { askNewest(app, askAgainMs) }?.versionTag ?: app.version }
            }
        }
        out
    }

    /** The release that is newer than the catalog's, or null. Asks the project unless that was done in the last [askAgainMs]. */
    suspend fun askNewest(app: HandsetAppItem, askAgainMs: Long): ResolvedReleaseAsset? = withContext(Dispatchers.IO) {
        val key = buildKey(app)
        val now = System.currentTimeMillis()
        if (now - (newestAsked[key] ?: 0) !in 0 until askAgainMs) {
            attempt { newestOf(app) }.onSuccess { found ->
                newestAsked[key] = now
                if (found != null) newest[key] = found
            }
        }
        newest[key]
    }

    /** [app] with the version and size its project offers now, for its page. */
    suspend fun current(app: HandsetAppItem): HandsetAppItem {
        val found = askNewest(app, PAGE_ASKS_AGAIN_MS) ?: return app
        val bytes = found.sizeBytes.takeIf { it > 0 } ?: withContext(Dispatchers.IO) {
            attempt { HttpClientProvider.client.head(found.downloadUrl).headers["Content-Length"]?.toLongOrNull() }.getOrNull() ?: 0L
        }
        return app.copy(version = found.versionTag, sizeLabel = sizeLabel(bytes))
    }

    // Every file of a release found that way, by the address of the one for this phone.
    private val newestFiles = ConcurrentHashMap<String, List<CandidateAsset>>()
    private val newest = ConcurrentHashMap<String, ResolvedReleaseAsset>()
    private val newestAsked = ConcurrentHashMap<String, Long>()

    // The address changes with the catalog and with the maker someone picked, and the file with the processor.
    private fun buildKey(app: HandsetAppItem) = "${app.id} ${app.downloadUrl} ${abiPreference.id}"

    /** What an app's project has released since the catalog was made. Null when there is nothing newer for this phone. */
    // shortcut: apps whose files never change address (tag "all") wait for the catalog, compare file dates if people miss those
    private suspend fun newestOf(app: HandsetAppItem): ResolvedReleaseAsset? {
        val link = app.downloadUrl
        val repo = app.repoSlug.trim().lowercase(Locale.ROOT)
        val file = link.substringAfterLast('/').substringBefore('?')
        fun picked(version: String?, assets: List<CandidateAsset>, keyword: String, host: String): ResolvedReleaseAsset? {
            val best = pickBestApkAsset(assets, keyword)?.takeIf { it.abiLabel != "other-abi" } ?: return null
            val name = version ?: versionNow(app.version, file, best.name) ?: return null
            newestFiles[best.url] = assets
            return ResolvedReleaseAsset(name, best.name, best.url, best.size, best.abiLabel, host)
        }
        val found = when {
            link.contains("f-droid.org", ignoreCase = true) -> resolveFromFdroid(app.packageName)
            repo.count { it == '/' } != 1 -> null
            repo == DEFAULT_MORPHE_BUILDS_REPO -> patchedName(file)?.let { name ->
                newestPatched()[name]?.let { picked(it.version, it.files, name, "GitHub Releases") }
            }
            link.startsWith("https://github.com/") -> {
                val was = tagIn(link)
                val tag = runInterruptible { newestGithubTag(repo) }
                if (was.isEmpty() || tag.isEmpty() || tag == was) null else runInterruptible { fetchGithubReleaseByHtml(repo, tag) }?.let { (_, assets) ->
                    picked(versionNow(app.version, was, tag), assets, app.fileMatch, "GitHub Releases")
                }
            }
            link.startsWith("https://gitlab.com/") || link.startsWith("https://codeberg.org/") ->
                resolveFromHostApi(repo, app.fileMatch, null, link)?.let { best ->
                    (versionNow(app.version, tagIn(link), best.versionTag) ?: versionNow(app.version, file, best.assetName))?.let { best.copy(versionTag = it) }
                }
            else -> null
        }
        return found?.takeIf { DeviceScannerEngine.computeUpdateState(it.versionTag, app.version).first }
    }

    /** GitHub sends "latest" on to the release's own page. Following it has no hourly limit, unlike the API. */
    private fun newestGithubTag(repo: String): String {
        val request = okhttp3.Request.Builder().url("https://github.com/$repo/releases/latest").head().build()
        return HttpClientProvider.downloadOkHttpClient.newCall(request).execute().use { reply ->
            check(reply.isSuccessful || reply.code == 404) { "HTTP ${reply.code} for $repo" }
            tagIn(reply.request.url.toString())
        }
    }

    private val patchedLock = Mutex()
    private var patched: Pair<Long, Map<String, Patched>> = 0L to emptyMap()

    // One list for all the patched apps, so apps checked together share it.
    private suspend fun newestPatched(): Map<String, Patched> = patchedLock.withLock {
        val now = System.currentTimeMillis()
        if (now - patched.first !in 0 until 60_000L) {
            patched = now to json.decodeFromString<PatchedIndex>(HttpClientProvider.fetchPublicText(PATCHED_INDEX)).newest()
        }
        patched.second
    }

    private fun isRollingBuildRepo(repo: String): Boolean {
        val low = repo.lowercase(Locale.ROOT)
        return low.contains("morphe") ||
            low.endsWith("/rvb") ||
            low.contains("handset-builds")
    }

    /**
     * Tier 3 + Direct Host Fallback: Resolves best APK download URL for this device's CPU ABI,
     * strictly excluding non-APK files (.idsig, .sha256, .sig, .asc, .zip).
     */
    suspend fun resolveBestApk(
        app: HandsetAppItem,
        preferFreshRelease: Boolean = false,
        abiOverride: AbiChoice? = null,
    ): Result<ResolvedReleaseAsset> = withContext(Dispatchers.IO) {
        runCatching {
            if (app.id == HANDSET_STORE_APP_ID || app.packageName == HANDSET_STORE_PACKAGE) {
                fetchSelfUpdateRelease()?.let { return@runCatching it }
            }
            // The file behind the version the app's page and the update list show.
            if (abiOverride == null) newest[buildKey(app)]?.let { return@runCatching it }

            if (app.isFromPlay) {
                return@runCatching play.release(app.packageName)?.files?.first() ?: error("Google Play has no file of ${app.name} for this phone")
            }

            val effectiveAbi = abiOverride ?: abiPreference
            val directApk = if (
                app.downloadUrl.startsWith("https://") &&
                app.downloadUrl.substringBefore("?").lowercase(Locale.ROOT).endsWith(".apk")
            ) {
                ResolvedReleaseAsset(
                    versionTag = app.version,
                    assetName = app.downloadUrl.substringAfterLast('/').substringBefore('?'),
                    downloadUrl = app.downloadUrl,
                    sizeBytes = 0L,
                    abiMatch = "universal",
                    hostLabel = hostLabelFor(app.downloadUrl),
                )
            } else {
                null
            }

            val rawRepo = app.repoSlug.trim().lowercase(Locale.ROOT)
            if (app.downloadUrl.contains("f-droid.org", ignoreCase = true) && app.packageName.isNotBlank()) {
                if (directApk != null) return@runCatching directApk
                resolveFromFdroid(app.packageName)?.let { return@runCatching it }
                error("No compatible APK found on F-Droid for ${app.name}")
            }
            // The catalog picks the NullForge build. Its newest release may be a beta, or not hold this app.
            if (rawRepo == DEFAULT_MORPHE_BUILDS_REPO && directApk != null) {
                return@runCatching directApk
            }
            val repo = if (rawRepo.isEmpty() || rawRepo in RETIRED_BUILD_REPOS) {
                morpheRepoSlug.trim().lowercase(Locale.ROOT).ifBlank { DEFAULT_MORPHE_BUILDS_REPO.lowercase(Locale.ROOT) }
            } else {
                rawRepo
            }
            val rolling = repo.isNotEmpty() && isRollingBuildRepo(repo)
            if (repo == DEFAULT_MORPHE_BUILDS_REPO && ReleaseAssetNames.isBlankKeyword(app.fileMatch)) {
                return@runCatching directApk ?: error("No verified build for ${app.name} yet")
            }

            // Use direct .apk immediately for single-APK non-rolling apps when user left ABI on Auto.
            if (!preferFreshRelease && !rolling && effectiveAbi == AbiChoice.AUTO && directApk != null && rawRepo.isEmpty()) {
                return@runCatching directApk
            }

            if (repo.isNotEmpty()) {
                // For rolling daily repos (Morphe / rvb) or updates, live host prevents stale 404 tags.
                if (preferFreshRelease || rolling) {
                    val hostFirst = resolveFromHostApi(repo, app.fileMatch, effectiveAbi, app.downloadUrl)
                    if (hostFirst != null) {
                        return@runCatching hostFirst.copy(
                            fallbackDownloadUrl = hostFirst.fallbackDownloadUrl.ifBlank { directApk?.downloadUrl.orEmpty() },
                        )
                    }
                }

                // The catalog names the files, so most downloads start without asking GitHub first.
                val listed = releaseFiles[app.id]
                val saved = listed?.let { pickBestApkAsset(it, app.fileMatch, effectiveAbi) }?.let { best ->
                    ResolvedReleaseAsset(
                        versionTag = app.version,
                        assetName = best.name,
                        downloadUrl = best.url,
                        sizeBytes = best.size,
                        abiMatch = best.abiLabel,
                        hostLabel = hostLabelFor(best.url),
                        fallbackDownloadUrl = directApk?.downloadUrl.orEmpty(),
                    )
                } ?: directApk.takeIf { listed != null }

                if (!preferFreshRelease && !rolling) {
                    if (saved != null) return@runCatching saved
                    // Not in the catalog (a cartridge, for example), so the host has to say.
                    resolveFromHostApi(repo, app.fileMatch, effectiveAbi, app.downloadUrl)?.let { return@runCatching it }
                }
                if (saved != null) {
                    return@runCatching saved
                }
            }

            if (directApk != null) {
                return@runCatching directApk
            }

            // F-Droid fallback when the package name is known
            if (app.packageName.isNotBlank() && app.repoSlug.isBlank()) {
                val fdroidResolved = resolveFromFdroid(app.packageName)
                if (fdroidResolved != null) {
                    return@runCatching fdroidResolved
                }
            }

            error("No compatible APK found for ${app.name}")
        }
    }

    /** The file to put on a TV: the one made for TVs when the project has one, else the same as on a phone. */
    suspend fun tvApk(app: HandsetAppItem): String? = withContext(Dispatchers.IO) {
        // Most TVs run the older 32-bit files, even new ones.
        fun forTv(files: List<CandidateAsset>) =
            pickBestApkAsset(files.filter { ReleaseAssetNames.isForTv(it.name) }, app.fileMatch, AbiChoice.ARMV7)?.url
        releaseFiles[app.id]?.let(::forTv)
            ?: runCatching { tvFilesOnGithub(app).firstNotNullOfOrNull(::forTv) }.getOrNull()
            ?: resolveBestApk(app, abiOverride = AbiChoice.ARMV7).getOrNull()?.downloadUrl
    }

    /** Some projects put the TV version out on its own, so the newest release may not have it. */
    private suspend fun tvFilesOnGithub(app: HandsetAppItem): List<List<CandidateAsset>> {
        if (!app.projectUrl.startsWith("https://github.com/") || app.repoSlug.isBlank()) return emptyList()
        val releases = json.decodeFromString<JsonArray>(HttpClientProvider.fetchAbsoluteText("https://api.github.com/repos/${app.repoSlug}/releases?per_page=15"))
        return releases.map { it.jsonObject }.sortedBy { it["prerelease"]?.jsonPrimitive?.content == "true" }.map { release ->
            release["assets"]?.jsonArray.orEmpty().mapNotNull { file ->
                val name = file.jsonObject["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                CandidateAsset(name, 0, file.jsonObject["browser_download_url"]?.jsonPrimitive?.content ?: return@mapNotNull null)
            }
        }
    }

    /**
     * Resolves all compatible APK architecture variants for [app] ordered with the best
     * match for this device first. Returns <= 1 item for single-APK or direct URL apps.
     */
    suspend fun resolveAvailableApkVariants(app: HandsetAppItem): List<ResolvedReleaseAsset> = withContext(Dispatchers.IO) {
        if (app.id == HANDSET_STORE_APP_ID || app.packageName == HANDSET_STORE_PACKAGE) {
            return@withContext listOfNotNull(fetchSelfUpdateRelease())
        }
        val rawRepo = app.repoSlug.trim().lowercase(Locale.ROOT)
        // One pinned build or F-Droid package, so there is no architecture to choose.
        if (rawRepo == DEFAULT_MORPHE_BUILDS_REPO || app.downloadUrl.contains("f-droid.org", ignoreCase = true)) {
            return@withContext emptyList()
        }
        val repo = if (rawRepo.isEmpty() || rawRepo in RETIRED_BUILD_REPOS) {
            morpheRepoSlug.trim().lowercase(Locale.ROOT).ifBlank { DEFAULT_MORPHE_BUILDS_REPO.lowercase(Locale.ROOT) }
        } else {
            rawRepo
        }
        if (repo.isEmpty()) {
            return@withContext emptyList()
        }
        if (repo == DEFAULT_MORPHE_BUILDS_REPO && ReleaseAssetNames.isBlankKeyword(app.fileMatch)) {
            return@withContext emptyList()
        }

        val deviceAbis = Build.SUPPORTED_ABIS.map { it.lowercase(Locale.ROOT) }
        val rolling = isRollingBuildRepo(repo)

        // Rolling build repos replace tags daily; resolve live host first so ABI picker never offers 404 URLs.
        if (rolling) {
            val liveFirst = resolveVariantsFromHostApi(repo, app.fileMatch, deviceAbis, app.downloadUrl)
            if (liveFirst.isNotEmpty()) {
                return@withContext liveFirst
            }
        }

        val newer = newest[buildKey(app)]
        val listed = if (newer == null) releaseFiles[app.id] else newestFiles[newer.downloadUrl] ?: return@withContext listOf(newer)
        if (listed != null) {
            return@withContext rankApkAssets(listed, app.fileMatch, AbiChoice.AUTO, deviceAbis).map { asset ->
                ResolvedReleaseAsset(
                    versionTag = newer?.versionTag ?: app.version,
                    assetName = asset.name,
                    downloadUrl = asset.url,
                    sizeBytes = asset.size,
                    abiMatch = asset.abiLabel,
                    hostLabel = hostLabelFor(asset.url),
                )
            }
        }

        val hostVariants = resolveVariantsFromHostApi(repo, app.fileMatch, deviceAbis, app.downloadUrl)
        if (hostVariants.isNotEmpty()) {
            return@withContext hostVariants
        }
        emptyList()
    }

    private fun fetchGithubReleaseByHtml(repo: String, wantedTag: String = ""): Pair<String, List<CandidateAsset>>? =
        runCatching { GithubPage.release(repo, wantedTag) }.getOrNull()?.takeIf { it.second.isNotEmpty() }

    private suspend fun resolveVariantsFromHostApi(
        repo: String,
        keyword: String,
        deviceAbis: List<String>,
        link: String = "",
    ): List<ResolvedReleaseAsset> {
        if (link.startsWith("https://gitlab.com/")) {
            return resolveVariantsFromGitlabRepo(repo, keyword, deviceAbis)
        }
        if (link.startsWith("https://codeberg.org/")) {
            return resolveVariantsFromCodebergRepo(repo, keyword, deviceAbis)
        }
        runCatching {
            val ghText = HttpClientProvider.fetchAbsoluteText("https://api.github.com/repos/$repo/releases/latest")
            val ghObj = json.decodeFromString<JsonObject>(ghText)
            val tag = ghObj["tag_name"]?.jsonPrimitive?.content ?: "latest"
            val ghAssets = ghObj["assets"]?.jsonArray?.mapNotNull { el ->
                val o = el.jsonObject
                val n = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val u = o["browser_download_url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val s = o["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                CandidateAsset(n, s, u)
            }.orEmpty()
            val ranked = rankApkAssets(ghAssets, keyword, AbiChoice.AUTO, deviceAbis)
            if (ranked.isNotEmpty()) {
                return ranked.map { best ->
                    ResolvedReleaseAsset(tag, best.name, best.url, best.size, best.abiLabel, "GitHub Releases")
                }
            }
        }
        // Un-ratelimited HTML fallback when GitHub API hits 403 rate limit or latest is pre-release
        fetchGithubReleaseByHtml(repo)?.let { (tag, assets) ->
            val ranked = rankApkAssets(assets, keyword, AbiChoice.AUTO, deviceAbis)
            if (ranked.isNotEmpty()) {
                return ranked.map { best ->
                    ResolvedReleaseAsset(tag, best.name, best.url, best.size, best.abiLabel, "GitHub Releases")
                }
            }
        }
        return resolveVariantsFromCodebergRepo(repo, keyword, deviceAbis)
            .ifEmpty { resolveVariantsFromGitlabRepo(repo, keyword, deviceAbis) }
    }

    private suspend fun resolveVariantsFromCodebergRepo(
        repo: String,
        keyword: String,
        deviceAbis: List<String>,
    ): List<ResolvedReleaseAsset> {
        runCatching {
            val cbText = HttpClientProvider.fetchAbsoluteText("https://codeberg.org/api/v1/repos/$repo/releases/latest")
            val cbObj = json.decodeFromString<JsonObject>(cbText)
            val tag = cbObj["tag_name"]?.jsonPrimitive?.content ?: "latest"
            val cbAssets = cbObj["assets"]?.jsonArray?.mapNotNull { el ->
                val o = el.jsonObject
                val n = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val u = o["browser_download_url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val s = o["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                CandidateAsset(n, s, u)
            }.orEmpty()
            val ranked = rankApkAssets(cbAssets, keyword, AbiChoice.AUTO, deviceAbis)
            if (ranked.isNotEmpty()) {
                return ranked.map { best ->
                    ResolvedReleaseAsset(tag, best.name, best.url, best.size, best.abiLabel, "Codeberg Releases")
                }
            }
        }
        return emptyList()
    }

    private suspend fun resolveVariantsFromGitlabRepo(
        repo: String,
        keyword: String,
        deviceAbis: List<String>,
    ): List<ResolvedReleaseAsset> {
        gitlabReleaseAssets(repo)?.let { (tag, assets) ->
            val ranked = rankApkAssets(assets, keyword, AbiChoice.AUTO, deviceAbis)
            if (ranked.isNotEmpty()) {
                return ranked.map { best ->
                    ResolvedReleaseAsset(tag, best.name, best.url, best.size, best.abiLabel, "GitLab Releases")
                }
            }
        }
        return emptyList()
    }

    private suspend fun gitlabReleaseAssets(repo: String): Pair<String, List<CandidateAsset>>? = runCatching {
        val encoded = repo.replace("/", "%2F")
        val glText = HttpClientProvider.fetchAbsoluteText("https://gitlab.com/api/v4/projects/$encoded/releases")
        val arr = json.decodeFromString<JsonArray>(glText)
        val rel = arr.firstOrNull()?.jsonObject ?: return@runCatching null
        (rel["tag_name"]?.jsonPrimitive?.content ?: "latest") to gitlabAssets(repo, rel)
    }.getOrNull()

    private suspend fun gitlabAssets(repo: String, rel: JsonObject): List<CandidateAsset> {
        val links = rel["assets"]?.jsonObject?.get("links")?.jsonArray.orEmpty()
        val fromLinks = links.mapNotNull { el ->
            val o = el.jsonObject
            val u = o["direct_asset_url"]?.jsonPrimitive?.content
                ?: o["url"]?.jsonPrimitive?.content
                ?: return@mapNotNull null
            // The link's label can be anything, such as "Download".
            val fileName = u.substringAfterLast('/').substringBefore('?')
            val label = o["name"]?.jsonPrimitive?.content ?: fileName
            CandidateAsset(if (fileName.endsWith(".apk", ignoreCase = true) && !label.endsWith(".apk", ignoreCase = true)) fileName else label, 0L, u)
        }
        if (fromLinks.any { it.name.endsWith(".apk", ignoreCase = true) || it.url.contains(".apk", ignoreCase = true) }) {
            return fromLinks
        }
        val desc = rel["description"]?.jsonPrimitive?.content.orEmpty()
        val inNotes = Regex("""\(([^)\s"']+\.apk)\)""", RegexOption.IGNORE_CASE).findAll(desc).map { it.groupValues[1] }.toList()
        // Files attached to the notes are served under the project's number, not its name.
        val base = if (inNotes.any { it.startsWith("/uploads/") }) {
            val project = json.decodeFromString<JsonObject>(
                HttpClientProvider.fetchAbsoluteText("https://gitlab.com/api/v4/projects/${repo.replace("/", "%2F")}"),
            )
            "https://gitlab.com/-/project/${project["id"]?.jsonPrimitive?.content}"
        } else {
            "https://gitlab.com/$repo"
        }
        val fromDesc = inNotes.map { raw ->
            val fullUrl = if (raw.startsWith("http")) raw else "$base/${raw.trimStart('/')}"
            CandidateAsset(fullUrl.substringAfterLast('/'), 0L, fullUrl)
        }
        return fromLinks + fromDesc
    }

    private suspend fun resolveFromHostApi(
        repo: String,
        keyword: String,
        abiOverride: AbiChoice? = null,
        link: String = "",
    ): ResolvedReleaseAsset? = when {
        // The same owner/name can be different people on different hosts, so a known host is the only one asked.
        link.startsWith("https://gitlab.com/") -> resolveFromGitlabRepo(repo, keyword, abiOverride)
        link.startsWith("https://codeberg.org/") -> resolveFromCodebergRepo(repo, keyword, abiOverride)
        else -> resolveFromGithubRepo(repo, keyword, abiOverride)
            ?: resolveFromGitlabRepo(repo, keyword, abiOverride)
            ?: resolveFromCodebergRepo(repo, keyword, abiOverride)
    }

    private suspend fun resolveFromGithubRepo(
        repo: String,
        keyword: String,
        abiOverride: AbiChoice? = null,
    ): ResolvedReleaseAsset? {
        runCatching {
            val ghText = HttpClientProvider.fetchAbsoluteText("https://api.github.com/repos/$repo/releases/latest")
            val ghObj = json.decodeFromString<JsonObject>(ghText)
            val tag = ghObj["tag_name"]?.jsonPrimitive?.content ?: "latest"
            val ghAssets = ghObj["assets"]?.jsonArray?.mapNotNull { el ->
                val o = el.jsonObject
                val n = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val u = o["browser_download_url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val s = o["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                CandidateAsset(n, s, u)
            }.orEmpty()
            pickBestApkAsset(ghAssets, keyword, abiOverride)?.let { best ->
                return ResolvedReleaseAsset(tag, best.name, best.url, best.size, best.abiLabel, "GitHub Releases")
            }
        }

        // Un-ratelimited GitHub HTML fallback when API hits 403 rate limit
        fetchGithubReleaseByHtml(repo)?.let { (tag, htmlAssets) ->
            pickBestApkAsset(htmlAssets, keyword, abiOverride)?.let { best ->
                return ResolvedReleaseAsset(tag, best.name, best.url, best.size, best.abiLabel, "GitHub Releases")
            }
        }

        runCatching {
            val relText = HttpClientProvider.fetchAbsoluteText("https://api.github.com/repos/$repo/releases?per_page=8")
            val releases = json.decodeFromString<JsonArray>(relText)
            for (relEl in releases) {
                val ghObj = relEl.jsonObject
                val tag = ghObj["tag_name"]?.jsonPrimitive?.content ?: "latest"
                val ghAssets = ghObj["assets"]?.jsonArray?.mapNotNull { el ->
                    val o = el.jsonObject
                    val n = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val u = o["browser_download_url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val s = o["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    CandidateAsset(n, s, u)
                }.orEmpty()
                pickBestApkAsset(ghAssets, keyword, abiOverride)?.let { best ->
                    return ResolvedReleaseAsset(tag, best.name, best.url, best.size, best.abiLabel, "GitHub Releases")
                }
            }
        }
        return null
    }

    private suspend fun resolveFromGitlabRepo(
        repo: String,
        keyword: String,
        abiOverride: AbiChoice? = null,
    ): ResolvedReleaseAsset? {
        val (tag, glAssets) = gitlabReleaseAssets(repo) ?: return null
        pickBestApkAsset(glAssets, keyword, abiOverride)?.let { best ->
            return ResolvedReleaseAsset(tag, best.name, best.url, best.size, best.abiLabel, "GitLab Releases")
        }
        return null
    }

    private suspend fun resolveFromCodebergRepo(
        repo: String,
        keyword: String,
        abiOverride: AbiChoice? = null,
    ): ResolvedReleaseAsset? {
        runCatching {
            val cbText = HttpClientProvider.fetchAbsoluteText("https://codeberg.org/api/v1/repos/$repo/releases/latest")
            val cbObj = json.decodeFromString<JsonObject>(cbText)
            val tag = cbObj["tag_name"]?.jsonPrimitive?.content ?: "latest"
            val cbAssets = cbObj["assets"]?.jsonArray?.mapNotNull { el ->
                val o = el.jsonObject
                val n = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val u = o["browser_download_url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val s = o["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                CandidateAsset(n, s, u)
            }.orEmpty()
            pickBestApkAsset(cbAssets, keyword, abiOverride)?.let { best ->
                return ResolvedReleaseAsset(tag, best.name, best.url, best.size, best.abiLabel, "Codeberg Releases")
            }
        }
        return null
    }

    suspend fun fetchMorpheBuildsFromRepo(repoSlug: String): Result<List<MorpheRepoAsset>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanRepo = repoSlug.trim()
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .trim('/')
            require(cleanRepo.contains('/')) { "Enter repo as owner/repo" }

            val targetRepos = listOf(cleanRepo)

            val found = mutableListOf<MorpheRepoAsset>()
            val seenAssets = HashSet<String>()
            var primarySucceeded = false

            coroutineScope {
                val perRepo = targetRepos.map { repoName ->
                    async {
                        runCatching {
                            val text = HttpClientProvider.fetchAbsoluteText("https://api.github.com/repos/$repoName/releases?per_page=8")
                            val arr = json.decodeFromString<JsonArray>(text)
                            val items = mutableListOf<MorpheRepoAsset>()
                            for (rel in arr) {
                                val obj = rel.jsonObject
                                val tag = obj["tag_name"]?.jsonPrimitive?.content ?: "latest"
                                val assets = obj["assets"]?.jsonArray.orEmpty()
                                for (el in assets) {
                                    val o = el.jsonObject
                                    val n = o["name"]?.jsonPrimitive?.content ?: continue
                                    val u = o["browser_download_url"]?.jsonPrimitive?.content ?: continue
                                    val low = n.lowercase(Locale.ROOT)
                                    if (!low.endsWith(".apk") || low.contains("debug")) continue
                                    if (low.contains("disney_plus") || low.contains("disney+")) continue
                                    val sz = o["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                                    val szLabel = if (sz > 0L) String.format(Locale.US, "%.1f MB", sz / (1024.0 * 1024.0)) else "ARM64"
                                    items.add(MorpheRepoAsset(tag = tag, assetName = n, downloadUrl = u, sizeBytes = sz, sizeLabel = szLabel, repoSlug = repoName))
                                }
                            }
                            repoName to items
                        }
                    }
                }.awaitAll()

                perRepo.forEachIndexed { index, res ->
                    res.onSuccess { (repoName, items) ->
                        if (index == 0) primarySucceeded = true
                        for (a in items) {
                            val norm = a.assetName.lowercase(Locale.ROOT)
                            if (seenAssets.add("$repoName:$norm")) {
                                found.add(a)
                            }
                        }
                    }
                }
            }

            if (!primarySucceeded && found.isEmpty()) {
                error("Could not reach $cleanRepo")
            }
            found
        }
    }

    private suspend fun resolveFromFdroid(packageName: String): ResolvedReleaseAsset? =
        runCatching { FdroidPage.read(packageName)?.file }.getOrNull()

    /**
     * The release behind a link someone tapped, or null when it has no APK for this phone.
     * Fails when the page could not be read.
     */
    suspend fun linkedRelease(link: ReleaseLink, preReleases: Boolean = false, fileHas: String = ""): LinkedRelease? = withContext(Dispatchers.IO) {
        coroutineScope {
            // Reading the catalog takes a moment on a cold start, so the site is asked at the same time.
            val catalog = async { observeAllApps().first { it.isNotEmpty() } }
            // Some projects publish their files only on F-Droid.
            releaseBehind(link, catalog, preReleases, fileHas) ?: link.takeIf { fileHas.isEmpty() }?.onFdroid(catalog.await())?.let { page ->
                releaseBehind(page, catalog)?.let { LinkedRelease(it.entry.copy(id = link.id), it.files) }
            }
        }
    }

    /** What the store itself knows about a link, without asking anyone. */
    suspend fun listedBehind(link: ReleaseLink): HandsetAppItem? =
        withContext(Dispatchers.IO) {
            val apps = observeAllApps().first { it.isNotEmpty() }
            link.listedIn(apps) ?: if (link.host != LinkHost.GITHUB) null else {
                // The store takes some apps from F-Droid, whose list also names their GitHub projects.
                val packages = context.assets.open("known_apps.txt").bufferedReader().useLines { Sideloaded.packagesOf(link.project, it) }
                apps.filter { it.packageName in packages && it.trustTier != TrustTier.UNOFFICIAL && !it.id.startsWith("radar:") }.singleOrNull()
            }
        }

    /** Matches files on the phone with the apps of F-Droid and IzzyOnDroid, using only the list shipped with the app. */
    // shortcut: versions are as old as this release, publish the list beside prices.json when that hides too many updates
    suspend fun sideloaded(looksAfter: Set<String>): SideloadReport = withContext(Dispatchers.IO) {
        val apps = DeviceScannerEngine.fromFiles(context).filter { it.packageName != HANDSET_STORE_PACKAGE }
        context.assets.open("known_apps.txt").bufferedReader().useLines { Sideloaded.match(apps, looksAfter, it) }
    }

    /** The same app on F-Droid or IzzyOnDroid, for when Google Play will not give it. */
    suspend fun onOpenShelf(packageName: String): ReleaseLink? = withContext(Dispatchers.IO) {
        listOf(LinkHost.FDROID, LinkHost.IZZY).firstOrNull { host ->
            runCatching { if (host == LinkHost.IZZY) FdroidPage.readIzzy(packageName) else FdroidPage.read(packageName) }
                .onFailure { if (it is CancellationException) throw it }.getOrNull() != null
        }?.let { ReleaseLink(it, packageName) }
    }

    private suspend fun releaseBehind(
        link: ReleaseLink,
        catalog: Deferred<List<HandsetAppItem>>,
        preReleases: Boolean = false,
        fileHas: String = "",
    ): LinkedRelease? {
        if (link.host == LinkHost.PLAY) return play.release(link.project)
        if (link.host.byPackage) {
            val page = (if (link.host == LinkHost.IZZY) FdroidPage.readIzzy(link.project) else FdroidPage.read(link.project))
                ?: return null
            val listed = link.listedIn(catalog.await())
            return LinkedRelease(
                RadarRepoEntity(
                    id = link.id,
                    name = listed?.name ?: page.name.ifBlank { link.project },
                    author = link.host.label,
                    repoUrl = link.source,
                    packageName = link.project,
                    latestVersion = page.file.versionTag,
                    sizeLabel = page.sizeLabel,
                    downloadUrl = page.file.downloadUrl,
                    iconUrl = listed?.iconUrl ?: page.icon,
                    description = page.about,
                    notes = page.news,
                ),
                listOf(page.file),
            )
        }

        val release: JsonObject?
        val tag: String
        val files: List<CandidateAsset>
        val releases = runCatching { releasesOf(link, preReleases) }.getOrElse { problem ->
            // GitHub's hourly limit for people without an account. The page itself still answers, without notes or sizes.
            if (link.host != LinkHost.GITHUB) throw problem
            null
        }
        val listed = link.listedIn(catalog.await())
        val keyword = listed?.fileMatch.orEmpty()
        fun wanted(all: List<CandidateAsset>) = if (fileHas.isEmpty()) all else all.filter { it.name.contains(fileHas, ignoreCase = true) }
        if (releases != null) {
            val fitting = releases.firstNotNullOfOrNull { candidate ->
                runnable(wanted(assetsOf(link, candidate)), link, keyword).takeIf { it.isNotEmpty() }?.let { candidate to it }
            } ?: return null
            release = fitting.first
            files = fitting.second
            tag = release["tag_name"]?.jsonPrimitive?.content.orEmpty()
        } else {
            val (name, assets) = fetchGithubReleaseByHtml(link.project, link.tag) ?: error("Could not read the release")
            release = null
            tag = name
            files = runnable(wanted(assets), link, keyword).ifEmpty { return null }
        }
        return LinkedRelease(
            RadarRepoEntity(
                id = link.id,
                name = listed?.name ?: link.name,
                author = link.project.substringBefore('/'),
                repoUrl = link.source,
                packageName = listed?.packageName.orEmpty(),
                latestVersion = tag,
                sizeLabel = sizeLabel(files.first().size),
                downloadUrl = files.first().url,
                iconUrl = listed?.iconUrl ?: link.icon,
                includePreReleases = preReleases || release?.get("prerelease")?.jsonPrimitive?.content == "true",
                assetFilter = fileHas,
                notes = readableNotes(((release?.get("body") ?: release?.get("description")) as? JsonPrimitive)?.contentOrNull.orEmpty()),
            ),
            files.map { ResolvedReleaseAsset(tag, it.name, it.url, it.size, it.abiLabel, "${link.host.label} Releases", older = link.tag.isNotEmpty()) },
        )
    }

    /** The release a link names, or the newest ones. Pre-releases come last unless they are asked for. */
    private suspend fun releasesOf(link: ReleaseLink, preReleases: Boolean): List<JsonObject> {
        val api = when (link.host) {
            LinkHost.GITLAB -> "https://gitlab.com/api/v4/projects/${link.project.replace("/", "%2F")}/releases"
            LinkHost.CODEBERG -> "https://codeberg.org/api/v1/repos/${link.project}/releases"
            else -> "https://api.github.com/repos/${link.project}/releases"
        }
        if (link.tag.isEmpty()) {
            val some = if (link.host == LinkHost.CODEBERG) "limit=10" else "per_page=10"
            return json.decodeFromString<JsonArray>(HttpClientProvider.fetchAbsoluteText("$api?$some")).map { it.jsonObject }
                .sortedBy { !preReleases && it["prerelease"]?.jsonPrimitive?.content == "true" }
        }
        val one = if (link.host == LinkHost.GITLAB) "$api/${inAddress(link.tag)}" else "$api/tags/${inAddress(link.tag)}"
        return listOf(json.decodeFromString<JsonObject>(HttpClientProvider.fetchAbsoluteText(one)))
    }

    private suspend fun assetsOf(link: ReleaseLink, release: JsonObject): List<CandidateAsset> =
        if (link.host == LinkHost.GITLAB) {
            gitlabAssets(link.project, release)
        } else {
            release["assets"]?.jsonArray?.mapNotNull { element ->
                val o = element.jsonObject
                val name = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val url = o["browser_download_url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                CandidateAsset(name, o["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L, url)
            }.orEmpty()
        }

    /**
     * The APKs of a release this phone can run. First comes the file the link names, or else the one the store
     * installs for this app, or else the most open build of those named after the project, as some releases carry a second app.
     */
    private fun runnable(assets: List<CandidateAsset>, link: ReleaseLink, keyword: String): List<CandidateAsset> {
        val cpus = Build.SUPPORTED_ABIS.toSet() + "universal"
        fun best(list: List<CandidateAsset>, word: String = "") = pickBestApkAsset(list, word)?.takeIf { it.abiLabel in cpus }
        fun mostOpen(list: List<CandidateAsset>) =
            list.groupBy { flavorRank(it.name, link.name) }.toSortedMap().values.firstNotNullOfOrNull { best(it) }
        val project = SwapFinder.plain(link.name)
        val first = best(assets.filter { it.name == link.file })
            ?: keyword.takeIf { it.isNotBlank() && it != "apk" }?.let { best(assets, it) }
            ?: mostOpen(assets.filter { project in SwapFinder.plain(it.name) })
            ?: mostOpen(assets) ?: return emptyList()
        return (listOf(first) + assets.mapNotNull { best(listOf(it)) }).distinctBy { it.name }
    }

    suspend fun addToPlan(appIds: List<String>) = dao.insertPlanItems(appIds.map { PlanItemEntity(appId = it) })

    private fun pickBestApkAsset(
        assets: List<CandidateAsset>,
        keyword: String,
        abiOverride: AbiChoice? = null,
    ): CandidateAsset? =
        selectBestApkAsset(
            assets = assets,
            keyword = keyword,
            abiPreference = abiOverride ?: abiPreference,
            deviceAbis = Build.SUPPORTED_ABIS.map { it.lowercase(Locale.ROOT) },
        )

    private fun hostLabelFor(url: String): String = when {
        url.contains("github.com", ignoreCase = true) -> "GitHub Releases"
        url.contains("gitlab.com", ignoreCase = true) -> "GitLab Releases"
        url.contains("codeberg.org", ignoreCase = true) -> "Codeberg Releases"
        url.contains("f-droid.org", ignoreCase = true) -> "F-Droid Official"
        else -> "Official Host"
    }
    // Modular Cartridges (handset://repo/add?url=...)

    fun observeCartridges(): Flow<List<CartridgeEntity>> = dao.observeCartridges()

    suspend fun addOrSyncCartridge(url: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val text = HttpClientProvider.fetchAbsoluteText(url)
            val feed = runCatching {
                json.decodeFromString<CartridgeFeed>(text)
            }.getOrElse {
                val list = json.decodeFromString<List<CatalogAppRecord>>(text)
                CartridgeFeed(name = url.substringAfter("://").substringBefore('/'), apps = list)
            }
            dao.clearCartridgeApps(feed.name)
            val entities = feed.apps.map { a ->
                // Older cartridges name the project only by its page.
                val repo = a.repo.ifBlank { a.officialSite.substringAfter("https://github.com/", "").split('/').take(2).joinToString("/") }
                CachedAppEntity(
                    id = "${feed.name}:${a.id.ifBlank { a.packageName }}",
                    name = a.name,
                    packageName = a.packageName,
                    author = a.author,
                    description = a.description,
                    iconUrl = a.icon,
                    category = a.category,
                    version = a.version,
                    size = a.size,
                    repo = repo.lowercase(Locale.ROOT),
                    downloadUrl = a.downloadUrl,
                    fileMatch = a.fileMatch,
                    cartridgeName = feed.name,
                )
            }
            dao.upsertApps(entities)
            dao.upsertCartridge(
                CartridgeEntity(
                    url = url,
                    title = feed.name,
                    enabled = true,
                    appCount = entities.size,
                    lastSyncedAt = System.currentTimeMillis(),
                ),
            )
            entities.size
        }
    }

    suspend fun toggleCartridge(cartridge: CartridgeEntity) {
        dao.upsertCartridge(cartridge.copy(enabled = !cartridge.enabled))
    }

    suspend fun removeCartridge(cartridge: CartridgeEntity) {
        dao.clearCartridgeApps(cartridge.title)
        dao.deleteCartridge(cartridge.url)
    }

    internal data class CandidateAsset(
        val name: String,
        val size: Long,
        val url: String,
        val abiLabel: String = "universal",
    )

    private fun CatalogAppRecord.releaseAssets(): List<CandidateAsset> = files.map { file ->
        CandidateAsset(file.name, file.bytes, file.url.ifEmpty { downloadUrl.substringBeforeLast('/') + "/" + file.name })
    }

    companion object {
        private val DATES_LOCK = Any()
        const val HANDSET_STORE_APP_ID = "handset-store"
        const val HANDSET_STORE_PACKAGE = "app.handset.store"
        const val HANDSET_STORE_REPO = "sunraku-dev7/handset-store"
        const val DEFAULT_SELF_UPDATE_FALLBACK_URL = "https://handset-catalog.handset-store.workers.dev/handset-store-latest.apk"
        const val DEFAULT_MORPHE_BUILDS_REPO = "nullcpy/rvb"
        private const val PAGE_ASKS_AGAIN_MS = 10 * 60_000L
        private const val PATCHED_INDEX = "https://raw.githubusercontent.com/nullcpy/nullcpy.github.io/main/data.json"
        /** Build sources the store no longer uses. Catalogs published or cached earlier can still name them. */
        val RETIRED_BUILD_REPOS = setOf(
            "sunrakudev7/handset-builds",
            "x-abhishek-x/morphe-automated-build-scripts",
            "krvstek/uni-apks",
            "monsivamon/morpheapp-apk",
        )

        private val EXCLUDED_APP_IDS: Set<String> = setOf(
            "disney-plus-morphe",
            "prime-video-morphe",
            "crunchyroll-morphe",
            "twitch-morphe",
        )

        private val RECOMMENDED_IDS: Set<String> = setOf(
            // Media, music, and reading picks
            "youtube-morphe", "youtube-music-morphe", "newpipe", "outertune", "metrolist",
            "spotube", "simpmusic", "auxio", "antennapod", "seal",
            "cloudstream", "watchwave", "findroid", "jellyfin-android", "kodi",
            "anikku", "kazumi", "xtra",
            "adobe-lightroom-morphe", "duolingo-morphe",
            "runnerup", "flexify", "fitotrack", "loop-habit-tracker",
            // Social and privacy tools
            "instagram-morphe", "facebook-morphe", "messenger-morphe",
            "twitter-morphe", "reddit-morphe", "tiktok-morphe",
            "discord-morphe", "telegram-reseam",
            "bluesky", "mastodon", "tusky", "session",
            "proton-vpn-morphe", "bitwarden", "aegis-authenticator", "keepassdx",
            "rethink-app", "truecaller-morphe", "spamblocker", "fossify-contacts", "signal-android",
            // DeGoogle -> Morphe / top replacements
            "google-photos-morphe", "ente-photos", "proton-mail-morphe", "thunderbird-android",
            "googlekeyboard-morphe", "brave-browser", "cromite", "organic-maps", "osmand", "nextcloud", "rtranslator",
            // Customization -> Morphe Pro launchers & icons first, then FOSS launchers
            "smart-launcher-6-morphe", "niagara-launcher-morphe", "nova-launcher-morphe",
            "lawnchair", "kvaesitso", "breezy-weather", "colorblendr",
            // Utilities -> Morphe Pro utilities first, then Sheet FOSS picks
            "wps-office-morphe", "camscanner-morphe", "solid-explorer-morphe", "rar-morphe",
            "ticktick-morphe", "xodo-morphe", "tasker-morphe", "macrodroid-morphe",
            "oss-documentscanner", "pocketpal-ai", "my-expenses", "tasks-org", "super-productivity",
            "mj-pdf", "librera-reader", "koreader", "logseq", "markor", "joplin", "saber", "standard-notes",
            "amaze-file-manager", "material-files", "sd-maid-se", "fossify-gallery", "localsend", "syncthing-android",
            "rustdesk", "gadgetbridge", "feeder", "readyou", "vlc",
            // Open Source
            "obtainium", "aurora-store", "microg-re", "morphe", "droid-ify", "neo-store", "accrescent", "shizuku",
            // AI & Trending Gems
            "rikkahub", "image-toolbox", "book-s-story", "capy-reader", "mpvex", "streamyfin", "vivi-music", "kreate", "pixelplayer",
            // Privacy extras
            "pinterest-morphe", "stratum", "shizuwall", "ironfox",
        )

        private fun normalizeReplacesLabel(raw: String): String = when (raw.trim()) {
            "Gmail App" -> "Gmail"
            "Netflix / Hotstar", "Netflix", "Prime Video / Plex" -> "Netflix & Streaming"
            "Chrome Passwords", "Cloud Password Sync" -> "Password Manager"
            "Xiaomi File Manager", "OEM File Manager" -> "File Explorers"
            "Cluttered Home Grid" -> "Niagara Launcher"
            "Adobe Scan" -> "CamScanner / Adobe Scan"
            else -> raw
        }

        private val DYNAMIC_APP_SWAPS: Map<String, Pair<UpgradeCategory, String>> = mapOf(
            // DeGoogle
            "brave-browser" to (UpgradeCategory.DEGOOGLE to "Chrome"),
            "ironfox" to (UpgradeCategory.DEGOOGLE to "Chrome"),
            "duckduckgo-privacy-browser" to (UpgradeCategory.DEGOOGLE to "Chrome"),
            "weblibre" to (UpgradeCategory.DEGOOGLE to "Chrome"),
            "proton-mail-morphe" to (UpgradeCategory.DEGOOGLE to "Gmail"),
            "fairemail" to (UpgradeCategory.DEGOOGLE to "Gmail"),
            "google-photos-morphe" to (UpgradeCategory.DEGOOGLE to "Google Photos"),
            "immich" to (UpgradeCategory.DEGOOGLE to "Google Photos"),
            "googlekeyboard-morphe" to (UpgradeCategory.DEGOOGLE to "Gboard"),
            "heliboard" to (UpgradeCategory.DEGOOGLE to "Gboard"),
            "leantype-keyboard" to (UpgradeCategory.DEGOOGLE to "Gboard"),
            "florisboard" to (UpgradeCategory.DEGOOGLE to "Gboard"),
            "thumb-key" to (UpgradeCategory.DEGOOGLE to "Gboard"),
            "rtranslator" to (UpgradeCategory.DEGOOGLE to "Google Translate"),
            "firefox-translator" to (UpgradeCategory.DEGOOGLE to "Google Translate"),
            "cryptomator" to (UpgradeCategory.DEGOOGLE to "Google Drive"),

            // Cancel Subscriptions (Morphe recommended first, then alternatives!)
            "libretube" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "YouTube"),
            "noutube" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "YouTube"),
            "ytdlnis" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "YouTube"),
            "outertune" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Spotify"),
            "metrolist" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Spotify"),
            "archivetune" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Spotify"),
            "kreate" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Spotify"),
            "bloomee" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Spotify"),
            "riplay" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Spotify"),
            "musify" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Spotify"),
            "vivi-music" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Spotify"),
            "auxio" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Poweramp & Audio"),
            "pixelplayer" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Poweramp & Audio"),
            "retro-music" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Poweramp & Audio"),
            "chocola" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Poweramp & Audio"),
            "antennapod" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Audible & Podcasts"),
            "podaura" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Audible & Podcasts"),
            "voice" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Audible & Podcasts"),
            "findroid" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Netflix & Streaming"),
            "streamyfin" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Netflix & Streaming"),
            "kodi" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Netflix & Streaming"),
            "vlc" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Netflix & Streaming"),
            "mpvex" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Netflix & Streaming"),
            "nextplayer" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Netflix & Streaming"),
            "nuvio" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Netflix & Streaming"),
            "cloudstream" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Netflix & Streaming"),
            "mihon" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Crunchyroll & Anime"),
            "xtra" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Twitch"),
            "adobe-lightroom-morphe" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Lightroom"),
            "fitotrack" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Strava & Fitness"),
            "runnerup" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Strava & Fitness"),
            "gadgetbridge" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Strava & Fitness"),
            "duolingo-morphe" to (UpgradeCategory.SUBSCRIPTIONS_MEDIA to "Duolingo"),

            // Privacy (Mainstream Piko/Morphe social apps + vaults/trackers/VPN)
            "instagram-morphe" to (UpgradeCategory.PRIVACY to "Instagram"),
            "facebook-morphe" to (UpgradeCategory.PRIVACY to "Facebook"),
            "messenger-morphe" to (UpgradeCategory.PRIVACY to "Messenger"),
            "twitter-morphe" to (UpgradeCategory.PRIVACY to "X / Twitter"),
            "bluesky" to (UpgradeCategory.PRIVACY to "X / Twitter"),
            "mastodon" to (UpgradeCategory.PRIVACY to "X / Twitter"),
            "pachli" to (UpgradeCategory.PRIVACY to "X / Twitter"),
            "reddit-morphe" to (UpgradeCategory.PRIVACY to "Reddit"),
            "infinity-for-reddit" to (UpgradeCategory.PRIVACY to "Reddit"),
            "pinterest-morphe" to (UpgradeCategory.PRIVACY to "Pinterest"),
            "tiktok-morphe" to (UpgradeCategory.PRIVACY to "TikTok"),
            "discord-morphe" to (UpgradeCategory.PRIVACY to "Discord"),
            "telegram-reseam" to (UpgradeCategory.PRIVACY to "Telegram"),
            "nekogram" to (UpgradeCategory.PRIVACY to "Telegram"),
            "truecaller-morphe" to (UpgradeCategory.PRIVACY to "Truecaller"),
            "spamblocker" to (UpgradeCategory.PRIVACY to "Truecaller"),
            "2fas-android" to (UpgradeCategory.PRIVACY to "Google Authenticator"),
            "stratum" to (UpgradeCategory.PRIVACY to "Google Authenticator"),
            "keepassdx" to (UpgradeCategory.PRIVACY to "Password Manager"),
            "flauth" to (UpgradeCategory.PRIVACY to "Google Authenticator"),
            "adaway" to (UpgradeCategory.PRIVACY to "App Trackers"),
            "dnsnet" to (UpgradeCategory.PRIVACY to "App Trackers"),
            "shizuwall" to (UpgradeCategory.PRIVACY to "App Trackers"),
            "proton-vpn-morphe" to (UpgradeCategory.PRIVACY to "Ad-Filled Free VPNs"),
            "redreader" to (UpgradeCategory.PRIVACY to "Reddit"),
            "nora" to (UpgradeCategory.PRIVACY to "Instagram"),
            "signal-android" to (UpgradeCategory.PRIVACY to "WhatsApp / Chat"),
            "session" to (UpgradeCategory.PRIVACY to "WhatsApp / Chat"),
            "element-x" to (UpgradeCategory.PRIVACY to "WhatsApp / Chat"),

            // Open Source
            "shizustore" to (UpgradeCategory.OPEN_SOURCE to "Google Play Store"),
            "droid-ify" to (UpgradeCategory.OPEN_SOURCE to "Google Play Store"),
            "neo-store" to (UpgradeCategory.OPEN_SOURCE to "Google Play Store"),
            "accrescent" to (UpgradeCategory.OPEN_SOURCE to "Google Play Store"),
            "morphe" to (UpgradeCategory.OPEN_SOURCE to "Patch Managers"),
            "universal-patch-manager" to (UpgradeCategory.OPEN_SOURCE to "Patch Managers"),

            // Customization (Smart Launcher Morphe, Niagara Morphe, Nova Morphe, Icon Pack Studio Morphe...)
            "smart-launcher-6-morphe" to (UpgradeCategory.CUSTOMIZATION to "Smart Launcher"),
            "nova-launcher-morphe" to (UpgradeCategory.CUSTOMIZATION to "Nova Launcher"),
            "niagara-launcher-morphe" to (UpgradeCategory.CUSTOMIZATION to "Niagara Launcher"),
            "olauncher" to (UpgradeCategory.CUSTOMIZATION to "OEM Home Launcher"),
            "escape-launcher" to (UpgradeCategory.CUSTOMIZATION to "OEM Home Launcher"),
            "fossify-launcher" to (UpgradeCategory.CUSTOMIZATION to "OEM Home Launcher"),
            "victoria-launcher" to (UpgradeCategory.CUSTOMIZATION to "OEM Home Launcher"),
            "lawnicons" to (UpgradeCategory.CUSTOMIZATION to "Noisy OEM Icons"),
            "weathermaster" to (UpgradeCategory.CUSTOMIZATION to "Ad-Filled Weather"),
            "ventusky-morphe" to (UpgradeCategory.CUSTOMIZATION to "Ad-Filled Weather"),
            "colorblendr" to (UpgradeCategory.CUSTOMIZATION to "System Styling"),
            "smartspacer" to (UpgradeCategory.CUSTOMIZATION to "System Styling"),
            "wall-you" to (UpgradeCategory.CUSTOMIZATION to "System Styling"),
            "paperize" to (UpgradeCategory.CUSTOMIZATION to "System Styling"),

            // Utilities (WPS Office Morphe + Libreon, CamScanner Morphe, Solid Explorer Morphe, RAR Morphe, TickTick Morphe...)
            "wps-office-morphe" to (UpgradeCategory.UTILITIES to "WPS Office"),
            "libreon" to (UpgradeCategory.UTILITIES to "WPS Office"),
            "fadocx" to (UpgradeCategory.UTILITIES to "WPS Office"),
            "camscanner-morphe" to (UpgradeCategory.UTILITIES to "CamScanner / Adobe Scan"),
            "openscan" to (UpgradeCategory.UTILITIES to "CamScanner / Adobe Scan"),
            "fairscan" to (UpgradeCategory.UTILITIES to "CamScanner / Adobe Scan"),
            "makeacopy" to (UpgradeCategory.UTILITIES to "CamScanner / Adobe Scan"),
            "solid-explorer-morphe" to (UpgradeCategory.UTILITIES to "Solid / File Explorers"),
            "amaze-file-manager" to (UpgradeCategory.UTILITIES to "Solid / File Explorers"),
            "material-files" to (UpgradeCategory.UTILITIES to "Solid / File Explorers"),
            "gander" to (UpgradeCategory.UTILITIES to "Solid / File Explorers"),
            "rar-morphe" to (UpgradeCategory.UTILITIES to "WinRAR / Archives"),
            "ticktick-morphe" to (UpgradeCategory.UTILITIES to "TickTick & Tasks"),
            "tasks-org" to (UpgradeCategory.UTILITIES to "TickTick & Tasks"),
            "super-productivity" to (UpgradeCategory.UTILITIES to "TickTick & Tasks"),
            "tomato" to (UpgradeCategory.UTILITIES to "TickTick & Tasks"),
            "loop-habit-tracker" to (UpgradeCategory.UTILITIES to "TickTick & Tasks"),
            "xodo-morphe" to (UpgradeCategory.UTILITIES to "Xodo / PDF & Ebooks"),
            "mj-pdf" to (UpgradeCategory.UTILITIES to "Xodo / PDF & Ebooks"),
            "book-s-story" to (UpgradeCategory.UTILITIES to "Xodo / PDF & Ebooks"),
            "librera-reader" to (UpgradeCategory.UTILITIES to "Xodo / PDF & Ebooks"),
            "koreader" to (UpgradeCategory.UTILITIES to "Xodo / PDF & Ebooks"),
            "pocketpal-ai" to (UpgradeCategory.UTILITIES to "ChatGPT / Cloud AI"),
            "rikkahub" to (UpgradeCategory.UTILITIES to "ChatGPT / Cloud AI"),
            "osmand" to (UpgradeCategory.DEGOOGLE to "Google Maps"),
            "rustdesk" to (UpgradeCategory.UTILITIES to "TeamViewer / Remote"),
            "tasker-morphe" to (UpgradeCategory.UTILITIES to "Tasker"),
            "macrodroid-morphe" to (UpgradeCategory.UTILITIES to "Tasker"),
            "notesnook" to (UpgradeCategory.UTILITIES to "Google Keep & Notes"),
            "logseq" to (UpgradeCategory.UTILITIES to "Google Keep & Notes"),
            "markor" to (UpgradeCategory.UTILITIES to "Google Keep & Notes"),
            "joplin" to (UpgradeCategory.UTILITIES to "Google Keep & Notes"),
            "saber" to (UpgradeCategory.UTILITIES to "Google Keep & Notes"),
            "standard-notes" to (UpgradeCategory.UTILITIES to "Google Keep & Notes"),
            "quillpad" to (UpgradeCategory.UTILITIES to "Google Keep & Notes"),
            "easynotes" to (UpgradeCategory.UTILITIES to "Google Keep & Notes"),
            "notallyx" to (UpgradeCategory.UTILITIES to "Google Keep & Notes"),
            "feeder" to (UpgradeCategory.UTILITIES to "RSS & News"),
            "readyou" to (UpgradeCategory.UTILITIES to "RSS & News"),
            "capy-reader" to (UpgradeCategory.UTILITIES to "RSS & News"),
            "feedflow" to (UpgradeCategory.UTILITIES to "RSS & News"),
            "image-toolbox" to (UpgradeCategory.UTILITIES to "OEM Ad Gallery"),
        )

        /**
         * The curated entry a catalog row stands for. A feed the user added gets none, so it can
         * never replace a listed app's download with its own by naming the same package.
         */
        internal fun <T> overlayFor(
            cartridgeName: String?,
            id: String,
            packageName: String,
            byId: Map<String, T>,
            byPackage: Map<String, T>,
        ): T? = if (cartridgeName != null) null else byId[id] ?: byPackage[packageName]

        /** 0 for a build named as the open one, 3 for one tied to Google's or Huawei's services. */
        internal fun flavorRank(file: String, project: String): Int {
            val name = file.lowercase(Locale.ROOT).replace(project.lowercase(Locale.ROOT), " ")
            val words = name.split(Regex("[^a-z0-9]+"))
            return when {
                "foss" in name || "floss" in name || "libre" in words -> 0
                listOf("gplay", "playstore", "googleplay", "huawei").any { it in name } || words.any { it in setOf("play", "google", "gms", "hms") } -> 3
                // These can carry a package name of their own.
                "fdroid" in name -> 2
                else -> 1
            }
        }

        internal fun selectBestApkAsset(
            assets: List<CandidateAsset>,
            keyword: String,
            abiPreference: AbiChoice,
            deviceAbis: List<String>,
        ): CandidateAsset? = rankApkAssets(assets, keyword, abiPreference, deviceAbis).firstOrNull()

        internal fun rankApkAssets(
            assets: List<CandidateAsset>,
            keyword: String,
            abiPreference: AbiChoice,
            deviceAbis: List<String>,
        ): List<CandidateAsset> {
            val apks = assets.filter { asset ->
                val lower = asset.name.lowercase(Locale.ROOT)
                lower.endsWith(".apk") &&
                    !lower.contains("debug") &&
                    !lower.contains("testapp") &&
                    !lower.contains(".idsig") &&
                    !lower.contains(".sha256") &&
                    !lower.contains(".sig") &&
                    !ReleaseAssetNames.isLinuxPackage(lower)
            }
            if (apks.isEmpty()) return emptyList()

            val kwFiltered = apks.filter { ReleaseAssetNames.matches(it.name, keyword) }
                .let { hits ->
                    // Names that start with the keyword beat names that only contain it.
                    hits.filter { it.name.startsWith(keyword, ignoreCase = true) }.ifEmpty { hits }
                }
            if (kwFiltered.isEmpty()) return emptyList()

            // F-Droid flavors can ship under a different package name, so use the regular build when both exist.
            val nonFdroid = kwFiltered.filter { asset ->
                val low = asset.name.lowercase(Locale.ROOT)
                "fdroid" !in low && "huawei" !in low
            }
            // Unless the F-Droid one is all this phone can run.
            fun runs(files: List<CandidateAsset>) = files.any { asset ->
                val cpus = ReleaseAssetNames.cpus(asset.name)
                cpus.isEmpty() || cpus.any { it in deviceAbis }
            }
            val regular = if (runs(nonFdroid)) nonFdroid else kwFiltered
            val pool = regular.filterNot { ReleaseAssetNames.isSpecial(it.name) }.takeIf(::runs) ?: regular
            val scored = pool.map { asset ->
                val lower = asset.name.lowercase(Locale.ROOT)
                var score = 0
                var abiLabel = "universal"

                val cpus = ReleaseAssetNames.cpus(lower)
                val matched = deviceAbis.firstOrNull { it in cpus }
                val hasArm64 = "arm64-v8a" in cpus
                val hasArmV7 = "armeabi-v7a" in cpus
                val hasX86_64 = "x86_64" in cpus
                // "arm64Universal" is for every arm64 phone, not for every processor.
                val isExplicitUniversal = cpus.isEmpty()

                when (abiPreference) {
                    AbiChoice.UNIVERSAL -> when {
                        lower.contains("universal") -> { score += 140; abiLabel = "universal" }
                        isExplicitUniversal -> { score += 120; abiLabel = "universal" }
                        matched != null -> {
                            score += 40
                            abiLabel = matched
                        }
                        else -> { score -= 50; abiLabel = "other-abi" }
                    }
                    AbiChoice.ARM64 -> when {
                        hasArm64 -> { score += 140; abiLabel = "arm64-v8a" }
                        isExplicitUniversal -> { score += 60; abiLabel = "universal" }
                        else -> { score -= 100; abiLabel = "other-abi" }
                    }
                    AbiChoice.ARMV7 -> when {
                        hasArmV7 -> { score += 140; abiLabel = "armeabi-v7a" }
                        isExplicitUniversal -> { score += 60; abiLabel = "universal" }
                        else -> { score -= 100; abiLabel = "other-abi" }
                    }
                    AbiChoice.X86_64 -> when {
                        hasX86_64 -> { score += 140; abiLabel = "x86_64" }
                        isExplicitUniversal -> { score += 60; abiLabel = "universal" }
                        else -> { score -= 100; abiLabel = "other-abi" }
                    }
                    AbiChoice.AUTO -> when {
                        matched != null -> {
                            score += if (matched == deviceAbis.firstOrNull()) 100 else 80
                            abiLabel = matched
                        }
                        isExplicitUniversal -> {
                            score += 65
                            abiLabel = "universal"
                        }
                        else -> {
                            score -= 100
                            abiLabel = if (hasArm64) "arm64-v8a" else if (hasArmV7) "armeabi-v7a" else if (hasX86_64) "x86_64" else "other-abi"
                        }
                    }
                }
                asset.copy(abiLabel = abiLabel) to score
            }

            // One release page can carry several versions of the same app. A version the device
            // can run wins first, then the newest version, then the closest ABI.
            val ranked = scored.sortedWith(
                compareByDescending<Pair<CandidateAsset, Int>> { it.second > 0 }
                    .thenBy(ReleaseAssetNames.newerFirst) { ReleaseAssetNames.version(it.first.name) }
                    .thenByDescending { it.second },
            ).map { it.first }
            val newestPerAbi = ranked.distinctBy { it.abiLabel }
                .associate { it.abiLabel to ReleaseAssetNames.version(it.name) }
            return ranked.filter { ReleaseAssetNames.version(it.name) == newestPerAbi[it.abiLabel] }
        }

        private val PATCH_UNLOCK_REGEX = Regex(
            """\b(?:unlock|enable|bypass|restore)\b[^.]{0,30}\b(?:pro|premium|prime|plus|patron|vip|club|full(?:\s+version)?|word|soundcloud\s+go|server\s+auditor|unlimited|all\s+features?|ad[- ]?free)\b|\b(?:pro|premium|prime|patron|vip)\s+(?:unlock|features?|mode)\b|\b(?:eyecon|fing|ticktick)\s+(?:premium|pro)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val PATCH_ADS_REGEX = Regex("""\b(?:hide|remove|disable|block|skip|mute|strip)\b[^.]{0,24}\bads?\b|\bad[- ]?free\b""", RegexOption.IGNORE_CASE)

        internal fun patchedUnlocksPlan(summary: String, entry: PriceEntry): Boolean {
            if (PATCH_UNLOCK_REGEX.containsMatchIn(summary)) return true
            val label = entry.serviceLabel.lowercase(Locale.ROOT)
            return ("without ads" in label || "spotify" in label || "pandora" in label || "youtube" in label || "truecaller" in label) &&
                PATCH_ADS_REGEX.containsMatchIn(summary)
        }
    }
}

/** The stable releases [pick] finds a file in, minus the newest, which the Get button already gives. */
fun olderOf(releases: JsonArray, pick: (JsonObject) -> ResolvedReleaseAsset?): List<ResolvedReleaseAsset> =
    releases.map { it.jsonObject }
        .filterNot { it["draft"]?.jsonPrimitive?.content == "true" || it["prerelease"]?.jsonPrimitive?.content == "true" }
        .mapNotNull(pick)
        .drop(1)
        .take(8)

internal fun encodeCatalogDates(dates: Map<String, Pair<String, String>>, json: kotlinx.serialization.json.Json): String =
    buildJsonObject {
        dates.forEach { (id, pair) ->
            put(id, JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(pair.first), kotlinx.serialization.json.JsonPrimitive(pair.second))))
        }
    }.toString()

internal fun decodeCatalogDates(raw: String, json: kotlinx.serialization.json.Json): Map<String, Pair<String, String>> =
    runCatching {
        json.parseToJsonElement(raw).jsonObject.mapValues { (_, el) ->
            val arr = el.jsonArray
            arr.getOrNull(0)?.jsonPrimitive?.content.orEmpty() to arr.getOrNull(1)?.jsonPrimitive?.content.orEmpty()
        }
    }.getOrDefault(emptyMap())

/** The same app as this maker builds it. */
internal fun HandsetAppItem.withPatch(pick: PatchChoice): HandsetAppItem = copy(
    downloadUrl = pick.apk,
    version = pick.version,
    packageName = pick.packageName.ifBlank { packageName },
    author = "NullForge (${pick.by})",
    sizeLabel = if (pick.bytes > 0) String.format(Locale.US, "%.1f MB", pick.bytes / (1024f * 1024f)) else sizeLabel,
    notesUrl = "",
    patchKey = pick.key,
    needs = pick.needs,
)

/** A download size a server gave, and when it did. */
@kotlinx.serialization.Serializable
internal data class AskedSize(val bytes: Long, val at: Long) {
    fun isOlderThan(days: Int, now: Long): Boolean = now - at > days * 86_400_000L
}

internal fun sizeLabel(bytes: Long): String =
    if (bytes > 0L) String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0)) else ""

/** A tag as part of a web address. Its slashes stay. */
internal fun inAddress(tag: String): String =
    tag.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

/** Whether [name] is about [version], so that 1.2 is not found in 1.2.3 or 11.2. */
private fun names(name: String, version: String): Boolean =
    version.any(Char::isDigit) && Regex("(?<![0-9.])${Regex.escape(version.trimStart('v', 'V'))}(?![0-9]|\\.[0-9])").containsMatchIn(name)

/** The notes of one release in a project's release feed: the one tagged [tag], else the one for [version], else the newest. */
internal fun feedNotes(feed: String, tag: String, version: String): String {
    val entries = feed.split("<entry>").drop(1).map { entry ->
        val name = Regex("/releases/tag/([^\"]+)\"").find(entry)?.groupValues?.get(1).orEmpty()
        name to Regex("<content[^>]*>(.*?)</content>", RegexOption.DOT_MATCHES_ALL).find(entry)?.groupValues?.get(1).orEmpty()
    }
    val chosen = if (tag.isNotEmpty()) entries.firstOrNull { it.first == tag } else entries.firstOrNull { names(it.first, version) } ?: entries.firstOrNull()
    fun plain(text: String) = text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
    // Escaped twice: once as a feed, once as a page.
    val html = plain(chosen?.second.orEmpty()).replace(Regex("<br ?/?>|</(p|li|h[1-6])>"), "\n")
    return plain(readableNotes(html)).takeUnless { it == "No content." }.orEmpty()
}

/** The part of a changelog file about [version], else its newest numbered part. */
internal fun changelogNotes(markdown: String, version: String): String {
    val parts = markdown.split(Regex("(?m)^(?=#{1,3} )"))
        .map { it.substringBefore('\n') to it.substringAfter('\n', "") }
        .filter { (heading, text) -> heading.any(Char::isDigit) && text.isNotBlank() }
    return readableNotes((parts.firstOrNull { names(it.first, version) } ?: parts.firstOrNull())?.second.orEmpty())
}

/** Release text without its markup, links and commit hashes, short enough for a dialog. */
internal fun readableNotes(markdown: String): String = markdown
    .replace(Regex("<[^>]+>|!\\[[^\\]]*]\\([^)]*\\)"), "")
    .replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
    // A hash mixes digits and letters. Part numbers and plain words stay.
    .replace(Regex("\\(?\\b(?=[a-f]*[0-9])(?=[0-9]*[a-f])[0-9a-f]{7,40}\\b\\)?"), "")
    .lines()
    .map { it.trim().trimStart('#', '*', '-', '+', '>', ' ').replace(Regex("[*`_]{1,3}(?=\\S)|(?<=\\S)[*`_]{1,3}"), "").trim() }
    .filter { it.isNotEmpty() && !it.startsWith("http") && !it.startsWith("Full Changelog", ignoreCase = true) }
    .take(40)
    .joinToString("\n") { it.take(220) }
