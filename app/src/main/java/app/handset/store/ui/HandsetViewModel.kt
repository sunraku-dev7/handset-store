package app.handset.store.ui

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.mapNotNull
import app.handset.store.data.repo.listedAs
import android.os.SystemClock
import app.handset.store.HandsetApp
import app.handset.store.data.remote.isLive
import app.handset.store.engine.DownloadServiceControlBus
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import app.handset.store.data.model.AppAppearance
import app.handset.store.ui.theme.SoundStyle
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.app.NotificationManagerCompat
import app.handset.store.engine.ApkDownloadManager
import app.handset.store.engine.SplitArchiveEngine
import java.util.zip.ZipFile
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.handset.store.BuildConfig
import app.handset.store.data.local.BookmarkEntity
import app.handset.store.data.local.CartridgeEntity
import app.handset.store.data.local.HandsetDatabase
import app.handset.store.data.local.RadarRepoEntity
import app.handset.store.data.local.PlanItemEntity
import app.handset.store.data.local.UserPreferences
import app.handset.store.data.model.AbiChoice
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.data.model.AppTierDetail
import app.handset.store.data.model.EffortLevel
import app.handset.store.data.model.FeedbackPromptConfig
import app.handset.store.data.model.FeedbackPromptState
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.network.CatalogSource
import app.handset.store.data.model.PriceEntry
import app.handset.store.data.model.ResolvedReleaseAsset
import app.handset.store.data.model.SelfUpdatePrompt
import app.handset.store.data.model.StarterCollection
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.model.TrustTier
import app.handset.store.data.model.UpgradeCategory
import app.handset.store.data.radar.ApkMirror
import app.handset.store.data.radar.RadarBackupEntry
import app.handset.store.data.remote.Prompt
import app.handset.store.data.remote.pickPrompt
import app.handset.store.data.remote.installDay
import app.handset.store.data.remote.beforeInstall
import app.handset.store.data.radar.RadarRepository
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.data.repo.QuizInput
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.ReceiptResult
import app.handset.store.engine.AppInstallManager
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.DeviceScanReport
import app.handset.store.engine.DeviceScannerEngine
import app.handset.store.engine.DownloadForegroundService
import app.handset.store.engine.InstallEvent
import app.handset.store.engine.InstallEvents
import app.handset.store.engine.InstalledAppMatch
import app.handset.store.engine.ShizukuBridge
import app.handset.store.ui.theme.HandsetHaptics
import app.handset.store.ui.theme.HandsetSoundEvent
import app.handset.store.ui.theme.HandsetSounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class MainTab { HOME, STORES, UPGRADE, COMMUNITY, PROFILE }

enum class StoresSection(val label: String) { MORPHE("Morphe"), RESEAM("Reseam"), SHIZUKU("Shizuku"), RADAR("Radar") }

enum class UpgradeSection(val label: String) { RECEIPT("Upgrade"), PLAN("Plan"), DEBLOAT("Debloat"), SYSTEM("System") }

object PlanProgressHelper {
    fun resolvePlanApps(
        planItems: List<PlanItemEntity>,
        appsById: Map<String, HandsetAppItem>,
        installedPackageNames: Set<String>,
    ): List<Pair<HandsetAppItem, Boolean>> {
        return planItems.mapNotNull { entity ->
            val app = appsById[entity.appId] ?: return@mapNotNull null
            val isInstalled = app.packageName.isNotBlank() && app.packageName in installedPackageNames
            app to (entity.completed || isInstalled)
        }
    }
}

object UpdatesLayoutHelper {
    fun partitionReadyUpdates(matches: List<InstalledAppMatch>): Pair<InstalledAppMatch?, List<InstalledAppMatch>> {
        val ready = matches.filter { it.hasUpdate && !it.isPendingBuild }
        val selfMatch = ready.firstOrNull { it.app.packageName == CatalogRepository.HANDSET_STORE_PACKAGE }
        val others = if (selfMatch == null) ready else ready.filterNot { it.app.packageName == CatalogRepository.HANDSET_STORE_PACKAGE }
        return selfMatch to others
    }
}

object FeedbackGateHelper {
    fun shouldShowFeedback(
        config: FeedbackPromptConfig?,
        launchCount: Int,
        handledId: String,
        hasSelfUpdatePrompt: Boolean,
    ): Boolean {
        if (config == null || !config.enabled || hasSelfUpdatePrompt) return false
        if (config.endpointUrl.trim().isEmpty()) return false
        if (launchCount < config.minLaunches.coerceAtLeast(1)) return false
        return handledId != config.id
    }
}

@Serializable
data class LocalBackupPayload(
    val bookmarks: List<String> = emptyList(),
    val planAppIds: List<String> = emptyList(),
    val completedAppIds: List<String> = emptyList(),
    val radar: List<RadarBackupEntry> = emptyList(),
)

@Immutable
data class ApkCleanupPrompt(
    val appId: String,
    val appName: String,
    val filePath: String,
    val sizeBytes: Long,
)

@Immutable
data class InstallIssuePrompt(
    val app: HandsetAppItem?,
    val appName: String,
    val packageName: String,
    val message: String,
    val isSignatureConflict: Boolean,
    val hasCachedApk: Boolean,
    val canUseSystemInstaller: Boolean = false,
    val needsUnknownSources: Boolean = false,
)

@Immutable
data class AbiPickPrompt(
    val app: HandsetAppItem,
    val variants: List<ResolvedReleaseAsset>,
)

@Immutable
data class HandsetUiState(
    val activeTab: MainTab = MainTab.HOME,
    val storesSection: StoresSection = StoresSection.MORPHE,
    val upgradeSection: UpgradeSection = UpgradeSection.RECEIPT,
    val showUpdates: Boolean = false,
    val updatesTab: Int = 0,
    val selectedCategory: StoreCategory = StoreCategory.UTILITY,
    val detailApp: HandsetAppItem? = null,
    val detailOrigin: String? = null,
    val detailRemote: AppTierDetail? = null,
    val allApps: List<HandsetAppItem> = emptyList(),
    val radarEntries: List<RadarRepoEntity> = emptyList(),
    val planItems: List<PlanItemEntity> = emptyList(),
    val bookmarks: Set<String> = emptySet(),
    val cartridges: List<CartridgeEntity> = emptyList(),
    val installedMatches: List<InstalledAppMatch> = emptyList(),
    val installedPackageNames: Set<String> = emptySet(),
    val installedVersionsByPackage: Map<String, String> = emptyMap(),
    val downloadStates: Map<String, AppInstallProgress> = emptyMap(),
    val currency: String = "INR",
    val languageTag: String = "",
    val showOnboardingSetup: Boolean = false,
    val includeUnofficialInTotal: Boolean = true,
    val unofficialAck: Boolean = false,
    val reducedMotion: Boolean = false,
    val soundEffects: Boolean = true,
    val soundVolume: Float = 1f,
    val soundRespectSilent: Boolean = true,
    val soundScrollTicks: Boolean = true,
    val soundStyle: SoundStyle = SoundStyle.BUBBLE,
    val appearance: AppAppearance = AppAppearance.DARK,
    val useShizuku: Boolean = false,
    val themeStyle: AppThemeStyle = AppThemeStyle.LIQUID_GLASS,
    val abiPreference: AbiChoice = AbiChoice.AUTO,
    val virusTotalApiKey: String = "",
    val vtApp: HandsetAppItem? = null,
    val inspectApp: HandsetAppItem? = null,
    val showSettings: Boolean = false,
    val isRefreshingRadar: Boolean = false,
    val morpheRepoSlug: String = CatalogRepository.DEFAULT_MORPHE_BUILDS_REPO,
    val isSyncingMorphe: Boolean = false,
    val morpheSyncStatus: String = "",
    val morpheLiveAssetCount: Int = 0,
    val showScanSheet: Boolean = false,
    val activeScanSweep: DeviceScanReport? = null,
    val draftScanConfig: ReceiptResult? = null,
    val activeReceipt: ReceiptResult? = null,
    val animateReceipt: Boolean = false,
    val recentlyRemovedPlan: Pair<PlanItemEntity, String>? = null,
    val lastQuiz: QuizInput = QuizInput(),
    val pendingUnofficialApp: HandsetAppItem? = null,
    val pendingApkCleanup: ApkCleanupPrompt? = null,
    val installIssuePrompt: InstallIssuePrompt? = null,
    val pendingAbiPick: AbiPickPrompt? = null,
    val leftoverApkCount: Int = 0,
    val sharedPlanPreview: List<HandsetAppItem>? = null,
    val selfUpdatePrompt: SelfUpdatePrompt? = null,
    val feedbackPrompt: FeedbackPromptState? = null,
    val remotePrompt: Prompt? = null,
    val announcements: List<Prompt> = emptyList(),
    val freshAnnouncements: Set<String> = emptySet(),
    val votedPolls: Set<String> = emptySet(),
    val unreadAnnouncements: Int = 0,
    val showAnnouncements: Boolean = false,
    val pendingCardId: String = "",
    val pendingPostId: Long = 0,
    /** A source a link asked to add, waiting for a yes. */
    val pendingSource: String? = null,
    val showOnboardingScanPrompt: Boolean = false,
    val showBeginnerTutorial: Boolean = false,
    val isUpdatingAll: Boolean = false,
    val isSyncing: Boolean = false,
    val syncStatusText: String = "Offline seed ready",
    val toastMessage: String? = null,
) {
    val appsById: Map<String, HandsetAppItem> by lazy(LazyThreadSafetyMode.NONE) {
        allApps.associateBy { it.id }
    }

    val planApps: List<Pair<HandsetAppItem, Boolean>> by lazy(LazyThreadSafetyMode.NONE) {
        PlanProgressHelper.resolvePlanApps(planItems, appsById, installedPackageNames)
    }

    val planTotalCount: Int get() = planApps.size

    val planCompletedCount: Int get() = planApps.count { it.second }

    val remainingUnswappedCount: Int get() = (planTotalCount - planCompletedCount).coerceAtLeast(0)

    val actionableUpdateCount: Int
        get() = installedMatches.count { it.hasUpdate && !it.isPendingBuild }

    val planProgressFraction: Float
        get() = if (planTotalCount > 0) planCompletedCount.toFloat() / planTotalCount.toFloat() else 0f
}

class HandsetViewModel(application: Application) : AndroidViewModel(application) {
    private val db = HandsetDatabase.get(application)
    private val dao = db.dao()
    val prefs = UserPreferences(application)
    val repo = (application as HandsetApp).repo
    val radarRepo = RadarRepository(dao)
    val downloader = (application as HandsetApp).downloader
    val sounds = HandsetSounds(application)
    val haptics = HandsetHaptics(application, sounds)

    private val navState = MutableStateFlow(NavAndModalState())
    private var undoTimerJob: Job? = null
    private var executePlanJob: Job? = null
    private var updateAllJob: Job? = null
    @Volatile
    private var lastLatestVersions: Map<String, String> = emptyMap()

