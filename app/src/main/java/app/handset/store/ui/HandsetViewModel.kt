package app.handset.store.ui

import app.handset.store.data.repo.InstalledAs
import app.handset.store.data.remote.FIRST_ASK_OPEN
import app.handset.store.ui.screens.SavedSoFar
import app.handset.store.ui.screens.SwapDone
import app.handset.store.engine.savedSoFar
import app.handset.store.data.repo.Habits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.asStateFlow
import app.handset.store.data.remote.DevMessage
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.repo.DevsChat
import java.io.File
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import app.handset.store.data.repo.ReleaseLink
import app.handset.store.data.repo.LinkHost
import app.handset.store.engine.RootShell
import app.handset.store.engine.WebPages
import app.handset.store.engine.withHelpersFirst
import app.handset.store.engine.missingHelper
import app.handset.store.data.repo.withPatch
import app.handset.store.data.repo.sourceLabel
import app.handset.store.engine.SignatureVerifier
import app.handset.store.ui.screens.SourceOption
import app.handset.store.ui.screens.SourcePrompt
import app.handset.store.data.model.PatchChoice
import app.handset.store.data.local.INSTALL_ROOT
import app.handset.store.data.local.INSTALL_SHIZUKU
import app.handset.store.data.local.EVERY_VERSION
import app.handset.store.data.repo.shizukuShelf
import app.handset.store.data.remote.friendlyError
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
import app.handset.store.data.model.OnPhone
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
import java.time.LocalDate
import app.handset.store.data.remote.installDay
import app.handset.store.data.remote.beforeInstall
import app.handset.store.data.radar.RadarRepository
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.data.repo.QuizInput
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.ReceiptLineType
import app.handset.store.data.repo.ReceiptResult
import app.handset.store.data.repo.SideloadReport
import app.handset.store.data.repo.Sideloaded
import app.handset.store.data.repo.FileApp
import app.handset.store.data.repo.Lookup
import app.handset.store.data.repo.UpdateSource
import app.handset.store.engine.ApkSigners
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
import kotlinx.coroutines.awaitAll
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

// People open a store for a minute or two, so a new message has to show within seconds.
// shortcut: one small request per open app each time; lengthen it as the server nears its daily limit.
// The server has a daily limit, so an open app does not ask more than once a minute.
internal const val ANNOUNCEMENT_GAP_MS = 60_000L
private const val UPDATE_GAP_MS = 30 * 60_000L
private const val NEWEST_WAIT_MS = 5_000L
private const val REPLACE_WITHIN_MS = 3 * 60_000L
private const val SEARCH_AGAIN_DAYS = 7
private const val BUILT_IN = "The original came built into this phone, and Android won't let a patched copy replace it"

/** What a new person can say they came for. */
enum class StartChoice { SAVE, NO_ADS, UPDATE, FIND }

enum class MainTab { HOME, STORES, UPGRADE, COMMUNITY, PROFILE }

enum class StoresSection(val label: String) { MORPHE("Morphe"), RESEAM("Reseam"), SHIZUKU("Shizuku"), RADAR("Radar") }

enum class UpgradeSection(val label: String) { RECEIPT("Savings"), PLAN("Plan"), DEBLOAT("Debloat"), SYSTEM("System") }