    private data class NavAndModalState(
        val activeTab: MainTab = MainTab.HOME,
        val storesSection: StoresSection = StoresSection.MORPHE,
        val upgradeSection: UpgradeSection = UpgradeSection.RECEIPT,
        val showUpdates: Boolean = false,
        val updatesTab: Int = 0,
        val selectedCategory: StoreCategory = StoreCategory.UTILITY,
        val detailApp: HandsetAppItem? = null,
        val detailOrigin: String? = null,
        val detailRemote: AppTierDetail? = null,
        val vtApp: HandsetAppItem? = null,
        val inspectApp: HandsetAppItem? = null,
        val showSettings: Boolean = false,
        val isRefreshingRadar: Boolean = false,
        val isSyncingMorphe: Boolean = false,
        val morpheSyncStatus: String = "",
        val morpheLiveAssets: List<CatalogRepository.MorpheRepoAsset> = emptyList(),
        val showScanSheet: Boolean = false,
        val activeScanSweep: DeviceScanReport? = null,
        val draftScanConfig: ReceiptResult? = null,
        val activeReceipt: ReceiptResult? = null,
        val commitReceiptOnClose: Boolean = false,
        val animateReceipt: Boolean = false,
        val recentlyRemovedPlan: Pair<PlanItemEntity, String>? = null,
        val lastQuiz: QuizInput = QuizInput(),
        val pendingUnofficialApp: HandsetAppItem? = null,
        val pendingApkCleanup: ApkCleanupPrompt? = null,
        val installIssuePrompt: InstallIssuePrompt? = null,
        val pendingAbiPick: AbiPickPrompt? = null,
        val sharedPlanPreview: List<HandsetAppItem>? = null,
        val selfUpdatePrompt: SelfUpdatePrompt? = null,
        val feedbackPrompt: FeedbackPromptState? = null,
    val remotePrompt: Prompt? = null,
        val announcements: List<Prompt> = emptyList(),
        val freshAnnouncements: Set<String> = emptySet(),
        val votedPolls: Set<String> = emptySet(),
        val unreadAnnouncements: Int = 0,
        val showAnnouncements: Boolean = false,
    val pendingCardId: String = "",
    val pendingPostId: Long = 0,
    /** A source a link asked to add, waiting for a yes. */
    val pendingSource: String? = null,
        val showOnboardingScanPrompt: Boolean = false,
        val showBeginnerTutorial: Boolean = false,
        val isUpdatingAll: Boolean = false,
        val isSyncing: Boolean = false,
        val syncStatusText: String = "Offline seed ready",
        val installedMatches: List<InstalledAppMatch> = emptyList(),
        val installedPackageNames: Set<String> = emptySet(),
        val installedVersionsByPackage: Map<String, String> = emptyMap(),
        val toastMessage: String? = null,
    )

    private data class PrefSnapshot(
        val currency: String = "INR",
        val languageTag: String = "",
        val onboardedSetup: Boolean = true,
        val includeUnofficial: Boolean = true,
        val unofficialAck: Boolean = false,
        val reducedMotion: Boolean = false,
        val soundEffects: Boolean = true,
        val soundVolume: Float = 1f,
        val soundRespectSilent: Boolean = true,
        val soundScrollTicks: Boolean = true,
        val soundStyle: SoundStyle = SoundStyle.BUBBLE,
        val appearance: AppAppearance = AppAppearance.DARK,
        val useShizuku: Boolean = false,
        val vtApiKey: String = "",
        val morpheRepoSlug: String = CatalogRepository.DEFAULT_MORPHE_BUILDS_REPO,
        val themeStyle: AppThemeStyle = AppThemeStyle.LIQUID_GLASS,
        val abiPreference: AbiChoice = AbiChoice.AUTO,
    )

    /** Emits each time the user changes the theme, not for the value already saved. */
    val themeChanges = combine(prefs.themeStyleFlow, prefs.appearanceFlow) { style, appearance ->
        AppThemeStyle.fromId(style) to AppAppearance.fromId(appearance)
    }.distinctUntilChanged().drop(1)

    private val prefFlow = combine<Any?, PrefSnapshot>(
        prefs.currencyFlow,
        prefs.languageFlow,
        prefs.onboardedSetupFlow,
        prefs.includeUnofficialFlow,
        prefs.unofficialAckFlow,
        prefs.reducedMotionFlow,
        prefs.soundEffectsFlow,
        prefs.soundVolumeFlow,
        prefs.soundRespectSilentFlow,
        prefs.soundScrollTicksFlow,
        prefs.useShizukuFlow,
        prefs.virusTotalApiKeyFlow,
        prefs.morpheRepoSlugFlow,
        prefs.themeStyleFlow,
        prefs.abiPreferenceFlow,
        prefs.soundStyleFlow,
        prefs.appearanceFlow,
    ) { arr ->
        PrefSnapshot(
            currency = arr[0] as String,
            languageTag = arr[1] as String,
            onboardedSetup = arr[2] as Boolean,
            includeUnofficial = arr[3] as Boolean,
            unofficialAck = arr[4] as Boolean,
            reducedMotion = arr[5] as Boolean,
            soundEffects = arr[6] as Boolean,
            soundVolume = arr[7] as Float,
            soundRespectSilent = arr[8] as Boolean,
            soundScrollTicks = arr[9] as Boolean,
            useShizuku = arr[10] as Boolean,
            vtApiKey = arr[11] as String,
            morpheRepoSlug = arr[12] as String,
            themeStyle = AppThemeStyle.fromId(arr[13] as String),
            abiPreference = AbiChoice.fromId(arr[14] as String),
            soundStyle = SoundStyle.fromId(arr[15] as String),
            appearance = AppAppearance.fromId(arr[16] as String),
        )
    }

    private val repoFlow = combine(
        repo.observeAllApps(),
        radarRepo.observeRadarEntries(),
        dao.observePlan(),
        dao.observeBookmarks(),
        dao.observeCartridges(),
    ) { apps, radar, plan, bms, cartridges ->
        Triple(apps to radar, plan to bms, cartridges)
    }

    private var appListKey: Array<Any?> = emptyArray()
    private var appListCache: List<HandsetAppItem> = emptyList()

    /**
     * The catalog with live Morphe builds and Radar entries. Rebuilt only when one of the inputs is replaced:
     * doing this on every tab tap or download tick made the screen change late.
     */
    private fun appList(
        catalogApps: List<HandsetAppItem>,
        radarEntries: List<RadarRepoEntity>,
        liveAssets: List<CatalogRepository.MorpheRepoAsset>,
        slug: String,
    ): List<HandsetAppItem> {
        val key = arrayOf<Any?>(catalogApps, radarEntries, liveAssets, slug)
        if (key.size == appListKey.size && key.indices.all { key[it] === appListKey[it] }) return appListCache
        val matchedAssetNames = HashSet<String>()
        // The default source is already pinned in the catalog; live releases only apply to a custom one.
        val isCustomRepo = !slug.equals(CatalogRepository.DEFAULT_MORPHE_BUILDS_REPO, true)
        val enrichedCatalog = if (!isCustomRepo || liveAssets.isEmpty()) {
            catalogApps
        } else {
            catalogApps.map { item ->
                val isMorpheRepoItem = item.repoSlug.equals(CatalogRepository.DEFAULT_MORPHE_BUILDS_REPO, true) ||
                    item.repoSlug.equals(slug, true)
                if (!isMorpheRepoItem) {
                    item
                } else {
                    val normKw = normalizeMorpheToken(item.releaseKeyword)
                    val normId = normalizeMorpheToken(item.id)
                    val matched = if (normKw.isNotBlank() || normId.isNotBlank()) {
                        liveAssets.firstOrNull { asset ->
                            val normAsset = normalizeMorpheToken(asset.assetName)
                            (normKw.isNotBlank() && normAsset.contains(normKw)) ||
                                (normId.isNotBlank() && normAsset.contains(normId)) ||
                                ((item.id == "youtube-revanced" || item.id == "youtube-morphe") && normAsset.startsWith("youtube") && !normAsset.startsWith("youtubemusic")) ||
                                ((item.id == "yt-music-revanced" || item.id == "music-morphe") && (normAsset.startsWith("youtubemusic") || normAsset.startsWith("musicmorphe") || normAsset.startsWith("musicexperimental"))) ||
                                (item.id == "twitter-revanced" && (normAsset.startsWith("xnew") || normAsset.startsWith("twitter") || normAsset.startsWith("xpiko")))
                        }
                    } else null
                    if (matched != null) {
                        matchedAssetNames.add(matched.assetName)
                        item.copy(
                            repoSlug = matched.repoSlug.ifBlank { slug },
                            version = matched.tag,
                            sizeLabel = matched.sizeLabel,
                            downloadUrl = matched.downloadUrl,
                        )
                    } else {
                        item
                    }
                }
            }
        }
        val matchedNormBases = matchedAssetNames
            .map { normalizeMorpheAssetBase(it) }
            .filter { it.isNotBlank() }
            .toSet()
        val extraMorpheApps = if (isCustomRepo) {
            liveAssets
                .filter { asset ->
                    val normAsset = normalizeMorpheToken(asset.assetName)
                    val normBase = normalizeMorpheAssetBase(asset.assetName)
                    asset.assetName !in matchedAssetNames &&
                        !normAsset.contains("disney") &&
                        !normAsset.contains("x86") &&
                        normBase.isNotBlank() &&
                        normBase !in matchedNormBases
                }
                .distinctBy { normalizeMorpheAssetBase(it.assetName) }
                .map { asset -> assetToMorpheAppItem(asset, slug) }
        } else {
            emptyList()
        }

        val radarMapped = radarEntries.map { radarRepo.toAppItem(it) }
        appListCache = enrichedCatalog + extraMorpheApps + radarMapped
        appListKey = key
        return appListCache
    }