object PlanProgressHelper {
    fun resolvePlanApps(
        planItems: List<PlanItemEntity>,
        appsById: Map<String, HandsetAppItem>,
        onPhone: OnPhone,
    ): List<Pair<HandsetAppItem, Boolean>> {
        return planItems.mapNotNull { entity ->
            val app = appsById[entity.appId] ?: return@mapNotNull null
            app to (if (onPhone.hasOriginalOf(app)) false else entity.completed || app in onPhone)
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

data class DevsChatState(
    val messages: List<DevMessage> = emptyList(),
    /** What was sent to everyone. */
    val news: List<Prompt> = emptyList(),
    val unread: Int = 0,
    val open: Boolean = false,
    val sending: Boolean = false,
    val error: String = "",
)

object FeedbackGateHelper {
    fun shouldShowFeedback(
        config: FeedbackPromptConfig?,
        launchCount: Int,
        handledId: String,
        hasSelfUpdatePrompt: Boolean,
    ): Boolean {
        if (config == null || !config.enabled || hasSelfUpdatePrompt) return false
        if (config.endpointUrl.trim().isEmpty()) return false
        if (launchCount < config.minLaunches.coerceAtLeast(FIRST_ASK_OPEN)) return false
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

/** [app] needs [helper] to sign in, and the phone does not have it. */
data class HelperPrompt(val app: HandsetAppItem, val helper: HandsetAppItem)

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
    /** Without the apps this person follows from Google Play, which belong in Radar only. */
    val storeApps: List<HandsetAppItem> = emptyList(),
    val radarEntries: List<RadarRepoEntity> = emptyList(),
    val planItems: List<PlanItemEntity> = emptyList(),
    val bookmarks: Set<String> = emptySet(),
    val cartridges: List<CartridgeEntity> = emptyList(),
    val installedMatches: List<InstalledAppMatch> = emptyList(),
    val onPhone: OnPhone = OnPhone(),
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
    val useRoot: Boolean = false,
    /** Package of the installer app picked instead of Android's own. */
    val installerApp: String = "",
    val choosePatches: Boolean = false,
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
    val sideloads: SideloadReport? = null,
    val lastQuiz: QuizInput = QuizInput(),
    val pendingUnofficialApp: HandsetAppItem? = null,
    val pendingApkCleanup: ApkCleanupPrompt? = null,
    val installIssuePrompt: InstallIssuePrompt? = null,
    val pendingAbiPick: AbiPickPrompt? = null,
    /** The app whose patches are being chosen. */
    val patchPrompt: HandsetAppItem? = null,
    val sourcePrompt: SourcePrompt? = null,
    /** The last look at which paid and tracking apps are installed. */
    val phoneReport: DeviceScanReport? = null,
    val helperPrompt: HelperPrompt? = null,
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
    /** Asks a new person what they came for, in place of a guide. */
    val showStart: Boolean = false,
    /** How often the app was opened. 0 until that is known. */
    val opens: Int = 0,
    /** Nothing popped up in this start, so one request may. */
    val mayAsk: Boolean = false,
    val isUpdatingAll: Boolean = false,
    val isInstallingAll: Boolean = false,
    val isSyncing: Boolean = false,
    val syncStatusText: String = "Offline seed ready",
    val toastMessage: String? = null,
) {
    val installedPackageNames: Set<String> get() = onPhone.packages

    /** What [UserPreferences.setInstallWay] saved. */
    val installWay: String
        get() = when {
            useShizuku -> INSTALL_SHIZUKU
            useRoot -> INSTALL_ROOT
            else -> installerApp
        }

    val appsById: Map<String, HandsetAppItem> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        allApps.associateBy { it.id }
    }

    val planApps: List<Pair<HandsetAppItem, Boolean>> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        PlanProgressHelper.resolvePlanApps(planItems, appsById, onPhone)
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
    val radarRepo = (application as HandsetApp).radar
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
        val sideloads: SideloadReport? = null,
        val lastQuiz: QuizInput = QuizInput(),
        val pendingUnofficialApp: HandsetAppItem? = null,
        val pendingApkCleanup: ApkCleanupPrompt? = null,
        val installIssuePrompt: InstallIssuePrompt? = null,
        val pendingAbiPick: AbiPickPrompt? = null,
        /** The app whose patches are being chosen. */
        val patchPrompt: HandsetAppItem? = null,
        val sourcePrompt: SourcePrompt? = null,
        val phoneReport: DeviceScanReport? = null,
        val helperPrompt: HelperPrompt? = null,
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
        val showStart: Boolean = false,
        val opens: Int = 0,
        val mayAsk: Boolean = false,
        val isUpdatingAll: Boolean = false,
        val isInstallingAll: Boolean = false,
        val isSyncing: Boolean = false,
        val syncStatusText: String = "Offline seed ready",
        val installedMatches: List<InstalledAppMatch> = emptyList(),
        val onPhone: OnPhone = OnPhone(),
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
        val useRoot: Boolean = false,
        val installerApp: String = "",
        val choosePatches: Boolean = false,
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
        prefs.useRootFlow,
        prefs.choosePatchesFlow,
        prefs.installerAppFlow,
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
            useRoot = arr[17] as Boolean,
            choosePatches = arr[18] as Boolean,
            installerApp = arr[19] as String,
        )
    }

    private val repoFlow = combine(
        repo.observeAllApps(),
        // The database tells of every write, also one that changed nothing.
        radarRepo.observeRadarEntries().distinctUntilChanged(),
        dao.observePlan().distinctUntilChanged(),
        dao.observeBookmarks().distinctUntilChanged(),
        dao.observeCartridges().distinctUntilChanged(),
    ) { apps, radar, plan, bms, cartridges ->
        Triple(apps to radar, plan to bms, cartridges)
    }

    private var appListKey: Array<Any?> = emptyArray()
    private var appListCache: List<HandsetAppItem> = emptyList()
    private var storeListCache: List<HandsetAppItem> = emptyList()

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
                    val normKw = normalizeMorpheToken(item.fileMatch)
                    val normId = normalizeMorpheToken(item.id)
                    val matched = if (normKw.isNotBlank() || normId.isNotBlank()) {
                        liveAssets.firstOrNull { asset ->
                            val normAsset = normalizeMorpheToken(asset.assetName)
                            (normKw.isNotBlank() && normAsset.contains(normKw)) ||
                                (normId.isNotBlank() && normAsset.contains(normId)) ||
                                (item.id == "youtube-morphe" && normAsset.startsWith("youtube") && !normAsset.startsWith("youtubemusic")) ||
                                (item.id == "youtube-music-morphe" && (normAsset.startsWith("youtubemusic") || normAsset.startsWith("musicmorphe") || normAsset.startsWith("musicexperimental"))) ||
                                (item.id == "twitter-morphe" && (normAsset.startsWith("xnew") || normAsset.startsWith("twitter") || normAsset.startsWith("xpiko")))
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
        storeListCache = appListCache.filterNot { it.isFromPlay }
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
        downloader.useRoot = pref.useRoot
        downloader.installerApp = pref.installerApp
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
            detailApp = nav.detailApp?.let { InstalledAs.of(getApplication(), it) },
            detailOrigin = nav.detailOrigin,
            detailRemote = nav.detailRemote,
            allApps = combinedApps,
            storeApps = storeListCache,
            radarEntries = radarEntries,
            planItems = plan,
            bookmarks = bms.map { it.appId }.toSet(),
            cartridges = cartridges,
            installedMatches = nav.installedMatches,
            onPhone = nav.onPhone,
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
            useRoot = pref.useRoot,
            installerApp = pref.installerApp,
            choosePatches = pref.choosePatches,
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
            sideloads = nav.sideloads,
            lastQuiz = nav.lastQuiz,
            pendingUnofficialApp = nav.pendingUnofficialApp,
            pendingApkCleanup = nav.pendingApkCleanup,
            installIssuePrompt = nav.installIssuePrompt,
            pendingAbiPick = nav.pendingAbiPick,
            patchPrompt = nav.patchPrompt,
            sourcePrompt = nav.sourcePrompt,
            phoneReport = nav.phoneReport,
            helperPrompt = nav.helperPrompt,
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
            showStart = nav.showStart,
            opens = nav.opens,
            mayAsk = nav.mayAsk,
            isUpdatingAll = nav.isUpdatingAll,
            isInstallingAll = nav.isInstallingAll,
            isSyncing = nav.isSyncing,
            syncStatusText = nav.syncStatusText,
            toastMessage = nav.toastMessage,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HandsetUiState())

    fun originalOf(app: HandsetAppItem) = repo.originalOf(app)
    fun trackerCount(packageName: String): Int? = repo.trackers[packageName]?.count

    /** What the store's apps on this phone replace. Null when they replace nothing we know of. */
    suspend fun savedSoFar(): SavedSoFar? = withContext(Dispatchers.IO) {
        savedSoFar(getApplication(), repo, uiState.value.storeApps, uiState.value.onPhone, uiState.value.currency)
    }

    /** The swap that was just finished, until its message is closed. */
    val swapDone = MutableStateFlow<SwapDone?>(null)

    /** Says what the first swap brings, and later each one that replaces something paid. */
    private fun noticeSwap(app: HandsetAppItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val about = runCatching { context.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull() ?: return@launch
            // An update is no swap.
            if (about.lastUpdateTime - about.firstInstallTime > 60_000) return@launch
            val original = originalOf(app)
            val price = app.savingsKey?.let { ReceiptEngine.computeSavingsDetail(prices[it], uiState.value.currency) }
            if (original == null && price == null) return@launch
            val first = Habits.takeFirstSwap(context)
            // Several apps on their way get no message in between.
            if ((!first && price == null) || uiState.value.downloadStates.values.any { it is AppInstallProgress.Downloading }) return@launch
            swapDone.value = SwapDone(
                name = app.name.removeSuffix("*"),
                original = original?.second?.name.orEmpty(),
                originalHasAds = original?.second?.ads == true,
                trackers = original?.first?.let(::trackerCount) ?: 0,
                price = price,
                pays = app.savingsKey in Habits.paying(context),
                currency = uiState.value.currency,
            )
        }
    }

    val prices: Map<String, PriceEntry> get() = repo.prices
    val collections: List<StarterCollection> get() = repo.collections

    init {
        // "Stop" in the notification ends the whole queue, not only the download in progress.
        viewModelScope.launch { DownloadServiceControlBus.stopAll.collect { cancelAllPlanDownloads() } }
        // onAppResumed looks at the phone, and it always follows.
        syncCatalog()
        checkLaunchPrompts()
        viewModelScope.launch {
            InstallEvents.events.collect { ev ->
                when (ev) {
                    is InstallEvent.Success -> {
                        sounds.play(HandsetSoundEvent.INSTALLED)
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
                        if (pkg.isNotBlank() && uiState.value.appsById[evAppId]?.packageName == pkg) prefs.setUpdateSource(pkg, evAppId)
                        if (pkg.isNotBlank()) {
                            val targetId = cleanupItem?.first ?: evAppId
                            if (targetId.isNotBlank()) {
                                radarRepo.fillPackageNameIfBlank(targetId, pkg)
                            }
                        }
                        refreshLocalDeviceState()
                        uiState.value.storeApps.firstOrNull { it.id == evAppId }?.let(::noticeSwap)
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
                        sounds.play(HandsetSoundEvent.BLOCKED)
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
                            "${ev.message} This app uses a split bundle (.xapk/.apkm), so turn on Shizuku in Profile or allow install prompts to install it."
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
                sounds.play(HandsetSoundEvent.FILE_DELETED)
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
        Habits.opened(getApplication())
        downloader.checkPendingInstalls(userReturned = true)
        installReplacement()
        refreshLocalDeviceState()
        if (System.currentTimeMillis() - updatesCheckedAt > UPDATE_GAP_MS) checkUpdates()
    }

    fun onPackageChanged() {
        downloader.checkPendingInstalls(userReturned = false)
        installReplacement()
        refreshLocalDeviceState()
    }

    // What takes the place of a copy that is being uninstalled, and when that was asked for.
    private var replacement: Pair<HandsetAppItem, Long>? = null

    /** Android does not say when an uninstall was cancelled, so an old request is dropped. */
    private fun installReplacement() {
        val (app, askedAt) = replacement ?: return
        if (System.currentTimeMillis() - askedAt > REPLACE_WITHIN_MS) {
            replacement = null
        } else if (app.packageName !in DeviceScannerEngine.getInstalledPackagesMap(getApplication())) {
            replacement = null
            downloader.startDownloadAndInstall(
                app = app,
                expectedVersion = lastLatestVersions[app.id].orEmpty(),
                downloaded = downloader.findCachedApk(app.id),
            )
        }
    }

    private suspend fun everyApp(): List<HandsetAppItem> {
        // At startup the UI state can still be empty, so wait for the catalog itself.
        val shown = uiState.value.allApps.ifEmpty { repo.observeAllApps().first { it.isNotEmpty() } }
        // What was followed or refreshed a moment ago has not reached the screen yet, so Radar is read directly.
        val apps = shown.filterNot { it.id.startsWith("radar:") } + dao.getRadarRepos().map(radarRepo::toAppItem)
        return if (apps.any { it.packageName == CatalogRepository.HANDSET_STORE_PACKAGE }) apps else apps + repo.selfStoreFallbackItem()
    }

    fun refreshLocalDeviceState() {
        viewModelScope.launch(Dispatchers.IO) {
            val installedMap = DeviceScannerEngine.getInstalledPackagesMap(getApplication())
            val installedKeys = installedMap.keys
            val apps = everyApp()
            val satisfied = prefs.getSatisfiedUpdates()
            val originals = DeviceScannerEngine.originalsOnPhone(getApplication(), apps, repo.trust)
            val matches = DeviceScannerEngine.matchInstalledCatalogApps(
                context = getApplication(),
                catalogApps = apps,
                latestVersions = lastLatestVersions,
                satisfiedUpdates = satisfied,
                heldUpdates = prefs.getHeldUpdates(),
                sources = prefs.updateSources(),
                trust = repo.trust,
                originals = originals,
            )
            val onPhone = OnPhone(installedKeys, originals)
            val appsById = apps.associateBy { it.id }
            dao.observePlan().first().forEach { entity ->
                val app = appsById[entity.appId] ?: return@forEach
                // Unticks what an older version ticked because the original was installed.
                if (entity.completed && onPhone.hasOriginalOf(app)) dao.setPlanCompleted(entity.appId, false)
                if (!entity.completed && app in onPhone) dao.setPlanCompleted(entity.appId, true)
            }
            // The store's own pick can move to another maker. A copy of the earlier one keeps getting its updates.
            val chosen = prefs.chosenBuildsFlow.first()
            apps.filter { it.patchChoices.size > 1 && it.id !in chosen && it in onPhone }.forEach { app ->
                val phone = SignatureVerifier.onPhone(getApplication(), app.packageName)
                if (repo.trust.fits(app, phone) == false) {
                    app.patchChoices.firstOrNull { repo.trust.fits(app.withPatch(it), phone) == true }?.let { prefs.chooseBuild(app.id, it.key) }
                }
            }
            navState.update {
                it.copy(
                    onPhone = onPhone,
                    installedVersionsByPackage = installedMap,
                    installedMatches = matches,
                )
            }
            lookAtPhone(installedKeys, onPhone.originals)
            followMine(installedKeys)
        }
    }

    private var followedFor: Set<String> = emptySet()
    private var followJob: Job? = null

    /**
     * Puts apps that were installed from a file into Radar without being asked, the way "Find my apps" does. Each one
     * only once, so that what someone took out of Radar stays out.
     */
    private fun followMine(installed: Set<String>) {
        if (installed == followedFor || followJob?.isActive == true) return
        followedFor = installed
        followJob = viewModelScope.launch(Dispatchers.IO) {
            val done = prefs.radarOffered()
            val today = System.currentTimeMillis() / 86_400_000L
            val asked = prefs.radarSearched().filterValues { today - (it.toLongOrNull() ?: 0) < SEARCH_AGAIN_DAYS }.keys
            val report = readSideloaded()
            var added = follow(report.sources)
            val open = report.unknown.filter { it.first.packageName !in done && it.first.packageName !in asked }.sortedBy { it.second.isEmpty() }
            // A few at a time, and no more once GitHub stops answering. The rest have their turn at the next visit.
            for (some in open.chunked(10)) {
                val found = java.util.concurrent.ConcurrentLinkedQueue<UpdateSource>()
                val missing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
                sideloadedOnGithub(some) { app, answer ->
                    if (answer is Lookup.Found) found += answer.source
                    if (answer is Lookup.None) missing += app.packageName
                }
                if (missing.isNotEmpty()) prefs.markRadarSearched(missing, today)
                added += follow(found.toList())
                if (found.size + missing.size < some.size) break
            }
            if (added > 0) showToast("Radar now follows $added more app${if (added == 1) "" else "s"} on your phone")
        }
    }

    /** Adds apps to Radar and says how many were new. What someone took out before is left alone. */
    private suspend fun follow(sources: List<UpdateSource>): Int = coroutineScope {
        val done = prefs.radarOffered()
        val added = sources.filter { it.app.packageName !in done }.map { source ->
            async { source.app.packageName.takeIf { radarRepo.addOrUpdateRepo(source.url, source.app.name, it).isSuccess } }
        }.awaitAll().filterNotNull()
        if (added.isNotEmpty()) {
            prefs.markRadarOffered(added.toSet())
            refreshLocalDeviceState()
        }
        added.size
    }

    private var scannedApps: Set<String> = emptySet()

    /** Home says what this phone could save, from the first launch on. It looks again whenever an app came or went. */
    private fun lookAtPhone(installed: Set<String>, originals: Set<String>) {
        if (installed == scannedApps) return
        scannedApps = installed
        val report = DeviceScannerEngine.scanDevice(getApplication(), originals)
        navState.update { it.copy(phoneReport = report) }
    }

    fun receiptOf(report: DeviceScanReport, appsById: Map<String, HandsetAppItem> = uiState.value.appsById): ReceiptResult {
        val state = uiState.value
        return ReceiptEngine.buildFromScanReport(
            report, appsById, repo.swaps, repo.prices, repo.diagnoses, state.currency, state.includeUnofficialInTotal,
        )
    }

    private var syncJob: Job? = null

    fun syncCatalog() {
        sounds.play(HandsetSoundEvent.REFRESH)
        syncJob = viewModelScope.launch {
            navState.update { it.copy(isSyncing = true, syncStatusText = "Syncing ${CatalogSource.label} catalog…") }
            val res = repo.syncCatalogData()
            res.onSuccess { count ->
                navState.update { it.copy(isSyncing = false, syncStatusText = "$count apps synced · ${CatalogSource.label}") }
                refreshLocalDeviceState()
                checkUpdates()
            }.onFailure {
                navState.update { it.copy(isSyncing = false, syncStatusText = "Offline mode · curated catalog") }
                checkUpdates()
            }
            launch {
                // After everything that is on screen.
                delay(10_000)
                runCatching { repo.warmSizes() }
            }
        }
    }

    /** Asked for by hand, so the screen shows that it is working. */
    fun checkUpdatesNow() {
        navState.update { it.copy(isSyncing = true) }
        viewModelScope.launch {
            radarRepo.refreshAll()
            checkUpdates(askAgainMs = 60_000L).join()
        }.invokeOnCompletion {
            // A catalog sync still running turns it off itself.
            if (syncJob?.isActive != true) navState.update { it.copy(isSyncing = false) }
        }
    }

    // The catalog sync at launch does the first check.
    private var updatesCheckedAt = System.currentTimeMillis()

    fun checkUpdates(askAgainMs: Long = UPDATE_GAP_MS): Job =
        viewModelScope.launch(Dispatchers.IO) {
            updatesCheckedAt = System.currentTimeMillis()
            val apps = everyApp()
            val installedMap = DeviceScannerEngine.getInstalledPackagesMap(getApplication())
            val installedAppIds = apps.filter { it.packageName in installedMap }.map { it.id }
            val versions = repo.checkLatestVersions(installedAppIds, askAgainMs)
            if (versions.isNotEmpty()) {
                lastLatestVersions = versions
            }
            val satisfied = prefs.getSatisfiedUpdates()
            val originals = DeviceScannerEngine.originalsOnPhone(getApplication(), apps, repo.trust)
            val matches = DeviceScannerEngine.matchInstalledCatalogApps(
                context = getApplication(),
                catalogApps = apps,
                latestVersions = versions.ifEmpty { lastLatestVersions },
                satisfiedUpdates = satisfied,
                heldUpdates = prefs.getHeldUpdates(),
                sources = prefs.updateSources(),
                trust = repo.trust,
                originals = originals,
            )
            navState.update {
                it.copy(
                    installedMatches = matches,
                    onPhone = OnPhone(installedMap.keys, originals),
                    installedVersionsByPackage = installedMap,
                )
            }
        }

    fun selectTab(tab: MainTab) {
        sounds.play(HandsetSoundEvent.TAB_CHANGE)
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
            // The usual builds come with the catalog, which keeps itself fresh. Only another source has to be asked here.
            !uiState.value.morpheRepoSlug.equals(CatalogRepository.DEFAULT_MORPHE_BUILDS_REPO, true)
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
                val shots = runCatching { repo.projectShots(app) }.getOrDefault(emptyList())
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
                navState.update { st -> st.copy(showStart = true) }
            }
        }
    }

    fun openBeginnerTutorial() {
        sounds.tap()
        navState.update { it.copy(activeTab = MainTab.HOME, detailApp = null, showUpdates = false, showBeginnerTutorial = true) }
    }

    /** Looks at the phone for the start screen, which shows what was found. */
    fun checkPhone() {
        sounds.tap()
        viewModelScope.launch(Dispatchers.IO) {
            val originals = DeviceScannerEngine.originalsOnPhone(getApplication(), everyApp(), repo.trust)
            val report = DeviceScannerEngine.scanDevice(getApplication(), originals)
            navState.update { it.copy(phoneReport = report) }
        }
    }

    /** Opens the first app a new person picked. */
    fun startWith(app: HandsetAppItem) {
        tutorialAlreadyPromptedScan = true
        navState.update { it.copy(showStart = false, activeTab = MainTab.HOME) }
        openDetail(app, "start")
        viewModelScope.launch { prefs.markTutorialSeen() }
    }

    /** Puts everything a new person picked in the plan and starts installing it. */
    fun startPlan(apps: List<HandsetAppItem>) {
        tutorialAlreadyPromptedScan = true
        openUpgrade(UpgradeSection.PLAN)
        navState.update { it.copy(showStart = false) }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            dao.insertPlanItems(apps.mapIndexed { at, app -> PlanItemEntity(appId = app.id, addedAt = now + at) })
            prefs.markTutorialSeen()
            withTimeoutOrNull(3_000) { uiState.first { state -> apps.all { app -> state.planApps.any { it.first.id == app.id } } } }
            executePlanBatch()
        }
    }

    /** Opens what a new person said they came for. */
    fun start(choice: StartChoice) {
        sounds.tap()
        tutorialAlreadyPromptedScan = true
        navState.update { it.copy(showStart = false) }
        when (choice) {
            StartChoice.SAVE -> {
                openUpgrade(UpgradeSection.RECEIPT)
                startTotalAutoScan()
            }
            StartChoice.NO_ADS -> openStores(StoresSection.MORPHE)
            StartChoice.UPDATE -> openUpdates()
            StartChoice.FIND -> selectTab(MainTab.HOME)
        }
        viewModelScope.launch { prefs.markTutorialSeen() }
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
            val (report, found) = withContext(Dispatchers.IO) {
                val apps = everyApp()
                val scan = DeviceScannerEngine.scanDevice(getApplication(), DeviceScannerEngine.originalsOnPhone(getApplication(), apps, repo.trust))
                val found = receiptOf(scan, apps.associateBy { it.id })
                val (paid, other) = found.lines.partition { it.type == ReceiptLineType.MONEY }
                scan.copy(paidCount = paid.size, otherCount = other.size, alreadyUpgradedCount = found.alreadyUpgradedCount) to found.lines.map { it.original }
            }
            navState.update {
                it.copy(
                    showScanSheet = false,
                    phoneReport = report,
                    activeScanSweep = report,
                    lastQuiz = DeviceScannerEngine.ORIGINAL_PACKAGES.entries.associate { it.value to it.key }.let { named ->
                        QuizInput(found.mapTo(HashSet()) { named[it] ?: it }, named[report.defaultBrowserPkg], report.oemKey)
                    },
                )
            }
        }
    }

    fun onDiagnosticSweepComplete() {
        val report = navState.value.activeScanSweep ?: return
        val draft = receiptOf(report)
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

    /** Asked for by hand in Radar. */
    fun findSideloaded() {
        viewModelScope.launch {
            val report = readSideloaded()
            if (report.sources.isEmpty() && report.unknown.isEmpty() && report.inStore.isEmpty()) {
                showToast("Every app here came from a store that updates it")
            } else {
                navState.update { it.copy(sideloads = report.copy(online = true)) }
                follow(report.sources)
            }
        }
    }

    /** For the open "Find my apps" list: what turns up goes into Radar at once. */
    suspend fun followFromGithub(apps: List<Pair<FileApp, String>>, onAnswer: (FileApp, Lookup) -> Unit) =
        sideloadedOnGithub(apps) { app, answer ->
            onAnswer(app, answer)
            if (answer is Lookup.Found) viewModelScope.launch { follow(listOf(answer.source)) }
        }

    private suspend fun readSideloaded() = repo.sideloaded(everyApp().mapTo(HashSet()) { it.packageName })

    fun closeSideloaded() = navState.update { it.copy(sideloads = null) }

    // Asked again only when the app starts anew, because a project may get its first release any day.
    private val nowhere = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    suspend fun sideloadedOnGithub(apps: List<Pair<FileApp, String>>, onAnswer: (FileApp, Lookup) -> Unit) {
        val pages = prefs.sideloadedPages()
        val (settled, open) = apps.partition { it.first.packageName in nowhere }
        settled.forEach { onAnswer(it.first, Lookup.None) }
        Sideloaded.onGithub(
            apps = open.map { (app, project) -> app to (pages[app.packageName]?.removePrefix(LinkHost.GITHUB.address) ?: project) },
            newest = radarRepo::newestFile,
            signersOf = ApkSigners::of,
        ) { app, answer ->
            if (answer is Lookup.Found) viewModelScope.launch { prefs.rememberSideloadedPage(app.packageName, answer.source.url) }
            if (answer is Lookup.None) nowhere += app.packageName
            onAnswer(app, answer)
        }
    }

    fun followSideloaded(sources: List<UpdateSource>) {
        closeSideloaded()
        openStores(StoresSection.RADAR)
        viewModelScope.launch {
            navState.update { it.copy(isRefreshingRadar = true) }
            val added = sources.map { async { radarRepo.addOrUpdateRepo(it.url, it.app.name, it.app.packageName).isSuccess } }.awaitAll().count { it }
            navState.update { it.copy(isRefreshingRadar = false) }
            refreshLocalDeviceState()
            sounds.play(HandsetSoundEvent.RADAR_PING)
            showToast(if (added == sources.size) "Following $added app${if (added == 1) "" else "s"}" else "Following $added of ${sources.size}. Try the others again later.")
        }
    }

    fun submitQuiz(quiz: QuizInput) {
        val state = uiState.value
        val draft = ReceiptEngine.buildFromQuiz(
            quiz = quiz,
            appsById = state.appsById,
            swaps = repo.swaps,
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
                repo.swaps,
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
                val activeIds = receipt.activeLines.map { it.appId }
                // A receipt with nothing on it leaves the plan as it was.
                if (activeIds.isNotEmpty()) {
                    dao.clearPlan()
                    val base = System.currentTimeMillis()
                    val st = uiState.value
                    dao.insertPlanItems(
                        activeIds.mapIndexed { idx, id ->
                            val alreadyInstalled = st.appsById[id]?.let { it in st.onPhone } == true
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
            val app = st.appsById[appId]
            if (app != null && st.onPhone.hasOriginalOf(app)) {
                showToast("You still have the original app. Get this one and it ticks itself.")
                return@launch
            }
            if (app != null && app in st.onPhone) {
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
            replacement = issue.app?.takeIf { it.packageName == issue.packageName }?.let { it to System.currentTimeMillis() }
            uninstallApp(issue.packageName)
        }
    }

    fun confirmAbiPick(variant: ResolvedReleaseAsset) {
        val prompt = navState.value.pendingAbiPick ?: return
        navState.update { it.copy(pendingAbiPick = null) }
        sounds.play(HandsetSoundEvent.FETCH_BEGIN)
        downloader.startDownloadAndInstall(
            app = prompt.app,
            preResolved = variant,
        )
    }

    fun installOlder(app: HandsetAppItem, release: ResolvedReleaseAsset) {
        sounds.play(HandsetSoundEvent.FETCH_BEGIN)
        downloader.startDownloadAndInstall(app = app, forceRedownload = true, preResolved = release)
    }

    fun dismissAbiPick() {
        sounds.tap()
        navState.update { it.copy(pendingAbiPick = null) }
    }

    fun requestInstall(app: HandsetAppItem, preferSystemUi: Boolean = false) = requestInstall(app, preferSystemUi, patchPicked = false, helperAsked = false)

    /** Android checks the key of a built-in app even after it was removed, so a patched copy would download for nothing. */
    private fun cannotReplace(app: HandsetAppItem): Boolean = uiState.value.run {
        onPhone.hasOriginalOf(app) && !useRoot && DeviceScannerEngine.isBuiltIn(getApplication(), app.packageName)
    }

    private fun requestInstall(asked: HandsetAppItem, preferSystemUi: Boolean, patchPicked: Boolean, helperAsked: Boolean) {
        val update = uiState.value.installedMatches.firstOrNull { it.app.id == asked.id && it.hasUpdate && !it.isPendingBuild }
        // The update can come from another maker than the one the app's page shows.
        val app = if (!patchPicked && update != null && update.app.patchKey != asked.patchKey) update.app else asked
        if (app.trustTier == TrustTier.UNOFFICIAL && !uiState.value.unofficialAck) {
            askUnofficial(app) { requestInstall(app, preferSystemUi, patchPicked, helperAsked) }
            return
        }
        if (cannotReplace(app)) {
            showToast(BUILT_IN)
            return
        }
        val matchedUpdate = update?.takeIf { it.app.patchKey == app.patchKey }
        val targetVersion = matchedUpdate?.latestVersion.orEmpty()
        val isAlreadyInstalled = app in uiState.value.onPhone ||
            matchedUpdate != null
        val isSelfStore = app.id == CatalogRepository.HANDSET_STORE_APP_ID ||
            app.packageName == CatalogRepository.HANDSET_STORE_PACKAGE

        val state = uiState.value
        val fresh = !isAlreadyInstalled && downloader.findCachedApk(app.id) == null
        if (fresh && state.choosePatches && !patchPicked && app.patchChoices.size > 1) {
            navState.update { it.copy(patchPrompt = app) }
            return
        }
        val helper = missingHelper(app, state.allApps, state.installedPackageNames)
        if (helper != null && !helperAsked) {
            navState.update { it.copy(helperPrompt = HelperPrompt(app, helper)) }
            return
        }

        val useSystemUi = preferSystemUi ||
            uiState.value.downloadStates[app.id] is AppInstallProgress.ReadyToInstall

        // Updates, reinstalls and cached APKs don't need the architecture picker.
        if (isAlreadyInstalled || isSelfStore || useSystemUi || downloader.findCachedApk(app.id) != null) {
            sounds.play(HandsetSoundEvent.FETCH_BEGIN)
            if (matchedUpdate != null && app.patchKey.isNotEmpty() && (!matchedUpdate.fitsCopy || app.patchKey != state.appsById[app.id]?.patchKey)) {
                // From here on this app follows the maker of the update.
                lastLatestVersions = lastLatestVersions - app.id
                viewModelScope.launch { prefs.chooseBuild(app.id, app.patchKey) }
            }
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
            // The catalog can be some hours old. A slow answer must not hold up the download.
            val newer = withTimeoutOrNull(NEWEST_WAIT_MS) { repo.askNewest(app, UPDATE_GAP_MS) }
            val variants = if (app.repoSlug.isBlank()) emptyList() else runCatching { repo.resolveAvailableApkVariants(app) }.getOrDefault(emptyList())
            // Cancelled while this was looking.
            if (downloader.states.value[app.id] != AppInstallProgress.Resolving) return@launch
            val uniqueArchs = variants.distinctBy { it.abiMatch }
            if (uniqueArchs.size > 1) {
                downloader.clearResolving(app.id)
                navState.update { it.copy(pendingAbiPick = AbiPickPrompt(app = app, variants = uniqueArchs)) }
            } else {
                sounds.play(HandsetSoundEvent.FETCH_BEGIN)
                downloader.startDownloadAndInstall(
                    app = app,
                    expectedVersion = newer?.versionTag.orEmpty(),
                    preResolved = variants.firstOrNull(),
                )
            }
        }
    }

    /** From an app's page, to change the maker later. */
    fun openPatchList(app: HandsetAppItem) {
        sounds.tap()
        navState.update { it.copy(patchPrompt = app) }
    }

    fun dismissPatchPrompt() = navState.update { it.copy(patchPrompt = null) }

    /** Remembers the maker, so updates keep coming from the same one, and installs that build. */
    fun installPatch(pick: PatchChoice) {
        val app = navState.value.patchPrompt ?: return
        val chosen = app.withPatch(pick)
        navState.update { it.copy(patchPrompt = null, detailApp = if (it.detailApp?.id == app.id) chosen else it.detailApp) }
        viewModelScope.launch {
            // A file from another maker must not be installed as this one.
            if (pick.key != app.patchKey) withContext(Dispatchers.IO) { downloader.findCachedApk(app.id)?.delete() }
            prefs.chooseBuild(app.id, pick.key)
            requestInstall(chosen, preferSystemUi = false, patchPicked = true, helperAsked = false)
        }
    }

    /** Every build of the installed [app] the store knows, to set which one its updates come from. */
    fun openSources(app: HandsetAppItem) {
        sounds.tap()
        viewModelScope.launch(Dispatchers.IO) {
            val phone = SignatureVerifier.onPhone(getApplication(), app.packageName)
            val current = uiState.value.installedMatches.firstOrNull { it.app.packageName == app.packageName && !it.otherKey && it.updatedBy.isEmpty() }?.app
            val builds = everyApp().flatMap { listed -> listed.patchChoices.map(listed::withPatch).ifEmpty { listOf(listed) } }
                .filter { it.packageName == app.packageName }
            val options = builds.map { build ->
                SourceOption(
                    app = build,
                    fits = repo.trust.fits(build, phone),
                    current = build.id == current?.id && (current.patchKey.isEmpty() || build.patchKey == current.patchKey),
                )
            }
            navState.update { it.copy(sourcePrompt = SourcePrompt(app, options.sortedByDescending { option -> option.fits != false })) }
        }
    }

    fun dismissSources() = navState.update { it.copy(sourcePrompt = null) }

    /** Updates come from [option] from now on. One with another key first needs the copy on the phone gone. */
    fun chooseSource(option: SourceOption) {
        sounds.tap()
        val app = option.app
        navState.update { it.copy(sourcePrompt = null) }
        viewModelScope.launch {
            prefs.setUpdateSource(app.packageName, app.id)
            if (app.patchKey.isNotEmpty()) {
                if (!option.current) withContext(Dispatchers.IO) { downloader.findCachedApk(app.id)?.delete() }
                prefs.chooseBuild(app.id, app.patchKey)
            }
            if (option.fits == false) {
                openDetail(app)
                uninstallApp(app.packageName)
            } else {
                showToast("Updates now come from ${sourceLabel(app)}")
                checkUpdates()
            }
        }
    }

    fun toggleChoosePatches() {
        sounds.tap()
        viewModelScope.launch { prefs.setChoosePatches(!uiState.value.choosePatches) }
    }

    fun dismissHelperPrompt() = navState.update { it.copy(helperPrompt = null) }

    /** Installs the helper first when asked to, then the app. */
    fun answerHelperPrompt(withHelper: Boolean) {
        val prompt = navState.value.helperPrompt ?: return
        navState.update { it.copy(helperPrompt = null) }
        helperJob = viewModelScope.launch {
            var helper: AppInstallProgress? = AppInstallProgress.Installed
            if (withHelper) installSequentially(listOf(prompt.helper)) { _, result -> helper = result }
            if (helper is AppInstallProgress.Failed) {
                showToast("${prompt.helper.name} did not install, so ${prompt.app.name} was not started")
                return@launch
            }
            // Cancelled.
            if (helper == null || helper == AppInstallProgress.Idle) return@launch
            requestInstall(prompt.app, preferSystemUi = false, patchPicked = true, helperAsked = true)
        }
    }

    fun skipUpdate(match: InstalledAppMatch, always: Boolean) {
        sounds.tap()
        viewModelScope.launch {
            prefs.holdUpdate(match.app.packageName, if (always) EVERY_VERSION else match.latestVersion)
            refreshLocalDeviceState()
        }
    }

    fun showUpdateAgain(match: InstalledAppMatch) {
        sounds.tap()
        viewModelScope.launch {
            prefs.releaseUpdate(match.app.packageName)
            refreshLocalDeviceState()
        }
    }

    /** After Android refused an update because another key signed the installed copy. */
    fun keepInstalledCopy() {
        val issue = navState.value.installIssuePrompt ?: return
        navState.update { it.copy(installIssuePrompt = null) }
        viewModelScope.launch {
            prefs.holdUpdate(issue.packageName, EVERY_VERSION)
            refreshLocalDeviceState()
            showToast("Kept your copy. Its updates are hidden here.")
        }
    }

    fun launchApp(packageName: String) {
        sounds.tap()
        if (!AppInstallManager.openApp(getApplication(), packageName)) {
            val there = packageName.isNotBlank() && runCatching { getApplication<Application>().packageManager.getPackageInfo(packageName, 0) }.isSuccess
            showToast(if (there) "This app works in the background. It has no screen to open." else "Open this app from your home screen")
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
        helperJob?.cancel()
        helperJob = null
        navState.update { it.copy(isUpdatingAll = false, isInstallingAll = false) }
    }

    /** Stops one app. A list it belongs to goes on with the next. */
    fun cancelDownload(appId: String) {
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
        coroutineScope {
            // The next ones download while Android asks about the one before.
            val files = apps.map { app ->
                async { downloader.fetch(app, preferFreshRelease, expectedVersions[app.id].orEmpty()) }
            }
            apps.forEachIndexed { index, app ->
                sounds.play(HandsetSoundEvent.FETCH_BEGIN)
                var finalState = files[index].await()
                if (finalState is AppInstallProgress.ReadyToInstall) {
                    downloader.startDownloadAndInstall(app, expectedVersion = finalState.versionTag, downloaded = File(finalState.filePath))
                    finalState = downloader.settled(app.id)
                }
                if (finalState is AppInstallProgress.ReadyToInstall) {
                    readyWaiting++
                }
                onSettled?.invoke(app, finalState)
                refreshLocalDeviceState()
            }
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
                askUnofficial(firstUnofficial.app) { updateAllBatch(matches) }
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
    private var helperJob: Job? = null

    /** Installs the apps from a share card one after another. */
    fun installAll(apps: List<HandsetAppItem>) {
        if (installAllJob?.isActive == true) {
            cancelAllPlanDownloads()
            return
        }
        if (apps.isEmpty()) return
        if (!uiState.value.unofficialAck) {
            val unofficial = apps.firstOrNull { it.trustTier == TrustTier.UNOFFICIAL }
            if (unofficial != null) {
                askUnofficial(unofficial) { installAll(apps) }
                return
            }
        }
        navState.update { it.copy(isInstallingAll = true) }
        installAllJob = viewModelScope.launch {
            val installed = withContext(Dispatchers.IO) { DeviceScannerEngine.getInstalledPackagesMap(getApplication()).keys }
            val queue = withHelpersFirst(apps, uiState.value.allApps, installed)
            showToast("Installing ${queue.size} app${if (queue.size == 1) "" else "s"} in queue…")
            installSequentially(queue)
            navState.update { it.copy(isInstallingAll = false) }
        }
    }

    /** What to go on with once the person has agreed: one app, or the whole list it came from. */
    private var afterAck: (() -> Unit)? = null

    private fun askUnofficial(app: HandsetAppItem, then: () -> Unit) {
        afterAck = then
        navState.update { it.copy(pendingUnofficialApp = app) }
    }

    fun confirmUnofficialInstall() {
        val then = afterAck ?: return
        afterAck = null
        navState.update { it.copy(pendingUnofficialApp = null) }
        viewModelScope.launch {
            prefs.ackUnofficial()
            uiState.first { it.unofficialAck }
            then()
        }
    }

    fun dismissUnofficialInstall() {
        afterAck = null
        navState.update { it.copy(pendingUnofficialApp = null) }
    }

    fun executePlanBatch() {
        if (executePlanJob?.isActive == true) {
            cancelAllPlanDownloads()
            return
        }
        val installed = uiState.value.onPhone
        val pendingUnchecked = uiState.value.planApps.filter { !it.second }.map { it.first }
        if (pendingUnchecked.isEmpty()) {
            showToast("All plan apps already checked off.")
            return
        }
        val alreadyOnDevice = pendingUnchecked.filter { it in installed }
        val (builtIn, toInstall) = pendingUnchecked.filter { it !in installed }.partition(::cannotReplace)
        if (alreadyOnDevice.isNotEmpty()) {
            viewModelScope.launch {
                alreadyOnDevice.forEach { dao.setPlanCompleted(it.id, true) }
            }
        }
        if (toInstall.isEmpty()) {
            showToast(if (builtIn.isNotEmpty()) BUILT_IN else "Checked off ${alreadyOnDevice.size} already-installed apps.")
            return
        }
        if (!uiState.value.unofficialAck) {
            val firstUnofficial = toInstall.firstOrNull { it.trustTier == TrustTier.UNOFFICIAL }
            if (firstUnofficial != null) {
                askUnofficial(firstUnofficial) { executePlanBatch() }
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
                .onFailure { showToast(friendlyError(it, "Invalid cartridge URL")) }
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
            // From the notifications about updates.
            "updates" -> openUpdates()
            "card" -> {
                val id = data.lastPathSegment.orEmpty()
                if (id.isNotBlank()) {
                    selectTab(MainTab.PROFILE)
                    navState.update { it.copy(pendingCardId = id) }
                }
            }
            // From an app's shared web page.
            "app" -> data.lastPathSegment?.let(::openAppById)
            // From the notification saying an app asked or voted for is now in the store.
            "listed" -> data.getQueryParameter("url")?.let { url ->
                viewModelScope.launch {
                    repo.refreshAccepted()
                    val app = withTimeoutOrNull(8_000) { uiState.mapNotNull { listedAs(url, it.allApps) }.first() }
                    if (app != null) openDetail(app, "profile") else selectTab(MainTab.PROFILE)
                }
            }
            "messages" -> {
                selectTab(MainTab.PROFILE)
                openChat()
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

    fun openAppById(appId: String) {
        val id = repo.currentId(appId)
        viewModelScope.launch {
            repo.refreshAccepted()
            val app = withTimeoutOrNull(8_000) {
                uiState.mapNotNull { state ->
                    state.allApps.firstOrNull { it.id == id }
                        ?: shizukuShelf(repo.shizukuEntries, state.allApps)
                            .firstNotNullOfOrNull { shelf -> shelf.second.firstOrNull { it.id == id } }
                }.first()
            }
            if (app != null) openDetail(app, "dir") else showToast("That app isn't in the store yet")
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
            showToast(if (apps.size == 1) "Added 1 app to your plan" else "Added ${apps.size} apps to your plan")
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
            ObtainiumEntry(
                id = item.packageName,
                url = item.projectUrl.ifEmpty { item.downloadUrl },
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
                RadarBackupEntry(it.name, it.repoUrl, it.packageName, it.includePreReleases, it.assetFilter)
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
                    // Unknown names are skipped when reading, so any other JSON file would pass for an empty backup.
                    val names = json.decodeFromString<kotlinx.serialization.json.JsonObject>(raw).keys
                    require(names.isEmpty() || names.any { it in setOf("bookmarks", "planAppIds", "completedAppIds", "radar") })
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
        sounds.play(HandsetSoundEvent.VOLUME_PREVIEW, preview = true)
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

    /** Takes what [UserPreferences.setInstallWay] does. Without a yes from Shizuku or root, the choice stays as it was. */
    fun chooseInstallWay(way: String) {
        viewModelScope.launch {
            val problem = when (way) {
                INSTALL_SHIZUKU -> when {
                    !ShizukuBridge.isAvailable() -> "Open Shizuku, tap Start, then try again"
                    !ShizukuBridge.requestPermission() -> "Allow Handset inside the Shizuku app, then try again"
                    else -> null
                }
                INSTALL_ROOT -> if (withContext(Dispatchers.IO) { RootShell.askForAccess() }) null else "Root access was not given"
                else -> null
            }
            if (problem != null) {
                sounds.play(HandsetSoundEvent.BLOCKED)
                showToast(problem)
                return@launch
            }
            sounds.play(HandsetSoundEvent.CHIME)
            prefs.setInstallWay(way)
        }
    }

    fun addRadarRepo(
        rawUrl: String,
        customName: String = "",
        customPackage: String = "",
        includePre: Boolean = false,
        assetFilter: String? = null,
    ) {
        viewModelScope.launch {
            val onPlay = ApkMirror.playPackage(rawUrl)
            if (onPlay != null && runCatching { getApplication<HandsetApp>().play.offers(listOf(onPlay)) }.getOrNull()?.firstOrNull()?.canInstall != true) {
                openBrowser(ApkMirror.searchUrl(onPlay))
                showToast("Open the app on APKMirror, then add its page link here")
                return@launch
            }
            val address = onPlay?.let { ReleaseLink(LinkHost.PLAY, it).source } ?: rawUrl
            val res = radarRepo.addOrUpdateRepo(address, customName, customPackage, includePre, assetFilter)
            res.onSuccess { entry ->
                sounds.play(HandsetSoundEvent.RADAR_PING)
                refreshLocalDeviceState()
                showToast("Tracking ${entry.name} in Radar")
            }.onFailure { err ->
                sounds.play(HandsetSoundEvent.BLOCKED)
                showToast(friendlyError(err, "Could not resolve repository"))
            }
        }
    }

    private fun openBrowser(url: String) {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { getApplication<Application>().startActivity(WebPages.leaving(getApplication(), view)) }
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
                showToast(friendlyError(it, "Could not open that file"))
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
            radarRepo.refreshAll()
            navState.update { it.copy(isRefreshingRadar = false) }
            refreshLocalDeviceState()
        }
    }

    fun removeRadarRepo(id: String) {
        sounds.play(HandsetSoundEvent.FILE_DELETED)
        val app = uiState.value.radarEntries.firstOrNull { it.id == id }?.packageName.orEmpty()
        viewModelScope.launch {
            if (app.isNotEmpty()) prefs.markRadarOffered(setOf(app))
            radarRepo.removeRepo(id)
            refreshLocalDeviceState()
        }
    }

    fun restoreRadarRepo(entry: RadarRepoEntity) {
        viewModelScope.launch {
            radarRepo.restore(entry)
            refreshLocalDeviceState()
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
                    sounds.play(HandsetSoundEvent.BLOCKED)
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
        val installed = uiState.value.onPhone
        val missing = apps.filter { it !in installed }
        if (missing.isEmpty()) {
            showToast("All listed Morphe builds are already installed")
            return
        }
        if (!uiState.value.unofficialAck) {
            askUnofficial(missing.first()) { downloadAllMissingMorphe(apps) }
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
            fileMatch = asset.assetName,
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

    private suspend fun loadPrompts() {
        val feed = repo.fetchPrompts()
        // With no connection the last list stays, or the counts would drop to nothing.
        remotePrompts = feed?.prompts ?: remotePrompts
        listAnnouncements(seenPromptIds())
        val written = feed?.let(devsChat::lastWritten)
        if (written != null && written > 0 && written != chatAt && devsChat.mayHaveMail && !_chat.value.open) {
            // The first read brings the tag, after which only messages to this person count.
            runCatching { readChat() }.onSuccess { chatAt = devsChat.lastWritten(feed) }
        }
    }

    private val devsChat = DevsChat(application)
    private val _chat = MutableStateFlow(DevsChatState())
    val chat = _chat.asStateFlow()

    /** When a developer had last written, the last time this phone looked. */
    private var chatAt = -1L

    private suspend fun readChat() {
        val messages = devsChat.read()
        _chat.update { it.copy(messages = messages) }
        countChat()
    }

    /** What has been on screen counts as read. */
    private suspend fun countChat() {
        val now = _chat.value
        val handled = seenPromptIds()
        val fresh = now.news.filter { it.id !in handled }
        if (now.open) {
            now.messages.lastOrNull()?.let { devsChat.seenId = maxOf(devsChat.seenId, it.id) }
            fresh.forEach { prefs.markPromptHandled(it.id) }
        }
        val unread = if (now.open) 0 else now.messages.count { !it.mine && it.id > devsChat.seenId } + fresh.size
        _chat.update { it.copy(unread = unread) }
    }

    fun openChat() {
        _chat.update { it.copy(open = true, error = "") }
        viewModelScope.launch { countChat() }
    }

    fun closeChat() = _chat.update { it.copy(open = false) }

    /** Runs while the chat is on screen, so an answer shows within seconds. */
    suspend fun followChat() {
        while (true) {
            if (devsChat.mayHaveMail) {
                runCatching { readChat() }
                    .onSuccess { _chat.update { it.copy(error = "") } }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        _chat.update { it.copy(error = friendlyError(error, "Couldn't load your messages")) }
                    }
            }
            delay(5_000)
        }
    }

    /** Clears the box only once the message has arrived. */
    fun writeToDevs(words: String, about: Prompt?, onSent: () -> Unit) {
        if (_chat.value.sending) return
        _chat.update { it.copy(sending = true, error = "") }
        viewModelScope.launch {
            val sent = runCatching { devsChat.write(words.trim(), about?.id.orEmpty()) }
            sent.onSuccess {
                onSent()
                runCatching { readChat() }
            }
            val error = sent.exceptionOrNull()?.let { friendlyError(it, "Couldn't send your message") }.orEmpty()
            _chat.update { it.copy(sending = false, error = error) }
        }
    }

    /** One pop-up or request in each start is enough. */
    private var asked = false

    fun asked() {
        asked = true
        navState.update { it.copy(mayAsk = false) }
    }

    private fun checkLaunchPrompts() {
        viewModelScope.launch {
            val launches = prefs.incrementLaunchCount()
            navState.update { it.copy(opens = launches) }
            // On its own, so the count shows without waiting for the update check.
            val prompts = launch { loadPrompts() }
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
                    // Somebody new is still looking around. The update waits in the list until the next start.
                    if (launches > 1) {
                        asked()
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
                    }
                    checkUpdates()
                }
            }

            prompts.join()
            val handledPrompts = seenPromptIds()
            val prompt = pickPrompt(remotePrompts, handledPrompts, BuildConfig.VERSION_CODE, launches)
            if (prompt != null &&
                (prompt.isBlocking || !asked && !hasSelfUpdate && !uiState.value.showOnboardingSetup)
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
            ) && !asked && !uiState.value.showOnboardingSetup
            if (showFeedback && feedbackConfig != null) {
                asked()
                navState.update { it.copy(feedbackPrompt = FeedbackPromptState(config = feedbackConfig)) }
            }
            navState.update { it.copy(mayAsk = !asked) }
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
        asked()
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
        val (news, live) = remotePrompts.filter { it.isLive(BuildConfig.VERSION_CODE) && it.type != "feedback" }.partition { it.inChat }
        navState.update {
            it.copy(announcements = live, votedPolls = voted, unreadAnnouncements = live.count { prompt -> prompt.id !in handled })
        }
        _chat.update { it.copy(news = news) }
        countChat()
    }

    private var announcementsCheckedAt: Long? = null
    private var announcementsJob: Job? = null

    /** Called each time the app comes to the front, so a new announcement shows without a restart. */
    fun checkAnnouncements() {
        val now = SystemClock.elapsedRealtime()
        val last = announcementsCheckedAt
        // Coming back to the app checks again, unless that was less than a minute ago.
        if (last != null && now - last < ANNOUNCEMENT_GAP_MS - 5_000 || announcementsJob?.isActive == true) return
        announcementsCheckedAt = now
        // The launch check covers the first one.
        if (last == null) return
        announcementsJob = viewModelScope.launch {
            loadPrompts()
            val handled = seenPromptIds()
            val prompt = pickPrompt(remotePrompts, handled, BuildConfig.VERSION_CODE, navState.value.opens)
                // News may still come while the app is open. Another question waits for the next start.
                ?.takeIf { it.type != "feedback" || !asked }
            val busy = navState.value.run { remotePrompt != null || selfUpdatePrompt != null || feedbackPrompt != null || showBeginnerTutorial || showStart }
            if (prompt != null && !busy && !uiState.value.showOnboardingSetup) showPrompt(prompt)
        }
    }

    /** The list behind the bell. Opening it counts as reading; a poll stays unread until answered. */
    fun openAnnouncements() {
        navState.update { it.copy(showAnnouncements = true, freshAnnouncements = emptySet()) }
        viewModelScope.launch {
            remotePrompts = repo.fetchPrompts()?.prompts ?: remotePrompts
            val seen = seenPromptIds()
            // Marked in the list for this visit, read from then on.
            val fresh = remotePrompts.filterNot { it.inChat }.map { it.id }.toSet() - seen
            navState.update { it.copy(freshAnnouncements = fresh) }
            remotePrompts.filter { it.type == "announcement" && !it.inChat }.forEach { prefs.markPromptHandled(it.id) }
            listAnnouncements(seenPromptIds())
        }
    }

    fun closeAnnouncements() = navState.update { it.copy(showAnnouncements = false) }

    fun answerPoll(prompt: Prompt) = navState.update { it.copy(showAnnouncements = false, remotePrompt = prompt) }

    /** [used] is true once one of its buttons was pressed, after which a daily one stays away. */
    fun dismissRemotePrompt(used: Boolean = false) {
        val prompt = navState.value.remotePrompt ?: return
        navState.update { it.copy(remotePrompt = null) }
        viewModelScope.launch {
            prompt.marks(used, LocalDate.now()).forEach { prefs.markPromptHandled(it) }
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
                prompt.marks(used = true, LocalDate.now()).forEach { prefs.markPromptHandled(it) }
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

    fun joinCredits() {
        sounds.tap()
        if (!HandsetApi.configured) return showToast("This build can't send feedback")
        val config = FeedbackPromptConfig(id = "credits", endpointUrl = "${HandsetApi.fileBase}feedback")
        navState.update { it.copy(feedbackPrompt = FeedbackPromptState(config = config, isManual = true, join = true)) }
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
                // Only the last question is remembered, and this was not one of ours.
                if (!prompt.join) prefs.markFeedbackHandled(prompt.config.id)
                navState.update { it.copy(feedbackPrompt = null) }
                showToast(if (prompt.join) "Thank you. Your name goes up when we use your idea." else "Thanks for your feedback")
            }.onFailure { err ->
                navState.update {
                    it.copy(
                        feedbackPrompt = prompt.copy(
                            submitting = false,
                            error = friendlyError(err, "Could not send feedback right now"),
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