    val uiState: StateFlow<HandsetUiState> = combine(
        navState,
        repoFlow,
        prefFlow,
        downloader.states,
        downloader.leftoverApkCount,
    ) { nav, repoTuple, pref, dlStates, leftoverApks ->
        val (catalogApps, radarEntries) = repoTuple.first
        val (plan, bms) = repoTuple.second
        val cartridges = repoTuple.third

        sounds.enabled = pref.soundEffects
        sounds.volume = pref.soundVolume
        sounds.respectSilent = pref.soundRespectSilent
        sounds.scrollTicksEnabled = pref.soundScrollTicks
        sounds.style = pref.soundStyle
        downloader.useShizuku = pref.useShizuku
        repo.morpheRepoSlug = pref.morpheRepoSlug
        repo.abiPreference = pref.abiPreference

        val combinedApps = appList(catalogApps, radarEntries, nav.morpheLiveAssets, pref.morpheRepoSlug)

        HandsetUiState(
            activeTab = nav.activeTab,
            storesSection = nav.storesSection,
            upgradeSection = nav.upgradeSection,
            showUpdates = nav.showUpdates,
            updatesTab = nav.updatesTab,
            selectedCategory = nav.selectedCategory,
            detailApp = nav.detailApp,
            detailOrigin = nav.detailOrigin,
            detailRemote = nav.detailRemote,
            allApps = combinedApps,
            radarEntries = radarEntries,
            planItems = plan,
            bookmarks = bms.map { it.appId }.toSet(),
            cartridges = cartridges,
            installedMatches = nav.installedMatches,
            installedPackageNames = nav.installedPackageNames,
            installedVersionsByPackage = nav.installedVersionsByPackage,
            downloadStates = dlStates,
            currency = pref.currency,
            languageTag = pref.languageTag,
            showOnboardingSetup = !pref.onboardedSetup,
            includeUnofficialInTotal = pref.includeUnofficial,
            unofficialAck = pref.unofficialAck,
            reducedMotion = pref.reducedMotion,
            soundEffects = pref.soundEffects,
            soundVolume = pref.soundVolume,
            soundRespectSilent = pref.soundRespectSilent,
            soundScrollTicks = pref.soundScrollTicks,
            soundStyle = pref.soundStyle,
            appearance = pref.appearance,
            useShizuku = pref.useShizuku,
            themeStyle = pref.themeStyle,
            abiPreference = pref.abiPreference,
            virusTotalApiKey = pref.vtApiKey,
            vtApp = nav.vtApp,
            inspectApp = nav.inspectApp,
            showSettings = nav.showSettings,
            isRefreshingRadar = nav.isRefreshingRadar,
            morpheRepoSlug = pref.morpheRepoSlug,
            isSyncingMorphe = nav.isSyncingMorphe,
            morpheSyncStatus = nav.morpheSyncStatus,
            morpheLiveAssetCount = nav.morpheLiveAssets.size,
            showScanSheet = nav.showScanSheet,
            activeScanSweep = nav.activeScanSweep,
            draftScanConfig = nav.draftScanConfig,
            activeReceipt = nav.activeReceipt,
            animateReceipt = nav.animateReceipt,
            recentlyRemovedPlan = nav.recentlyRemovedPlan,
            lastQuiz = nav.lastQuiz,
            pendingUnofficialApp = nav.pendingUnofficialApp,
            pendingApkCleanup = nav.pendingApkCleanup,
            installIssuePrompt = nav.installIssuePrompt,
            pendingAbiPick = nav.pendingAbiPick,
            leftoverApkCount = leftoverApks,
            sharedPlanPreview = nav.sharedPlanPreview,
            selfUpdatePrompt = nav.selfUpdatePrompt,
            feedbackPrompt = nav.feedbackPrompt,
            remotePrompt = nav.remotePrompt,
            announcements = nav.announcements,
            freshAnnouncements = nav.freshAnnouncements,
            votedPolls = nav.votedPolls,
            unreadAnnouncements = nav.unreadAnnouncements,
            showAnnouncements = nav.showAnnouncements,
            pendingCardId = nav.pendingCardId,
            pendingPostId = nav.pendingPostId,
            pendingSource = nav.pendingSource,
            showOnboardingScanPrompt = nav.showOnboardingScanPrompt,
            showBeginnerTutorial = nav.showBeginnerTutorial,
            isUpdatingAll = nav.isUpdatingAll,
            isSyncing = nav.isSyncing,
            syncStatusText = nav.syncStatusText,
            toastMessage = nav.toastMessage,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HandsetUiState())

    val prices: Map<String, PriceEntry> get() = repo.prices
    val collections: List<StarterCollection> get() = repo.collections

    init {
        // "Stop" in the notification ends the whole queue, not only the download in progress.
        viewModelScope.launch { DownloadServiceControlBus.stopAll.collect { cancelAllPlanDownloads() } }
        refreshLocalDeviceState()
        syncCatalog()
        checkLaunchPrompts()
        viewModelScope.launch {
            InstallEvents.events.collect { ev ->
                when (ev) {
                    is InstallEvent.Success -> {
                        sounds.play(HandsetSoundEvent.APP_INSTALL)
                        val pkg = ev.packageName
                        val evAppId = ev.appId
                        if (evAppId.startsWith("import_")) {
                            showToast("Installed ${pkg.ifBlank { "package" }}")
                        }
                        val matchingPlanIds = uiState.value.planApps
                            .filter { (app, done) ->
                                !done && (
                                    (evAppId.isNotBlank() && app.id == evAppId) ||
                                        (pkg.isNotBlank() && app.packageName == pkg)
                                    )
                            }
                            .map { it.first.id }
                        matchingPlanIds.forEach { dao.setPlanCompleted(it, true) }
                        val targetVersion = uiState.value.installedMatches
                            .firstOrNull {
                                (evAppId.isNotBlank() && it.app.id == evAppId) ||
                                    (pkg.isNotBlank() && it.app.packageName == pkg)
                            }
                            ?.latestVersion
                            ?.takeIf { !DeviceScannerEngine.isPendingBuildVersion(it) }
                            ?: uiState.value.allApps
                                .firstOrNull {
                                    (evAppId.isNotBlank() && it.id == evAppId) ||
                                        (pkg.isNotBlank() && it.packageName == pkg)
                                }
                                ?.let { lastLatestVersions[it.id] ?: it.version }
                                ?.takeIf { !DeviceScannerEngine.isPendingBuildVersion(it) }
                        if (!targetVersion.isNullOrBlank() && pkg.isNotBlank()) {
                            prefs.markUpdateSatisfied(pkg, targetVersion)
                        }
                        val completed = downloader.takeCompletedApk(pkg)
                        val cleanupItem = completed?.let { it.appId to (it.appName to it.file) }
                            ?: evAppId.takeIf { it.isNotBlank() }?.let { id ->
                                downloader.findCachedApk(id)?.let { file ->
                                    val name = uiState.value.appsById[id]?.name?.removeSuffix("*") ?: id
                                    id to (name to file)
                                }
                            }
                        if (pkg.isNotBlank()) {
                            val targetId = cleanupItem?.first ?: evAppId
                            if (targetId.isNotBlank()) {
                                radarRepo.fillPackageNameIfBlank(targetId, pkg)
                            }
                        }
                        refreshLocalDeviceState()
                    }
                    is InstallEvent.PendingUserAction -> {
                        if (ev.backgroundNotificationPosted) {
                            val blocked = !NotificationManagerCompat.from(getApplication<Application>()).areNotificationsEnabled()
                            showToast(
                                if (blocked) "Ready to install · Open the app page and tap Install"
                                else "Ready to install · Tap notification to finish",
                            )
                        }
                    }
                    is InstallEvent.Failure -> {
                        sounds.play(HandsetSoundEvent.INSTALL_BLOCKED)
                        val pkg = ev.packageName
                        val evAppId = ev.appId
                        val app = uiState.value.allApps.firstOrNull {
                            (evAppId.isNotBlank() && it.id == evAppId) ||
                                (pkg.isNotBlank() && it.packageName == pkg)
                        }
                        val cachedFile = if (app != null) {
                            downloader.findCachedApk(app.id)
                        } else if (evAppId.isNotBlank()) {
                            downloader.findCachedApk(evAppId)
                        } else {
                            null
                        }
                        val cached = cachedFile != null
                        val singleApk = cachedFile != null && SplitArchiveEngine.isSingleApkFile(cachedFile.name)
                        val message = if (cached && !singleApk && !ev.isSignatureConflict && !ev.needsUnknownSourcesPermission) {
                            "${ev.message} This app uses a split bundle (.xapk/.apkm), so enable Shizuku in Settings or allow install prompts to install it."
                        } else {
                            ev.message
                        }
                        navState.update {
                            it.copy(
                                installIssuePrompt = InstallIssuePrompt(
                                    app = app,
                                    appName = app?.name?.removeSuffix("*") ?: pkg.ifBlank { evAppId.ifBlank { "App" } },
                                    packageName = pkg.ifBlank { app?.packageName.orEmpty() },
                                    message = message,
                                    isSignatureConflict = ev.isSignatureConflict,
                                    hasCachedApk = cached,
                                    canUseSystemInstaller = singleApk,
                                    needsUnknownSources = ev.needsUnknownSourcesPermission,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun confirmDeleteDownloadedApk() {
        val prompt = navState.value.pendingApkCleanup ?: return
        navState.update { it.copy(pendingApkCleanup = null) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { java.io.File(prompt.filePath).delete() }
            downloader.refreshLeftoverApkCount()
            val mb = String.format(java.util.Locale.US, "%.1f", prompt.sizeBytes / (1024f * 1024f))
            showToast("Removed ${prompt.appName} APK ($mb MB freed)")
        }
    }

    fun cleanDownloadedApks() {
        viewModelScope.launch(Dispatchers.IO) {
            val (deleted, bytes) = downloader.deleteAllLeftoverApks()
            if (deleted > 0) {
                sounds.play(HandsetSoundEvent.APK_DELETE)
                val mb = String.format(java.util.Locale.US, "%.1f", bytes / (1024f * 1024f))
                showToast("Deleted $deleted APK${if (deleted == 1) "" else "s"} ($mb MB freed)")
            } else {
                sounds.tap()
                showToast("No downloaded APKs left")
            }
        }
    }

    fun dismissDeleteDownloadedApk() {
        navState.update { it.copy(pendingApkCleanup = null) }
    }

    fun onAppResumed() {
        downloader.checkPendingInstalls(userReturned = true)
        refreshLocalDeviceState()
    }

    fun onPackageChanged() {
        downloader.checkPendingInstalls(userReturned = false)
        refreshLocalDeviceState()
    }

    fun refreshLocalDeviceState() {
        viewModelScope.launch(Dispatchers.IO) {
            val installedMap = DeviceScannerEngine.getInstalledPackagesMap(getApplication())
            val installedKeys = installedMap.keys
            // At startup the UI state can still be empty, so wait for the catalog itself.
            val baseApps = uiState.value.allApps.ifEmpty { repo.observeAllApps().first { it.isNotEmpty() } }
            val apps = if (baseApps.any { it.packageName == CatalogRepository.HANDSET_STORE_PACKAGE }) {
                baseApps
            } else {
                baseApps + repo.selfStoreFallbackItem()
            }
            val satisfied = prefs.getSatisfiedUpdates()
            val matches = DeviceScannerEngine.matchInstalledCatalogApps(
                context = getApplication(),
                catalogApps = apps,
                latestVersions = lastLatestVersions,
                satisfiedUpdates = satisfied,
            )
            val appsById = apps.associateBy { it.id }
            dao.observePlan().first().forEach { entity ->
                val pkg = appsById[entity.appId]?.packageName
                if (!entity.completed && !pkg.isNullOrBlank() && pkg in installedKeys) {
                    dao.setPlanCompleted(entity.appId, true)
                }
            }
            navState.update {
                it.copy(
                    installedPackageNames = installedKeys,
                    installedVersionsByPackage = installedMap,
                    installedMatches = matches,
                )
            }
        }
    }

    fun syncCatalog() {
        sounds.play(HandsetSoundEvent.PULL_REFRESH)
        viewModelScope.launch {
            navState.update { it.copy(isSyncing = true, syncStatusText = "Syncing ${CatalogSource.label} catalog…") }
            val res = repo.syncCatalogData(fullCatalog = true)
            res.onSuccess { count ->
                navState.update { it.copy(isSyncing = false, syncStatusText = "$count apps synced · ${CatalogSource.label}") }
                refreshLocalDeviceState()
                checkUpdates()
            }.onFailure {
                navState.update { it.copy(isSyncing = false, syncStatusText = "Offline mode · curated catalog") }
                checkUpdates()
            }
        }
    }

    fun checkUpdates() {
        viewModelScope.launch(Dispatchers.IO) {
            val baseApps = uiState.value.allApps
            val apps = if (baseApps.any { it.packageName == CatalogRepository.HANDSET_STORE_PACKAGE }) {
                baseApps
            } else {
                baseApps + repo.selfStoreFallbackItem()
            }
            val installedMap = DeviceScannerEngine.getInstalledPackagesMap(getApplication())
            val installedAppIds = apps.filter { it.packageName in installedMap }.map { it.id }
            val versions = repo.checkLatestVersions(installedAppIds)
            if (versions.isNotEmpty()) {
                lastLatestVersions = versions
            }
            val satisfied = prefs.getSatisfiedUpdates()
            val matches = DeviceScannerEngine.matchInstalledCatalogApps(
                context = getApplication(),
                catalogApps = apps,
                latestVersions = versions.ifEmpty { lastLatestVersions },
                satisfiedUpdates = satisfied,
            )
            navState.update {
                it.copy(
                    installedMatches = matches,
                    installedPackageNames = installedMap.keys,
                    installedVersionsByPackage = installedMap,
                )
            }
        }
    }

    fun selectTab(tab: MainTab) {
        sounds.play(HandsetSoundEvent.DOCK_SWITCH)
        haptics.tick(uiState.value.reducedMotion)
        navState.update { it.copy(activeTab = tab, detailApp = null, showUpdates = false) }
        if (tab == MainTab.STORES) refreshStores(navState.value.storesSection)
    }

    fun openStores(section: StoresSection) {
        navState.update {
            it.copy(activeTab = MainTab.STORES, storesSection = section, detailApp = null, showUpdates = false)
        }
        refreshStores(section)
    }

    fun openUpgrade(section: UpgradeSection) {
        navState.update {
            it.copy(activeTab = MainTab.UPGRADE, upgradeSection = section, detailApp = null, showUpdates = false)
        }
    }

    /** [tab] 0 is the updates list, 1 is the saved apps. */
    fun openUpdates(tab: Int = 0) {
        sounds.tap()
        navState.update { it.copy(showUpdates = true, updatesTab = tab, detailApp = null) }
        checkUpdates()
    }

    fun closeUpdates() {
        navState.update { it.copy(showUpdates = false) }
    }

    private fun refreshStores(section: StoresSection) {
        if (section == StoresSection.RADAR && uiState.value.radarEntries.isNotEmpty()) {
            refreshRadar()
        } else if (section == StoresSection.MORPHE && navState.value.morpheLiveAssets.isEmpty() &&
            !navState.value.isSyncingMorphe
        ) {
            syncMorpheRepo(silent = true)
        }
    }

    fun openDetail(app: HandsetAppItem, origin: String = "dir") {
        sounds.tap()
        navState.update { it.copy(detailApp = app, detailOrigin = origin, detailRemote = null) }
        viewModelScope.launch {
            var detail = repo.fetchAppDetail(app.id)
            // Apps listed without pictures are asked for them from their own repository.
            if (detail?.screenshots.isNullOrEmpty() && app.screenshots.isEmpty()) {
                val shots = repo.projectShots(app)
                if (shots.isNotEmpty()) {
                    detail = detail?.copy(screenshots = shots) ?: AppTierDetail(description = "", screenshots = shots)
                }
            }
            if (detail != null) {
                navState.update {
                    if (it.detailApp?.id == app.id) it.copy(detailRemote = detail) else it
                }
            }
        }
    }

    fun closeDetail() {
        sounds.tap()
        navState.update { it.copy(detailApp = null, detailOrigin = null, detailRemote = null) }
    }

    fun toggleSoundEffects() {
        val next = !uiState.value.soundEffects
        sounds.enabled = next
        if (next) sounds.toggle()
        viewModelScope.launch {
            prefs.setSoundEffects(next)
        }
    }

    fun toggleDraftPreviewCurrency() {
        val draft = navState.value.draftScanConfig ?: return
        haptics.tick(uiState.value.reducedMotion)
        val userCurrency = uiState.value.currency
        val target = if (draft.currency == userCurrency && userCurrency != "USD") "USD" else userCurrency
        if (target == draft.currency) return
        val updatedDraft = ReceiptEngine.updateReceiptSettings(
            draft,
            repo.prices,
            target,
            uiState.value.includeUnofficialInTotal,
        )
        navState.update { st -> st.copy(draftScanConfig = updatedDraft) }
    }

    fun setCurrency(code: String) {
        haptics.tick(uiState.value.reducedMotion)
        viewModelScope.launch {
            val normalized = app.handset.store.data.model.CurrencyCatalog.find(code).code
            prefs.setCurrency(normalized)
            navState.value.draftScanConfig?.let { draft ->
                val updatedDraft = ReceiptEngine.updateReceiptSettings(
                    draft,
                    repo.prices,
                    normalized,
                    uiState.value.includeUnofficialInTotal,
                )
                navState.update { st -> st.copy(draftScanConfig = updatedDraft) }
            }
            navState.value.activeReceipt?.let { current ->
                val updated = ReceiptEngine.updateReceiptSettings(
                    current,
                    repo.prices,
                    normalized,
                    uiState.value.includeUnofficialInTotal,
                )
                navState.update { st -> st.copy(activeReceipt = updated, animateReceipt = false) }
            }
        }
    }

    fun setLanguage(tag: String) {
        sounds.tap()
        viewModelScope.launch {
            prefs.setLanguage(tag)
        }
    }

    fun completeOnboardingSetup(
        languageTag: String,
        currencyCode: String,
        themeStyle: AppThemeStyle = uiState.value.themeStyle,
    ) {
        sounds.tap()
        val wasFirstOnboarding = uiState.value.showOnboardingSetup
        val normalizedCurrency = app.handset.store.data.model.CurrencyCatalog.find(currencyCode).code
        viewModelScope.launch {
            prefs.setLanguageAndCurrencyOnboarded(languageTag, normalizedCurrency, themeStyle.id)
            navState.value.draftScanConfig?.let { draft ->
                val updatedDraft = ReceiptEngine.updateReceiptSettings(
                    draft,
                    repo.prices,
                    normalizedCurrency,
                    uiState.value.includeUnofficialInTotal,
                )
                navState.update { st -> st.copy(draftScanConfig = updatedDraft) }
            }
            navState.value.activeReceipt?.let { current ->
                val updated = ReceiptEngine.updateReceiptSettings(
                    current,
                    repo.prices,
                    normalizedCurrency,
                    uiState.value.includeUnofficialInTotal,
                )
                navState.update { st -> st.copy(activeReceipt = updated, animateReceipt = false) }
            }
            if (wasFirstOnboarding) {
                navState.update { st -> st.copy(showBeginnerTutorial = true) }
            }
        }
    }

    fun openBeginnerTutorial() {
        sounds.tap()
        navState.update { it.copy(activeTab = MainTab.HOME, detailApp = null, showUpdates = false, showBeginnerTutorial = true) }
    }

    fun dismissBeginnerTutorial() {
        sounds.tap()
        val promptScan = uiState.value.planItems.isEmpty() && !uiState.value.showOnboardingSetup && !tutorialAlreadyPromptedScan
        tutorialAlreadyPromptedScan = true
        navState.update { st ->
            st.copy(
                activeTab = MainTab.HOME,
                showBeginnerTutorial = false,
                showOnboardingScanPrompt = st.showOnboardingScanPrompt || promptScan,
            )
        }
        viewModelScope.launch { prefs.markTutorialSeen() }
    }

    private var tutorialAlreadyPromptedScan = false

    fun dismissOnboardingScanPrompt() {
        sounds.tap()
        navState.update { it.copy(showOnboardingScanPrompt = false) }
    }

    fun acceptOnboardingScanPrompt() {
        sounds.tap()
        navState.update { it.copy(showOnboardingScanPrompt = false, activeTab = MainTab.UPGRADE) }
        startTotalAutoScan()
    }

    fun toggleIncludeUnofficial() {
        viewModelScope.launch {
            val next = !uiState.value.includeUnofficialInTotal
            prefs.setIncludeUnofficial(next)
            navState.value.activeReceipt?.let { current ->
                val updated = ReceiptEngine.updateReceiptSettings(
                    current,
                    repo.prices,
                    uiState.value.currency,
                    next,
                )
                navState.update { st -> st.copy(activeReceipt = updated, animateReceipt = false) }
            }
        }
    }

    fun openManualQuiz() {
        navState.update { it.copy(showScanSheet = true) }
    }

    fun closeScanSheet() {
        navState.update { it.copy(showScanSheet = false) }
    }

    fun cancelScanSweep() {
        navState.update { it.copy(activeScanSweep = null) }
    }

    fun startTotalAutoScan() {
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) {
                DeviceScannerEngine.scanDevice(getApplication())
            }
            navState.update {
                it.copy(
                    showScanSheet = false,
                    activeScanSweep = report,
                    lastQuiz = DeviceScannerEngine.reportToQuizInput(report),
                )
            }
        }
    }

    fun onDiagnosticSweepComplete() {
        val report = navState.value.activeScanSweep ?: return
        val state = uiState.value
        val draft = ReceiptEngine.buildFromScanReport(
            report = report,
            appsById = state.appsById,
            prices = repo.prices,
            diagnoses = repo.diagnoses,
            currency = state.currency,
            includeUnofficial = state.includeUnofficialInTotal,
        )
        navState.update {
            it.copy(
                activeScanSweep = null,
                draftScanConfig = draft,
            )
        }
        countTrackers()
    }

    fun toggleDraftKeep(triggerKey: String) {
        val draft = navState.value.draftScanConfig ?: return
        navState.update { it.copy(draftScanConfig = ReceiptEngine.toggleLineExclusion(draft, triggerKey)) }
    }

    fun selectDraftOption(triggerKey: String, chosenAppId: String) {
        val draft = navState.value.draftScanConfig ?: return
        navState.update {
            it.copy(
                draftScanConfig = ReceiptEngine.selectLineAlternative(draft, triggerKey, chosenAppId, repo.prices, unexclude = true),
            )
        }
    }

    fun finalizeDraftReceipt() {
        val draft = navState.value.draftScanConfig ?: return
        val normalized = ReceiptEngine.updateReceiptSettings(
            ReceiptEngine.finalizeReceipt(draft),
            repo.prices,
            uiState.value.currency,
            uiState.value.includeUnofficialInTotal,
        )
        navState.update {
            it.copy(
                draftScanConfig = null,
                activeReceipt = normalized,
                commitReceiptOnClose = true,
                animateReceipt = true,
            )
        }
    }

    fun dismissDraftConfig() {
        navState.update { it.copy(draftScanConfig = null) }
    }

    fun submitQuiz(quiz: QuizInput) {
        val state = uiState.value
        val draft = ReceiptEngine.buildFromQuiz(
            quiz = quiz,
            appsById = state.appsById,
            prices = repo.prices,
            diagnoses = repo.diagnoses,
            currency = state.currency,
            includeUnofficial = state.includeUnofficialInTotal,
        )
        navState.update {
            it.copy(
                showScanSheet = false,
                lastQuiz = quiz,
                draftScanConfig = draft,
            )
        }
        countTrackers()
    }

    fun toggleReceiptLine(triggerKey: String) {
        val current = navState.value.activeReceipt ?: return
        navState.update { it.copy(activeReceipt = ReceiptEngine.toggleLineExclusion(current, triggerKey), animateReceipt = false) }
    }

    fun selectReceiptAlternative(triggerKey: String, chosenAppId: String) {
        val current = navState.value.activeReceipt ?: return
        navState.update {
            it.copy(
                activeReceipt = ReceiptEngine.selectLineAlternative(current, triggerKey, chosenAppId, repo.prices),
                animateReceipt = false,
            )
        }
    }

    fun reopenLastReceipt() {
        val st = uiState.value
        val planOnlyApps = st.planApps.map { it.first }
        val r = when {
            planOnlyApps.isNotEmpty() -> ReceiptEngine.buildFromPlanApps(
                planApps = planOnlyApps,
                prices = repo.prices,
                diagnoses = repo.diagnoses,
                currency = st.currency,
                includeUnofficial = st.includeUnofficialInTotal,
            )
            st.activeReceipt != null -> st.activeReceipt
            st.lastQuiz.selectedApps.isNotEmpty() || st.lastQuiz.browser != null -> ReceiptEngine.buildFromQuiz(
                st.lastQuiz,
                st.appsById,
                repo.prices,
                repo.diagnoses,
                st.currency,
                st.includeUnofficialInTotal,
            )
            else -> {
                showToast("Add apps or scan your device first")
                return
            }
        }
        navState.update {
            it.copy(
                activeReceipt = r,
                commitReceiptOnClose = false,
                animateReceipt = false,
            )
        }
        countTrackers()
    }

    /** Puts the published tracker counts on whatever receipt is showing. */
    private fun countTrackers() {
        val counts = repo.trackers.mapValues { it.value.count }
        navState.update { state ->
            state.copy(
                draftScanConfig = state.draftScanConfig?.let { ReceiptEngine.withTrackerCounts(it, counts) },
                activeReceipt = state.activeReceipt?.let { ReceiptEngine.withTrackerCounts(it, counts) },
            )
        }
    }

    fun closeReceiptAndCommitPlan() {
        val shouldCommit = navState.value.commitReceiptOnClose
        val receipt = navState.value.activeReceipt
        viewModelScope.launch {
            if (shouldCommit && receipt != null) {
                dao.clearPlan()
                val activeIds = receipt.activeLines.map { it.appId }
                if (activeIds.isNotEmpty()) {
                    val base = System.currentTimeMillis()
                    val st = uiState.value
                    dao.insertPlanItems(
                        activeIds.mapIndexed { idx, id ->
                            val pkg = st.appsById[id]?.packageName
                            val alreadyInstalled = !pkg.isNullOrBlank() && pkg in st.installedPackageNames
                            PlanItemEntity(appId = id, completed = alreadyInstalled, addedAt = base + idx)
                        },
                    )
                }
            }
            navState.update {
                it.copy(
                    activeReceipt = null,
                    commitReceiptOnClose = false,
                    animateReceipt = false,
                )
            }
        }
    }

    fun togglePlan(appId: String) {
        haptics.tick(uiState.value.reducedMotion)
        viewModelScope.launch {
            val existing = uiState.value.planItems.firstOrNull { it.appId == appId }
            if (existing != null) removeFromPlanWithUndo(appId)
            else dao.upsertPlanItem(PlanItemEntity(appId = appId))
        }
    }

    fun removeFromPlanWithUndo(appId: String) {
        haptics.tick(uiState.value.reducedMotion)
        val existing = uiState.value.planItems.firstOrNull { it.appId == appId } ?: return
        val name = uiState.value.appsById[appId]?.name?.removeSuffix("*") ?: "App"
        undoTimerJob?.cancel()
        viewModelScope.launch {
            dao.removePlanItem(appId)
            navState.update { it.copy(recentlyRemovedPlan = existing to name) }
        }
        undoTimerJob = viewModelScope.launch {
            delay(3000L)
            navState.update { st ->
                if (st.recentlyRemovedPlan?.first?.appId == appId) st.copy(recentlyRemovedPlan = null) else st
            }
        }
    }

    fun undoRemoveFromPlan() {
        val removed = navState.value.recentlyRemovedPlan ?: return
        undoTimerJob?.cancel()
        haptics.tick(uiState.value.reducedMotion)
        viewModelScope.launch {
            dao.upsertPlanItem(removed.first)
            navState.update { it.copy(recentlyRemovedPlan = null) }
        }
    }

    fun togglePlanCompleted(appId: String) {
        viewModelScope.launch {
            val st = uiState.value
            val current = st.planItems.firstOrNull { it.appId == appId } ?: return@launch
            val pkg = st.appsById[appId]?.packageName
            if (!pkg.isNullOrBlank() && pkg in st.installedPackageNames) {
                if (!current.completed) dao.setPlanCompleted(appId, true)
                showToast("Installed on device")
                return@launch
            }
            val next = !current.completed
            dao.setPlanCompleted(appId, next)
            val total = st.planTotalCount
            val done = st.planApps.count { (a, d) -> if (a.id == appId) next else d }
            if (total > 0 && done == total) {
                haptics.celebrate(st.reducedMotion)
            } else {
                haptics.tick(st.reducedMotion)
            }
        }
    }

    fun loadStarterCollection(col: StarterCollection) {
        haptics.heavyClick(uiState.value.reducedMotion)
        viewModelScope.launch {
            val base = System.currentTimeMillis()
            dao.insertPlanItems(
                col.appIds.mapIndexed { idx, id ->
                    PlanItemEntity(appId = id, addedAt = base + idx)
                },
            )
            showToast("Loaded \"${col.title}\" into Upgrade Plan")
        }
    }

    fun toggleBookmark(appId: String) {
        haptics.tick(uiState.value.reducedMotion)
        viewModelScope.launch {
            if (appId in uiState.value.bookmarks) dao.removeBookmark(appId)
            else dao.addBookmark(BookmarkEntity(appId = appId))
        }
    }

    fun setThemeStyle(style: AppThemeStyle) {
        sounds.tap()
        viewModelScope.launch {
            prefs.setThemeStyle(style.id)
        }
    }

    fun setAbiPreference(abi: AbiChoice) {
        sounds.tap()
        repo.abiPreference = abi
        viewModelScope.launch {
            prefs.setAbiPreference(abi.id)
            showToast("Installer ABI: ${abi.label}")
        }
    }

    fun dismissInstallIssue() {
        sounds.tap()
        navState.update { it.copy(installIssuePrompt = null) }
    }

    fun openUnknownSourcesSettings() {
        navState.update { it.copy(installIssuePrompt = null) }
        AppInstallManager.openUnknownSourcesSettings(getApplication())
    }

    fun retryIssueWithSystemInstaller() {
        val issue = navState.value.installIssuePrompt ?: return
        val app = issue.app
        navState.update { it.copy(installIssuePrompt = null) }
        if (app != null) {
            if (!downloader.openCachedApkWithSystemInstaller(app)) {
                requestInstall(app, preferSystemUi = true)
            }
        }
    }

    fun uninstallAndPrepareReinstall() {
        val issue = navState.value.installIssuePrompt ?: return
        navState.update { it.copy(installIssuePrompt = null) }
        if (issue.packageName.isNotBlank()) {
            uninstallApp(issue.packageName)
            showToast("After uninstalling, tap Install to install the cached APK")
        }
    }

    fun confirmAbiPick(variant: ResolvedReleaseAsset) {
        val prompt = navState.value.pendingAbiPick ?: return
        navState.update { it.copy(pendingAbiPick = null) }
        sounds.play(HandsetSoundEvent.DOWNLOAD_START)
        downloader.startDownloadAndInstall(
            app = prompt.app,
            preResolved = variant,
        )
    }

    fun installOlder(app: HandsetAppItem, release: ResolvedReleaseAsset) {
        sounds.play(HandsetSoundEvent.DOWNLOAD_START)
        downloader.startDownloadAndInstall(app = app, forceRedownload = true, preResolved = release)
    }

    fun dismissAbiPick() {
        sounds.tap()
        navState.update { it.copy(pendingAbiPick = null) }
    }

    fun requestInstall(app: HandsetAppItem, preferSystemUi: Boolean = false) {
        if (app.trustTier == TrustTier.UNOFFICIAL && !uiState.value.unofficialAck) {
            navState.update { it.copy(pendingUnofficialApp = app) }
            return
        }
        val matchedUpdate = uiState.value.installedMatches.firstOrNull {
            it.app.id == app.id && it.hasUpdate && !it.isPendingBuild
        }
        val targetVersion = matchedUpdate?.latestVersion.orEmpty()
        val isAlreadyInstalled = (app.packageName.isNotBlank() && app.packageName in uiState.value.installedPackageNames) ||
            matchedUpdate != null
        val isSelfStore = app.id == CatalogRepository.HANDSET_STORE_APP_ID ||
            app.packageName == CatalogRepository.HANDSET_STORE_PACKAGE

        val useSystemUi = preferSystemUi ||
            uiState.value.downloadStates[app.id] is AppInstallProgress.ReadyToInstall

        // Updates, reinstalls, cached APKs, or direct-URL apps don't need the architecture picker.
        if (isAlreadyInstalled || isSelfStore || useSystemUi ||
            app.repoSlug.isBlank() || downloader.findCachedApk(app.id) != null
        ) {
            sounds.play(HandsetSoundEvent.DOWNLOAD_START)
            downloader.startDownloadAndInstall(
                app = app,
                preferFreshRelease = targetVersion.isNotBlank(),
                expectedVersion = targetVersion,
                preferSystemUi = useSystemUi,
            )
            return
        }

        // Fresh install from a multi-ABI repo: check if multiple architectures exist and show a picker.
        downloader.setResolving(app.id)
        viewModelScope.launch {
            val variants = runCatching { repo.resolveAvailableApkVariants(app) }.getOrDefault(emptyList())
            val uniqueArchs = variants.distinctBy { it.abiMatch }
            if (uniqueArchs.size > 1) {
                downloader.clearResolving(app.id)
                navState.update { it.copy(pendingAbiPick = AbiPickPrompt(app = app, variants = uniqueArchs)) }
            } else {
                sounds.play(HandsetSoundEvent.DOWNLOAD_START)
                downloader.startDownloadAndInstall(
                    app = app,
                    preResolved = variants.firstOrNull(),
                )
            }
        }
    }

    fun launchApp(packageName: String) {
        sounds.tap()
        if (!AppInstallManager.openApp(getApplication(), packageName)) {
            showToast("No launcher activity available for this package")
        }
    }

    fun uninstallApp(packageName: String) {
        sounds.tap()
        if (!AppInstallManager.uninstallApp(getApplication(), packageName)) {
            showToast("Could not open system uninstaller")
        }
    }

    fun openAppSettings(packageName: String) {
        sounds.tap()
        if (!AppInstallManager.openAppSettings(getApplication(), packageName)) {
            showToast("Could not open system app info")
        }
    }

    private fun stopQueues() {
        executePlanJob?.cancel()
        executePlanJob = null
        updateAllJob?.cancel()
        updateAllJob = null
        installAllJob?.cancel()
        installAllJob = null
        navState.update { it.copy(isUpdatingAll = false) }
    }

    fun cancelDownload(appId: String) {
        stopQueues()
        downloader.cancelDownload(appId)
        showToast("Download cancelled")
    }

    fun cancelAllPlanDownloads() {
        stopQueues()
        downloader.cancelAllDownloads()
        showToast("Downloads stopped")
    }

    /**
     * Installs [apps] one at a time. The next one starts only after Android reports an
     * outcome for the current one; Stop cancels the whole queue.
     */
    private suspend fun installSequentially(
        apps: List<HandsetAppItem>,
        preferFreshRelease: Boolean = false,
        expectedVersions: Map<String, String> = emptyMap(),
        onSettled: (suspend (HandsetAppItem, AppInstallProgress?) -> Unit)? = null,
    ): Int {
        var readyWaiting = 0
        for (app in apps) {
            sounds.play(HandsetSoundEvent.DOWNLOAD_START)
            // Also replaces a finished state left over from an earlier run.
            downloader.setResolving(app.id)
            downloader.startDownloadAndInstall(
                app = app,
                preferFreshRelease = preferFreshRelease,
                expectedVersion = expectedVersions[app.id].orEmpty(),
            )
            val settled = downloader.states.first { states ->
                val state = states[app.id]
                state != null && !state.isActiveDownload && state !is AppInstallProgress.Installing
            }
            val finalState = settled[app.id]
            if (finalState is AppInstallProgress.ReadyToInstall) {
                readyWaiting++
            }
            onSettled?.invoke(app, finalState)
            refreshLocalDeviceState()
        }
        return readyWaiting
    }

    fun updateAllBatch(matches: List<InstalledAppMatch>) {
        if (updateAllJob?.isActive == true) {
            cancelAllPlanDownloads()
            return
        }
        if (matches.isEmpty()) return
        val nonSelf = matches.filter { it.app.packageName != CatalogRepository.HANDSET_STORE_PACKAGE }
        val self = matches.filter { it.app.packageName == CatalogRepository.HANDSET_STORE_PACKAGE }
        val ordered = nonSelf + self

        if (!uiState.value.unofficialAck) {
            val firstUnofficial = ordered.firstOrNull { it.app.trustTier == TrustTier.UNOFFICIAL }
            if (firstUnofficial != null) {
                navState.update { it.copy(pendingUnofficialApp = firstUnofficial.app) }
                return
            }
        }

        val latestByAppId = ordered.associate { it.app.id to it.latestVersion }
        updateAllJob = viewModelScope.launch {
            navState.update { it.copy(isUpdatingAll = true) }
            showToast("Updating ${ordered.size} app${if (ordered.size == 1) "" else "s"} in queue…")
            try {
                val waiting = installSequentially(
                    apps = ordered.map { it.app },
                    preferFreshRelease = true,
                    expectedVersions = latestByAppId,
                ) { app, result ->
                    if (result is AppInstallProgress.Installed) {
                        prefs.markUpdateSatisfied(app.packageName, latestByAppId[app.id].orEmpty())
                    }
                }
                if (waiting > 0) {
                    showToast("$waiting update${if (waiting == 1) "" else "s"} ready. Tap Install to finish.")
                }
                checkUpdates()
            } finally {
                navState.update { it.copy(isUpdatingAll = false) }
                updateAllJob = null
            }
        }
    }

    private var installAllJob: Job? = null

    /** Installs the apps from a share card one after another. */
    fun installAll(apps: List<HandsetAppItem>) {
        if (apps.isEmpty() || installAllJob?.isActive == true) return
        if (!uiState.value.unofficialAck) {
            val unofficial = apps.firstOrNull { it.trustTier == TrustTier.UNOFFICIAL }
            if (unofficial != null) {
                navState.update { it.copy(pendingUnofficialApp = unofficial) }
                return
            }
        }
        installAllJob = viewModelScope.launch {
            showToast("Installing ${apps.size} app${if (apps.size == 1) "" else "s"} in queue…")
            installSequentially(apps)
        }
    }

    fun confirmUnofficialInstall() {
        val app = navState.value.pendingUnofficialApp ?: return
        viewModelScope.launch {
            prefs.ackUnofficial()
            navState.update { it.copy(pendingUnofficialApp = null) }
            requestInstall(app)
        }
    }

    fun dismissUnofficialInstall() {
        navState.update { it.copy(pendingUnofficialApp = null) }
    }

    fun executePlanBatch() {
        if (executePlanJob?.isActive == true) {
            cancelAllPlanDownloads()
            return
        }
        val installed = uiState.value.installedPackageNames
        val pendingUnchecked = uiState.value.planApps.filter { !it.second }.map { it.first }
        if (pendingUnchecked.isEmpty()) {
            showToast("All plan apps already checked off.")
            return
        }
        val alreadyOnDevice = pendingUnchecked.filter { it.packageName in installed }
        val toInstall = pendingUnchecked.filter { it.packageName !in installed }
        if (alreadyOnDevice.isNotEmpty()) {
            viewModelScope.launch {
                alreadyOnDevice.forEach { dao.setPlanCompleted(it.id, true) }
            }
        }
        if (toInstall.isEmpty()) {
            showToast("Checked off ${alreadyOnDevice.size} already-installed apps.")
            return
        }
        if (!uiState.value.unofficialAck) {
            val firstUnofficial = toInstall.firstOrNull { it.trustTier == TrustTier.UNOFFICIAL }
            if (firstUnofficial != null) {
                navState.update { it.copy(pendingUnofficialApp = firstUnofficial) }
                return
            }
        }
        executePlanJob = viewModelScope.launch {
            showToast("Installing ${toInstall.size} app${if (toInstall.size == 1) "" else "s"} in queue…")
            try {
                val waiting = installSequentially(toInstall) { app, result ->
                    if (result is AppInstallProgress.Installed) {
                        dao.setPlanCompleted(app.id, true)
                    }
                }
                if (waiting > 0) {
                    showToast("$waiting app${if (waiting == 1) "" else "s"} ready. Tap Install to finish.")
                }
            } finally {
                executePlanJob = null
            }
        }
    }

    fun addCartridge(url: String) {
        viewModelScope.launch {
            val res = repo.addOrSyncCartridge(url.trim())
            res.onSuccess { count -> showToast("Cartridge loaded ($count apps)") }
                .onFailure { showToast(it.message ?: "Invalid cartridge URL") }
        }
    }

    fun toggleCartridge(cartridge: CartridgeEntity) {
        viewModelScope.launch { repo.toggleCartridge(cartridge) }
    }

    fun removeCartridge(cartridge: CartridgeEntity) {
        viewModelScope.launch { repo.removeCartridge(cartridge) }
    }

    /** A link can open the app before the catalog has loaded. */
    private suspend fun catalogApps(): List<HandsetAppItem> = uiState.first { it.allApps.isNotEmpty() }.allApps

    fun handleDeepLink(intent: Intent?) {
        // Only the InstallEntry alias, closed to other apps, may ask for an install. MainActivity is
        // open to every app and web page, and with Shizuku an install needs no confirmation.
        if (intent?.component?.className == DownloadForegroundService.INSTALL_ENTRY) {
            val appId = intent.getStringExtra(DownloadForegroundService.EXTRA_INSTALL_APP_ID).orEmpty()
            val apkPath = intent.getStringExtra(DownloadForegroundService.EXTRA_INSTALL_APK_PATH).orEmpty()
            viewModelScope.launch {
                val app = catalogApps().firstOrNull { it.id == appId }
                if (app != null) {
                    requestInstall(app)
                } else if (apkPath.isNotBlank()) {
                    AppInstallManager.installWithSystemInstaller(getApplication(), java.io.File(apkPath), appId)
                }
            }
            return
        }
        if (intent?.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let(::installFromFile)
            return
        }
        val data: Uri = intent?.data ?: return
        if ((intent.action == Intent.ACTION_VIEW || intent.action == Intent.ACTION_INSTALL_PACKAGE) &&
            (data.scheme == "content" || data.scheme == "file")
        ) {
            installFromFile(data)
            return
        }
        if (data.scheme != "handset") return
        when (data.host) {
            "plan" -> viewModelScope.launch {
                val decoded = ReceiptEngine.decodeShareUri(data.toString(), catalogApps())
                if (decoded.isNotEmpty()) {
                    navState.update { it.copy(sharedPlanPreview = decoded) }
                }
            }
            "card" -> {
                val id = data.lastPathSegment.orEmpty()
                if (id.isNotBlank()) {
                    selectTab(MainTab.PROFILE)
                    navState.update { it.copy(pendingCardId = id) }
                }
            }
            // From the notification saying an app asked or voted for is now in the store.
            "listed" -> data.getQueryParameter("url")?.let { url ->
                viewModelScope.launch {
                    repo.refreshAccepted()
                    val app = withTimeoutOrNull(8_000) { uiState.mapNotNull { listedAs(url, it.allApps) }.first() }
                    if (app != null) openDetail(app, "profile") else selectTab(MainTab.PROFILE)
                }
            }
            // Community reads a negative post id as "show the requests".
            "requests" -> {
                selectTab(MainTab.COMMUNITY)
                navState.update { it.copy(pendingPostId = -1) }
            }
            "post" -> data.lastPathSegment?.toLongOrNull()?.let { id ->
                selectTab(MainTab.COMMUNITY)
                navState.update { it.copy(pendingPostId = id) }
            }
            // A link can come from any page, so the source is only added after a yes.
            "repo" -> data.getQueryParameter("url")
                ?.takeIf { it.startsWith("https://") }
                ?.let { url -> navState.update { it.copy(pendingSource = url) } }
        }
    }

    fun confirmSource() {
        val url = navState.value.pendingSource ?: return
        navState.update { it.copy(pendingSource = null) }
        addCartridge(url)
        openSettings()
    }

    fun dismissSource() = navState.update { it.copy(pendingSource = null) }

    fun importSharedPlan(apps: List<HandsetAppItem>) {
        viewModelScope.launch {
            val base = System.currentTimeMillis()
            dao.insertPlanItems(
                apps.mapIndexed { idx, app ->
                    PlanItemEntity(appId = app.id, addedAt = base + idx)
                },
            )
            navState.update {
                it.copy(
                    sharedPlanPreview = null,
                    activeTab = MainTab.UPGRADE,
                    upgradeSection = UpgradeSection.PLAN,
                    showUpdates = false,
                )
            }
            showToast("Loaded ${apps.size} swaps into Upgrade Plan")
        }
    }

    fun dismissSharedPlan() {
        navState.update { it.copy(sharedPlanPreview = null) }
    }

    @Serializable
    private data class ObtainiumEntry(val id: String, val url: String, val author: String, val name: String)

    @Serializable
    private data class ObtainiumExport(val apps: List<ObtainiumEntry>)

    fun exportObtainiumJson(): String {
        val apps = uiState.value.planApps.map { it.first }
            .filter { it.repoSlug.isNotBlank() || it.downloadUrl.startsWith("https://") }
        val entries = apps.map { item ->
            val url = when {
                item.repoSlug.isBlank() -> item.downloadUrl
                item.downloadUrl.contains("codeberg.org", true) -> "https://codeberg.org/${item.repoSlug}"
                item.downloadUrl.contains("gitlab.com", true) -> "https://gitlab.com/${item.repoSlug}"
                else -> "https://github.com/${item.repoSlug}"
            }
            ObtainiumEntry(
                id = item.packageName,
                url = url,
                author = item.author,
                name = item.name.removeSuffix("*"),
            )
        }
        return Json.encodeToString(ObtainiumExport(entries))
    }

    fun exportLocalBackupJson(): String {
        val st = uiState.value
        val payload = LocalBackupPayload(
            bookmarks = st.bookmarks.toList(),
            planAppIds = st.planItems.map { it.appId },
            completedAppIds = st.planItems.filter { it.completed }.map { it.appId },
            radar = st.radarEntries.map {
                RadarBackupEntry(it.name, it.repoUrl, it.packageName, it.includePreReleases)
            },
        )
        return Json.encodeToString(payload)
    }

    /** Accepts a Handset backup, or a plain Radar list (a JSON array). */
    fun importLocalBackupJson(raw: String) {
        viewModelScope.launch {
            runCatching {
                val json = app.handset.store.data.network.HttpClientProvider.json
                val radar = if (raw.trimStart().startsWith("[")) {
                    raw
                } else {
                    val payload = json.decodeFromString<LocalBackupPayload>(raw)
                    payload.bookmarks.forEach { dao.addBookmark(BookmarkEntity(it)) }
                    dao.insertPlanItems(payload.planAppIds.map { id ->
                        PlanItemEntity(appId = id, completed = id in payload.completedAppIds)
                    })
                    json.encodeToString(payload.radar)
                }
                radarRepo.importJson(radar).getOrThrow()
            }.onSuccess { sources ->
                showToast(if (sources > 0) "Backup restored · $sources Radar sources" else "Backup restored")
            }.onFailure {
                showToast("That file is not a Handset backup")
            }
        }
    }

    fun showToast(msg: String) {
        navState.update { it.copy(toastMessage = msg) }
    }

    fun clearToast() {
        navState.update { it.copy(toastMessage = null) }
    }

    fun openVirusTotal(app: HandsetAppItem) {
        sounds.tap()
        navState.update { it.copy(vtApp = app) }
    }

    fun closeVirusTotal() {
        sounds.tap()
        navState.update { it.copy(vtApp = null) }
    }

    fun openInspect(app: HandsetAppItem) {
        sounds.tap()
        navState.update { it.copy(inspectApp = app) }
    }

    fun closeInspect() {
        sounds.tap()
        navState.update { it.copy(inspectApp = null) }
    }

    fun openSettings() {
        sounds.tap()
        navState.update { it.copy(showSettings = true) }
    }

    fun closeSettings() {
        sounds.tap()
        navState.update { it.copy(showSettings = false) }
    }

    fun setSoundVolume(vol: Float) {
        sounds.volume = vol.coerceIn(0f, 1f)
        sounds.play(HandsetSoundEvent.VOLUME_ADJUST, preview = true)
        viewModelScope.launch { prefs.setSoundVolume(vol) }
    }

    fun toggleSoundRespectSilent() {
        val next = !uiState.value.soundRespectSilent
        sounds.respectSilent = next
        sounds.tap()
        viewModelScope.launch { prefs.setSoundRespectSilent(next) }
    }

    fun toggleSoundScrollTicks() {
        val next = !uiState.value.soundScrollTicks
        sounds.scrollTicksEnabled = next
        sounds.tap()
        viewModelScope.launch { prefs.setSoundScrollTicks(next) }
    }

    fun setAppearance(appearance: AppAppearance) {
        sounds.tap()
        viewModelScope.launch { prefs.setAppearance(appearance.id) }
    }

    /** Picking a style plays it, even with sounds off, so the choice can be heard. */
    fun setSoundStyle(style: SoundStyle) {
        sounds.style = style
        sounds.play(HandsetSoundEvent.CHIME, preview = true)
        viewModelScope.launch { prefs.setSoundStyle(style.id) }
    }

    fun setReducedMotion(enabled: Boolean) {
        sounds.tap()
        viewModelScope.launch { prefs.setReducedMotion(enabled) }
    }

    fun toggleUseShizuku() {
        val want = !uiState.value.useShizuku
        viewModelScope.launch {
            if (want) {
                if (!ShizukuBridge.isAvailable()) {
                    sounds.play(HandsetSoundEvent.INSTALL_BLOCKED)
                    showToast("Shizuku service is not running")
                    return@launch
                }
                val granted = ShizukuBridge.requestPermission()
                if (!granted) {
                    sounds.play(HandsetSoundEvent.INSTALL_BLOCKED)
                    showToast("Shizuku permission denied")
                    return@launch
                }
                sounds.play(HandsetSoundEvent.CHIME)
                prefs.setUseShizuku(true)
                showToast("Shizuku silent installs enabled")
            } else {
                sounds.tap()
                prefs.setUseShizuku(false)
                showToast("Using standard system installer")
            }
        }
    }

    fun addRadarRepo(
        rawUrl: String,
        customName: String = "",
        customPackage: String = "",
        includePre: Boolean = false,
    ) {
        ApkMirror.playPackage(rawUrl)?.let { packageName ->
            openBrowser(ApkMirror.searchUrl(packageName))
            showToast("Open the app on APKMirror, then add its page link here")
            return
        }
        viewModelScope.launch {
            val res = radarRepo.addOrUpdateRepo(rawUrl, customName, customPackage, includePre)
            res.onSuccess { entry ->
                sounds.play(HandsetSoundEvent.RADAR_PING)
                refreshLocalDeviceState()
                showToast("Tracking ${entry.name} in Radar")
            }.onFailure { err ->
                sounds.play(HandsetSoundEvent.INSTALL_BLOCKED)
                showToast(err.message ?: "Could not resolve repository")
            }
        }
    }

    private fun openBrowser(url: String) {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { getApplication<Application>().startActivity(view) }
            .onFailure { showToast("No browser available") }
    }

    /**
     * Installs an APK, XAPK, APKM, APKS, or split ZIP the user picked, opened, or shared.
     */
    fun installFromFile(uri: Uri) {
        val scheme = uri.scheme
        if (scheme != "content" && scheme != "file") return
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val apksDir = java.io.File(context.cacheDir, "apks").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 2 * 60 * 60 * 1000L
            apksDir.listFiles()?.filter { it.name.startsWith("import_") && it.lastModified() < cutoff }?.forEach { it.delete() }

            val rawDisplayName = resolveUriFileName(context, uri)
            val safeBase = ApkDownloadManager.sanitizeToken(rawDisplayName.substringBeforeLast('.', rawDisplayName)).ifBlank { "package" }
            val rawExt = rawDisplayName.substringAfterLast('.', "").lowercase()
            val importId = "import_${System.currentTimeMillis()}_${safeBase.take(24)}"
            val initialExt = if (SplitArchiveEngine.isSupportedPackageFile("f.$rawExt")) rawExt else "bin"
            var staged = java.io.File(apksDir, "${importId}__$safeBase.$initialExt")

            showToast("Reading $rawDisplayName…")
            runCatching {
                val inputStream = if (scheme == "file") {
                    java.io.File(requireNotNull(uri.path) { "Missing file path" }).inputStream()
                } else {
                    context.contentResolver.openInputStream(uri)
                }
                inputStream.use { input ->
                    requireNotNull(input) { "The file could not be opened" }
                    staged.outputStream().use { input.copyTo(it) }
                }
                require(staged.length() > 0L) { "The file is empty" }

                if (initialExt == "bin") {
                    val detectedExt = detectPackageExtension(staged)
                    val renamed = java.io.File(apksDir, "${importId}__$safeBase.$detectedExt")
                    if (staged.renameTo(renamed)) {
                        staged = renamed
                    }
                }
                downloader.installLocalPackageFile(importId, rawDisplayName, staged)
            }.onFailure {
                staged.delete()
                showToast(it.message ?: "Could not open that file")
            }
        }
    }

    private fun resolveUriFileName(context: Application, uri: Uri): String {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = cursor.getString(idx).orEmpty().trim()
                            if (name.isNotBlank()) return name
                        }
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "package.apk"
    }

    private fun detectPackageExtension(file: java.io.File): String {
        val zip = runCatching { ZipFile(file) }.getOrNull()
            ?: error("Unsupported file. Choose an APK, XAPK, APKM, APKS, or split ZIP.")
        return zip.use { z ->
            if (z.getEntry("AndroidManifest.xml") != null) {
                "apk"
            } else if (z.getEntry("manifest.json") != null) {
                "xapk"
            } else if (z.entries().asSequence().any { it.name.endsWith(".apk", ignoreCase = true) }) {
                "apks"
            } else {
                error("No Android APK files found inside ${file.name}")
            }
        }
    }

    fun refreshRadar() {
        if (navState.value.isRefreshingRadar) return
        viewModelScope.launch {
            navState.update { it.copy(isRefreshingRadar = true) }
            val count = radarRepo.refreshAll()
            navState.update { it.copy(isRefreshingRadar = false) }
            refreshLocalDeviceState()
            if (count > 0) showToast("Refreshed $count Radar repos")
        }
    }

    fun removeRadarRepo(id: String) {
        sounds.play(HandsetSoundEvent.APK_DELETE)
        viewModelScope.launch {
            radarRepo.removeRepo(id)
            showToast("Removed from Radar")
        }
    }

    fun toggleRadarPreRelease(entry: app.handset.store.data.local.RadarRepoEntity) {
        sounds.tap()
        viewModelScope.launch {
            radarRepo.togglePreRelease(entry)
        }
    }

    fun saveVirusTotalApiKey(key: String) {
        viewModelScope.launch {
            prefs.setVirusTotalApiKey(key)
        }
    }

    fun setMorpheRepoSlug(rawSlug: String) {
        sounds.tap()
        viewModelScope.launch {
            prefs.setMorpheRepoSlug(rawSlug)
            navState.update { it.copy(morpheLiveAssets = emptyList(), morpheSyncStatus = "") }
            syncMorpheRepo(silent = false)
        }
    }

    fun syncMorpheRepo(silent: Boolean = false) {
        if (navState.value.isSyncingMorphe) return
        val slug = uiState.value.morpheRepoSlug
        viewModelScope.launch {
            navState.update { it.copy(isSyncingMorphe = true, morpheSyncStatus = "Checking Morphe builds…") }
            if (slug.equals(CatalogRepository.DEFAULT_MORPHE_BUILDS_REPO, true)) {
                val synced = repo.syncCatalogData().isSuccess
                navState.update { it.copy(isSyncingMorphe = false, morpheSyncStatus = "NullForge builds listed in the catalog") }
                if (!silent) showToast(if (synced) "Catalog refreshed" else "Could not refresh the catalog")
                return@launch
            }
            val res = repo.fetchMorpheBuildsFromRepo(slug)
            res.onSuccess { assets ->
                navState.update {
                    it.copy(
                        isSyncingMorphe = false,
                        morpheLiveAssets = assets,
                        morpheSyncStatus = if (assets.isEmpty()) "Using bundled verified Morphe builds" else "${assets.size} releases found in $slug",
                    )
                }
                if (!silent) {
                    sounds.play(HandsetSoundEvent.RADAR_PING)
                    showToast("Curated Morphe catalog verified")
                }
            }.onFailure { _ ->
                navState.update {
                    it.copy(
                        isSyncingMorphe = false,
                        morpheSyncStatus = "Using bundled verified Morphe builds",
                    )
                }
                if (!silent) {
                    sounds.play(HandsetSoundEvent.INSTALL_BLOCKED)
                    showToast("Could not refresh mirror · using bundled builds")
                }
            }
        }
    }

    fun downloadAllMissingMorphe(apps: List<HandsetAppItem>) {
        if (executePlanJob?.isActive == true) {
            cancelAllPlanDownloads()
            return
        }
        val installed = uiState.value.installedPackageNames
        val missing = apps.filter { it.packageName.isBlank() || it.packageName !in installed }
        if (missing.isEmpty()) {
            showToast("All listed Morphe builds are already installed")
            return
        }
        if (!uiState.value.unofficialAck) {
            navState.update { it.copy(pendingUnofficialApp = missing.first()) }
            return
        }
        executePlanJob = viewModelScope.launch {
            showToast("Queued ${missing.size} Morphe build${if (missing.size == 1) "" else "s"} sequentially…")
            try {
                installSequentially(missing)
            } finally {
                executePlanJob = null
            }
        }
    }

    private fun normalizeMorpheToken(raw: String): String =
        raw.lowercase()
            .removeSuffix(".apk")
            .replace(Regex("[^a-z0-9]"), "")

    private fun normalizeMorpheAssetBase(assetName: String): String =
        assetName.lowercase()
            .removeSuffix(".apk")
            .replace(Regex("[-_]?(arm64[-_]?v8a|armeabi[-_]?v7a|x86_64|x86|universal|all)$"), "")
            .replace(Regex("[-_]?v?\\d+(\\.\\d+)+.*$"), "")
            .replace(Regex("[-_]?(morphe|piko|rvb|hxreborn|lokesh|wchill)$"), "")
            .replace(Regex("[^a-z0-9]"), "")

    private fun assetToMorpheAppItem(asset: CatalogRepository.MorpheRepoAsset, repoSlug: String): HandsetAppItem {
        val cleanName = asset.assetName
            .removeSuffix(".apk")
            .replace(Regex("[-_]arm64-v8a|[-_]armeabi-v7a|[-_]universal|[-_]all", RegexOption.IGNORE_CASE), "")
            .replace('-', ' ')
            .replace('_', ' ')
            .trim()
            .replaceFirstChar { it.uppercase() }
        return HandsetAppItem(
            id = "morphe_asset:${asset.assetName}",
            name = "$cleanName*",
            packageName = "",
            author = "Morphe Builds",
            summary = "Release ${asset.tag} · ${asset.assetName}",
            iconUrl = "https://github.com/${repoSlug.substringBefore('/')}.png?size=256",
            category = StoreCategory.UTILITY,
            upgradeCategory = UpgradeCategory.SUBSCRIPTIONS_MEDIA,
            version = asset.tag,
            sizeLabel = asset.sizeLabel,
            repoSlug = repoSlug.lowercase(),
            downloadUrl = asset.downloadUrl,
            releaseKeyword = asset.assetName,
            screenshots = emptyList(),
            replaces = emptyList(),
            replacesLabel = "",
            effort = EffortLevel.NEEDS_SIDELOAD,
            tradeoffGain = "Prebuilt Morphe release downloaded directly from $repoSlug.",
            tradeoffLoss = "Unofficial patched release.",
            trustTier = TrustTier.UNOFFICIAL,
            signingFingerprint = "",
            savingsKey = null,
            shortCode = "mrp",
            license = "Morphe",
            permissionsNote = "Inspect permissions during install.",
            cartridgeName = "Morphe",
            isCurated = false,
            isRecommended = false,
        )
    }

    private var remotePrompts: List<Prompt> = emptyList()

    private fun checkLaunchPrompts() {
        viewModelScope.launch {
            val installedMap = withContext(Dispatchers.IO) {
                DeviceScannerEngine.getInstalledPackagesMap(getApplication())
            }
            val installedVer = installedMap[CatalogRepository.HANDSET_STORE_PACKAGE] ?: BuildConfig.VERSION_NAME
            val releaseInfo = repo.fetchSelfUpdateReleaseInfo()
            var hasSelfUpdate = false
            if (releaseInfo != null) {
                val (hasUpdate, _) = DeviceScannerEngine.computeUpdateState(releaseInfo.versionTag, installedVer)
                if (hasUpdate) {
                    hasSelfUpdate = true
                    val baseSelf = uiState.value.allApps.firstOrNull {
                        it.packageName == CatalogRepository.HANDSET_STORE_PACKAGE
                    } ?: repo.selfStoreFallbackItem()
                    val selfApp = baseSelf.copy(
                        version = releaseInfo.versionTag,
                        downloadUrl = releaseInfo.asset.downloadUrl,
                    )
                    navState.update {
                        it.copy(
                            selfUpdatePrompt = SelfUpdatePrompt(
                                installedVersion = installedVer,
                                latestVersion = releaseInfo.versionTag,
                                releaseNotes = releaseInfo.releaseNotes,
                                app = selfApp,
                            ),
                        )
                    }
                    checkUpdates()
                }
            }

            val launches = prefs.incrementLaunchCount()
            remotePrompts = repo.fetchPrompts()
            val handledPrompts = seenPromptIds()
            listAnnouncements(handledPrompts)
            val prompt = pickPrompt(remotePrompts, handledPrompts, BuildConfig.VERSION_CODE, launches)
            if (prompt != null &&
                (prompt.isBlocking || !hasSelfUpdate && !uiState.value.showOnboardingSetup)
            ) {
                showPrompt(prompt)
                return@launch
            }

            val handledId = prefs.getFeedbackHandledId()
            val feedbackConfig = repo.fetchFeedbackConfig()
            val showFeedback = FeedbackGateHelper.shouldShowFeedback(
                config = feedbackConfig,
                launchCount = launches,
                handledId = feedbackConfig?.id?.takeIf { it in handledPrompts } ?: handledId,
                hasSelfUpdatePrompt = hasSelfUpdate,
            ) && !uiState.value.showOnboardingSetup
            if (showFeedback && feedbackConfig != null) {
                navState.update { it.copy(feedbackPrompt = FeedbackPromptState(config = feedbackConfig)) }
            }
        }
    }

    fun dismissSelfUpdatePrompt() {
        sounds.tap()
        navState.update { it.copy(selfUpdatePrompt = null) }
    }

    fun installSelfUpdate() {
        val prompt = navState.value.selfUpdatePrompt ?: return
        requestInstall(prompt.app)
    }

    fun consumePendingPost() {
        navState.update { it.copy(pendingPostId = 0) }
    }

    fun consumePendingCard() {
        navState.update { it.copy(pendingCardId = "") }
    }

    private fun showPrompt(prompt: Prompt) {
        navState.update {
            if (prompt.type == "feedback") {
                val config = FeedbackPromptConfig(
                    id = prompt.id,
                    title = prompt.title,
                    question = prompt.body,
                    endpointUrl = prompt.endpointUrl,
                )
                it.copy(feedbackPrompt = FeedbackPromptState(config = config))
            } else {
                it.copy(remotePrompt = prompt)
            }
        }
    }

    // What was announced before this phone had the app counts as read.
    private suspend fun seenPromptIds(): Set<String> =
        prefs.handledPromptIds() + beforeInstall(remotePrompts, getApplication<Application>().installDay())

    private suspend fun listAnnouncements(handled: Set<String>) {
        val voted = prefs.votedPollIds()
        val live = remotePrompts.filter { it.isLive(BuildConfig.VERSION_CODE) && it.type != "feedback" }
        navState.update {
            it.copy(announcements = live, votedPolls = voted, unreadAnnouncements = live.count { prompt -> prompt.id !in handled })
        }
    }

    private var announcementsCheckedAt = 0L

    /** Called each time the app comes to the front, so a new announcement shows without a restart. */
    fun checkAnnouncements() {
        val now = SystemClock.elapsedRealtime()
        // The launch check covers the first one.
        if (now - announcementsCheckedAt < 25_000) return
        val first = announcementsCheckedAt == 0L
        announcementsCheckedAt = now
        if (first) return
        viewModelScope.launch {
            remotePrompts = repo.fetchPrompts()
            val handled = seenPromptIds()
            listAnnouncements(handled)
            val prompt = pickPrompt(remotePrompts, handled, BuildConfig.VERSION_CODE, Int.MAX_VALUE)
            val busy = navState.value.run { remotePrompt != null || selfUpdatePrompt != null || feedbackPrompt != null }
            if (prompt != null && !busy && !uiState.value.showOnboardingSetup) showPrompt(prompt)
        }
    }

    /** The list behind the bell. Opening it counts as reading; a poll stays unread until answered. */
    fun openAnnouncements() {
        navState.update { it.copy(showAnnouncements = true, freshAnnouncements = emptySet()) }
        viewModelScope.launch {
            remotePrompts = repo.fetchPrompts()
            val seen = seenPromptIds()
            // Marked in the list for this visit, read from then on.
            val fresh = remotePrompts.map { it.id }.toSet() - seen
            navState.update { it.copy(freshAnnouncements = fresh) }
            remotePrompts.filter { it.type == "announcement" }.forEach { prefs.markPromptHandled(it.id) }
            listAnnouncements(seenPromptIds())
        }
    }

    fun closeAnnouncements() = navState.update { it.copy(showAnnouncements = false) }

    fun answerPoll(prompt: Prompt) = navState.update { it.copy(showAnnouncements = false, remotePrompt = prompt) }

    fun dismissRemotePrompt() {
        val prompt = navState.value.remotePrompt ?: return
        navState.update { it.copy(remotePrompt = null) }
        viewModelScope.launch {
            prefs.markPromptHandled(prompt.id)
            listAnnouncements(seenPromptIds())
        }
    }

    fun voteRemotePrompt(choice: String) {
        val prompt = navState.value.remotePrompt ?: return
        navState.update { it.copy(remotePrompt = null) }
        viewModelScope.launch {
            val result = repo.submitPollVote(prompt, choice)
            // 409 is the server saying this phone has answered before.
            val before = result.exceptionOrNull()?.message == "HTTP 409"
            if (result.isSuccess || before) {
                prefs.markPollVoted(prompt.id)
                prefs.markPromptHandled(prompt.id)
                listAnnouncements(seenPromptIds())
                showToast(if (before) "This phone has already voted" else "Vote sent")
            } else {
                showToast("Could not send your vote")
            }
        }
    }

    fun openManualFeedback() {
        sounds.tap()
        viewModelScope.launch {
            val cfg = repo.fetchFeedbackConfig()
            if (cfg == null || cfg.endpointUrl.isBlank()) {
                showToast("Feedback endpoint unavailable offline")
                return@launch
            }
            navState.update {
                it.copy(feedbackPrompt = FeedbackPromptState(config = cfg, isManual = true))
            }
        }
    }

    fun dismissFeedbackPrompt() {
        val prompt = navState.value.feedbackPrompt ?: return
        sounds.tap()
        navState.update { it.copy(feedbackPrompt = null) }
        if (!prompt.isManual) {
            viewModelScope.launch {
                prefs.markFeedbackHandled(prompt.config.id)
            }
        }
    }

    fun submitFeedback(rawText: String) {
        val prompt = navState.value.feedbackPrompt ?: return
        val text = rawText.trim()
        if (text.isEmpty()) {
            navState.update { it.copy(feedbackPrompt = prompt.copy(error = "Type a short note or tap Skip")) }
            return
        }
        sounds.tap()
        navState.update { it.copy(feedbackPrompt = prompt.copy(submitting = true, error = null)) }
        viewModelScope.launch {
            val res = repo.submitFeedback(prompt.config, text, BuildConfig.VERSION_NAME)
            res.onSuccess {
                prefs.markFeedbackHandled(prompt.config.id)
                navState.update { it.copy(feedbackPrompt = null) }
                showToast("Thanks for your feedback")
            }.onFailure { err ->
                navState.update {
                    it.copy(
                        feedbackPrompt = prompt.copy(
                            submitting = false,
                            error = err.message ?: "Could not send feedback right now",
                        ),
                    )
                }
            }
        }
    }

    override fun onCleared() {
        sounds.release()
        super.onCleared()
    }
}
