package app.handset.store

import androidx.compose.ui.platform.LocalContext
import app.handset.store.ui.screens.LocalGuideCard
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.ui.screens.ClaimDialog
import app.handset.store.ui.screens.Device
import app.handset.store.ui.screens.SendToDeviceDialog
import app.handset.store.ui.screens.SavedSoFar
import app.handset.store.ui.screens.SwapDoneDialog
import app.handset.store.ui.screens.PAGE_TIPS
import app.handset.store.ui.screens.PageTip
import app.handset.store.ui.screens.PageTipCard
import app.handset.store.ui.screens.ShareHowPage
import app.handset.store.data.remote.Ask
import app.handset.store.data.remote.nextAsk
import app.handset.store.ui.screens.StartScreen
import app.handset.store.ui.screens.markTipSeen
import app.handset.store.ui.screens.seenTips
import app.handset.store.ui.screens.startTips
import app.handset.store.ui.screens.ProfilePage
import app.handset.store.ui.screens.DevsChatScreen
import app.handset.store.ui.screens.DEVS_MESSAGES
import app.handset.store.ui.ANNOUNCEMENT_GAP_MS
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Share
import app.handset.store.ui.components.notificationChoices
import app.handset.store.data.model.TrustTier
import app.handset.store.ui.components.prefetchIcons
import app.handset.store.ui.components.FeedbackDialog
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import androidx.compose.material.icons.rounded.HowToVote
import androidx.compose.material.icons.rounded.Article
import app.handset.store.engine.missingHelper
import app.handset.store.ui.screens.HelperDialog
import app.handset.store.ui.screens.PatchPicker
import app.handset.store.ui.screens.AccountOfferDialog
import app.handset.store.ui.screens.NewLoginDialog
import app.handset.store.ui.screens.AnnouncementsScreen
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import android.graphics.drawable.ColorDrawable
import androidx.compose.ui.graphics.toArgb
import app.handset.store.ui.screens.SubmitAppDialog
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Upgrade
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.graphics.vector.ImageVector
import app.handset.store.R
import app.handset.store.ui.components.glass.LiquidTabBar
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.screens.OnboardingScreen
import app.handset.store.ui.components.MaterialTabBar
import app.handset.store.ui.theme.LocalAppThemeStyle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.SwapHorizontalCircle
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Memory
import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.handset.store.data.remote.Place
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import app.handset.store.ui.components.GlassNavTabSpec
import app.handset.store.ui.components.LocalLaunchApp
import app.handset.store.ui.components.WithTrust
import app.handset.store.data.repo.ReceiptResult
import app.handset.store.data.repo.sourceLabel
import app.handset.store.ui.screens.SourcePicker
import app.handset.store.ui.components.LocalScreenBackdrop
import app.handset.store.ui.components.MorpheTabIcon
import app.handset.store.ui.screens.SettingsModalSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.data.model.CurrencyCatalog
import app.handset.store.data.model.LanguageCatalog
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.ShizukuBridge
import app.handset.store.ui.HandsetViewModel
import app.handset.store.ui.MainTab
import androidx.lifecycle.viewmodel.compose.viewModel
import app.handset.store.data.remote.HandsetApi
import app.handset.store.ui.AccountViewModel
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Forum
import app.handset.store.ui.screens.ProfileScreen
import app.handset.store.ui.screens.CommunityScreen
import app.handset.store.ui.screens.SystemToolsScreen
import app.handset.store.ui.screens.DebloaterScreen
import app.handset.store.ui.screens.SectionedScreen
import app.handset.store.ui.screens.CatalogShelfScreen
import app.handset.store.ui.screens.ShizukuShelfScreen
import app.handset.store.ui.UpgradeSection
import app.handset.store.ui.StoresSection
import app.handset.store.ui.components.AnimatedOverlay
import app.handset.store.ui.components.GlassCircleButton
import app.handset.store.ui.components.HandsetMotion
import app.handset.store.ui.components.HardwareKeyButton
import app.handset.store.ui.components.HardwareKeyTone
import app.handset.store.ui.components.HorizontalHairline
import app.handset.store.ui.components.LocalDockVisible
import app.handset.store.ui.components.NotificationsOffBanner
import app.handset.store.ui.components.RemotePromptDialog
import app.handset.store.ui.components.LocalNavAnimatedScope
import app.handset.store.ui.components.LocalOpenDetailKey
import app.handset.store.ui.components.WavyDownloadBar
import app.handset.store.ui.components.LocalReducedMotion
import app.handset.store.ui.components.LocalSharedTransition
import app.handset.store.ui.screens.AppDetailScreen
import app.handset.store.ui.screens.HomeScreen
import app.handset.store.ui.screens.MorpheScreen
import app.handset.store.ui.screens.PlanScreen
import app.handset.store.ui.screens.RadarScreen
import app.handset.store.ui.screens.SideloadSheet
import app.handset.store.ui.screens.UpdatesScreen
import app.handset.store.ui.screens.UpgradeScreen
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetIcon
import app.handset.store.ui.theme.HandsetTheme
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalHandsetSounds
import app.handset.store.ui.theme.LocalStrings
import app.handset.store.ui.theme.NavIconKind
import app.handset.store.ui.scanner.DiagnosticSweepOverlay
import app.handset.store.ui.scanner.ApkReportPage
import app.handset.store.ui.scanner.ScanAndQuizOverlay
import app.handset.store.ui.scanner.ScanConfiguratorOverlay
import app.handset.store.ui.scanner.ThermalReceiptOverlay
import app.handset.store.ui.scanner.FileCheckPage
import kotlinx.coroutines.delay

class StoreActivity : ComponentActivity() {
    companion object {
        /** Opens the store on one app's page. */
        fun appPage(context: android.content.Context, appId: String): Intent =
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse("handset://app/${android.net.Uri.encode(appId)}"), context, StoreActivity::class.java)
    }

    private val vm: HandsetViewModel by viewModels()

    override fun startActivity(intent: Intent, options: Bundle?) =
        super.startActivity(app.handset.store.engine.WebPages.leaving(this, intent), options)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = clear, navigationBarStyle = clear)
        // A rebuilt screen must not open the same link again.
        if (savedInstanceState == null) vm.handleDeepLink(intent)

        // A new theme rebuilds the screen, so nothing keeps the old colors.
        lifecycleScope.launch { vm.themeChanges.collect { recreate() } }
        // Fills the gap during that rebuild with the last background instead of the launch black.
        window.setBackgroundDrawable(ColorDrawable(HandsetColors.BgChassis.toArgb()))

        setContent {
            val state by vm.uiState.collectAsStateWithLifecycle()
            HandsetTheme(
                reducedMotion = state.reducedMotion,
                languageTag = state.languageTag,
                themeStyle = state.themeStyle,
                appearance = state.appearance,
            ) {
                CompositionLocalProvider(LocalHandsetSounds provides vm.sounds) {
                    WithTrust(vm.repo) { HandsetRoot(vm) { highRefresh -> setHighRefreshRate(highRefresh) } }
                }
            }
        }
        // Drop OS window background after first frame to eliminate full-screen overdraw
        window.decorView.post { window.setBackgroundDrawable(null) }
    }

    private fun setHighRefreshRate(enable: Boolean) {
        runCatching {
            val attrs = window.attributes
            @Suppress("DEPRECATION")
            val display = (if (Build.VERSION.SDK_INT >= 30) display else null) ?: windowManager.defaultDisplay
            val current = display?.mode
            val best = if (enable && display != null && current != null) {
                display.supportedModes
                    .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                    .maxByOrNull { it.refreshRate }
            } else null
            if (attrs.preferredDisplayModeId != (best?.modeId ?: 0)) {
                attrs.preferredDisplayModeId = best?.modeId ?: 0
                attrs.preferredRefreshRate = best?.refreshRate ?: 0f
                window.attributes = attrs
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        vm.handleDeepLink(intent)
    }

    override fun onResume() {
        super.onResume()
        app.handset.store.engine.AppInstallManager.onActivityResumed(this)
        vm.onAppResumed()
    }

    override fun onPause() {
        app.handset.store.engine.AppInstallManager.onActivityPaused(this)
        super.onPause()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun HandsetRoot(
    vm: HandsetViewModel,
    onHighRefreshRate: (Boolean) -> Unit,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val account: AccountViewModel = viewModel()
    val chat by vm.chat.collectAsStateWithLifecycle()
    var showSubmit by rememberSaveable { mutableStateOf(false) }
    if (showSubmit) {
        SubmitAppDialog(
            account,
            state.allApps,
            onOpen = { app ->
                showSubmit = false
                vm.openDetail(app)
            },
            onClose = { showSubmit = false },
        )
    }
    val accountState by account.state.collectAsStateWithLifecycle()
    var offering by rememberSaveable { mutableStateOf(false) }
    val quiet = state.run {
        activeTab == MainTab.HOME && detailApp == null && !showUpdates && !showOnboardingSetup && !showStart && !showBeginnerTutorial &&
            !showOnboardingScanPrompt && remotePrompt == null && selfUpdatePrompt == null && feedbackPrompt == null && !showAnnouncements
    } && !showSubmit && !chat.open
    if (offering) {
        AccountOfferDialog(accountState, account) {
            offering = false
            account.offerAnswered()
        }
    }
    NewLoginDialog(accountState, account)
    LaunchedEffect(accountState.message) {
        if (accountState.message.isNotBlank()) {
            vm.showToast(accountState.message)
            account.clearMessage()
        }
    }
    val tabStateHolder = rememberSaveableStateHolder()
    val view = LocalView.current
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current

    // Prevent Android system click SFX from doubling up when Handset hardware SFX are active
    SideEffect {
        view.isSoundEffectsEnabled = !state.soundEffects
    }

    LaunchedEffect(state.reducedMotion) {
        onHighRefreshRate(!state.reducedMotion)
    }

    LaunchedEffect(state.toastMessage) {
        if (state.toastMessage != null) {
            delay(2600L)
            vm.clearToast()
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current

    // Once the catalog is in, fetch every logo so scrolling reads them from disk.
    val appCount = state.allApps.size
    LaunchedEffect(appCount) {
        if (appCount > 0) {
            prefetchIcons(context, state.allApps.map { it.iconUrl } + vm.repo.shizukuEntries.map { it.icon })
        }
    }
    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }
    fun notificationsAsked() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        notificationChoices(context).getBoolean("asked", false) ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    // Asked once ever, not on every start.
    fun askForNotifications() {
        if (notificationsAsked()) return
        notificationChoices(context).edit().putBoolean("asked", true).apply()
        notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    // The first download is when a notification starts to be of use.
    val downloading = state.downloadStates.values.any { it.isActiveDownload }
    LaunchedEffect(downloading) { if (downloading) askForNotifications() }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                vm.onPackageChanged()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    val hasAnyModal = state.showSettings ||
        state.showBeginnerTutorial ||
        state.inspectApp != null ||
        state.vtApp != null ||
        state.activeReceipt != null ||
        state.draftScanConfig != null ||
        state.activeScanSweep != null ||
        state.showScanSheet ||
        state.detailApp != null ||
        state.showUpdates

    BackHandler(enabled = hasAnyModal) {
        when {
            state.showSettings -> vm.closeSettings()
            state.showBeginnerTutorial -> vm.dismissBeginnerTutorial()
            state.inspectApp != null -> vm.closeInspect()
            state.vtApp != null -> vm.closeVirusTotal()
            state.activeReceipt != null -> vm.closeReceiptAndCommitPlan()
            state.draftScanConfig != null -> vm.dismissDraftConfig()
            state.activeScanSweep != null -> vm.cancelScanSweep()
            state.showScanSheet -> vm.closeScanSheet()
            state.detailApp != null -> vm.closeDetail()
            state.showUpdates -> vm.closeUpdates()
        }
    }

    val str = LocalStrings.current
    var navShown by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf<Pair<HandsetAppItem, Device>?>(null) }
    var claiming by remember { mutableStateOf<HandsetAppItem?>(null) }
    var showShareHow by rememberSaveable { mutableStateOf(false) }
    var tourStep by rememberSaveable(state.showBeginnerTutorial) { mutableIntStateOf(0) }
    val tour = TOUR
    val guide = tour[tourStep.coerceIn(0, tour.lastIndex)].takeIf { state.showBeginnerTutorial && !state.showOnboardingSetup }
    // The guide opens whatever it is talking about, sub-tabs included.
    LaunchedEffect(guide) {
        when {
            guide == null -> Unit
            guide.stores != null -> vm.openStores(guide.stores)
            guide.upgrade != null -> vm.openUpgrade(guide.upgrade)
            state.activeTab != guide.tab -> vm.selectTab(guide.tab)
        }
    }
    // The chat is a page of its own, so the guide opens it and closes it again.
    var chatByGuide by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(guide?.chat) {
        if (guide?.chat == true) vm.openChat() else if (chatByGuide) vm.closeChat()
        chatByGuide = guide?.chat == true
    }
    val guideCard: @Composable (Modifier) -> Unit = { modifier ->
        val safeIdx = tourStep.coerceIn(0, tour.lastIndex)
        val step = tour[safeIdx]

        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(HandsetColors.BgSurface)
                .border(0.75.dp, HandsetColors.InkPrimary.copy(alpha = 0.22f), RoundedCornerShape(24.dp))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(HandsetColors.SignalOrange.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(step.icon, contentDescription = null, tint = HandsetColors.SignalOrange, modifier = Modifier.size(18.dp))
                    }
                    Text(
                        text = "${str.tutorialBadge} · ${safeIdx + 1}/${tour.size}",
                        style = HandsetType.Telemetry,
                        color = HandsetColors.SignalOrange,
                    )
                }
                TextButton(onClick = { vm.dismissBeginnerTutorial() }) {
                    Text(str.tutorialSkip, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                }
            }

            Text(
                text = step.title,
                style = HandsetType.CardTitle.copy(fontSize = 18.sp),
                color = HandsetColors.InkPrimary,
            )
            Text(
                text = step.body,
                style = HandsetType.BodySmall.copy(fontSize = 13.5.sp),
                color = HandsetColors.InkSecondary,
                modifier = Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (step.tryShare) {
                    TextButton(onClick = { showShareHow = true }) {
                        Text("Show me", style = HandsetType.Body, color = HandsetColors.Accent)
                    }
                    Spacer(Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (safeIdx > 0) {
                        HardwareKeyButton(
                            label = str.backLabel,
                            tone = HardwareKeyTone.MUTED,
                            minHeight = 38.dp,
                            onClick = { tourStep = safeIdx - 1 },
                        )
                    }
                    HardwareKeyButton(
                        label = if (safeIdx < tour.lastIndex) str.tutorialNext else str.tutorialDone,
                        tone = HardwareKeyTone.PRIMARY_ORANGE,
                        minHeight = 38.dp,
                        onClick = {
                            if (safeIdx < tour.lastIndex) tourStep = safeIdx + 1
                            else vm.dismissBeginnerTutorial()
                        },
                    )
                }
            }
        }
    }
    val place = when (state.activeTab) {
        MainTab.STORES -> state.storesSection.name
        MainTab.UPGRADE -> state.upgradeSection.name
        else -> state.activeTab.name
    }
    // Read again once the first question is answered, which is when a new person gets their tips.
    var seenTips by remember(state.showStart) { mutableStateOf(seenTips(context)) }
    var shareTip by rememberSaveable { mutableStateOf(false) }
    val tipKey = if (place == "HOME" && shareTip) "SHARE" else place
    val tip = PAGE_TIPS[tipKey]?.takeIf { !hasAnyModal && !chat.open && !state.showStart && !state.showOnboardingSetup && tipKey !in seenTips }
    var profilePage by rememberSaveable { mutableStateOf<ProfilePage?>(null) }
    var openDevice by rememberSaveable { mutableStateOf<Device?>(null) }
    // Where a button of a pop-up or an announcement leads. Only the app calls this, so no web page can.
    val goTo: (String) -> Unit = goTo@{ to ->
        if (to == "close") return@goTo
        if (to.startsWith("https://")) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(to))) }
            return@goTo
        }
        vm.closeAnnouncements()
        vm.closeChat()
        if (state.showSettings) vm.closeSettings()
        if (to.startsWith("app:")) return@goTo vm.openAppById(to.removePrefix("app:"))
        fun profile(page: ProfilePage) {
            vm.selectTab(MainTab.PROFILE)
            profilePage = page
        }
        fun device(device: Device) {
            vm.selectTab(MainTab.HOME)
            openDevice = device
        }
        when (Place.of(to)) {
            Place.SHARE -> showShareHow = true
            Place.SAVINGS -> vm.openUpgrade(UpgradeSection.RECEIPT)
            Place.SCAN -> vm.startTotalAutoScan()
            Place.PLAN -> vm.openUpgrade(UpgradeSection.PLAN)
            Place.DEBLOAT -> vm.openUpgrade(UpgradeSection.DEBLOAT)
            Place.UPDATES -> vm.openUpdates()
            Place.TV -> device(Device.TV)
            Place.PC -> device(Device.PC)
            Place.MORPHE -> vm.openStores(StoresSection.MORPHE)
            Place.RESEAM -> vm.openStores(StoresSection.RESEAM)
            Place.SHIZUKU -> vm.openStores(StoresSection.SHIZUKU)
            Place.RADAR -> vm.openStores(StoresSection.RADAR)
            Place.COMMUNITY -> vm.selectTab(MainTab.COMMUNITY)
            Place.SUBMIT -> showSubmit = true
            Place.REWARDS -> profile(ProfilePage.REWARDS)
            Place.ACCOUNT -> profile(ProfilePage.ACCOUNT)
            Place.LINKS -> profile(ProfilePage.LINKS)
            Place.NOWAIT -> profile(ProfilePage.NO_WAIT)
            Place.INSTALLS -> profile(ProfilePage.INSTALLS)
            Place.CREDITS -> profile(ProfilePage.CREDITS)
            Place.FEEDBACK -> vm.openManualFeedback()
            Place.MESSAGES -> vm.openChat()
            Place.GUIDE -> vm.openBeginnerTutorial()
            Place.SETTINGS -> vm.openSettings()
            null -> Unit
        }
    }
    // One thing in each start, on a quiet Home page: never over a link someone opened, the first steps or a tip.
    LaunchedEffect(tip) { if (tip != null) vm.asked() }
    LaunchedEffect(state.mayAsk, quiet, tip == null, accountState.offerAccount) {
        if (!state.mayAsk || !quiet || tip != null) return@LaunchedEffect
        val next = nextAsk(state.opens, accountState.offerAccount, "SHARE" in seenTips, notificationsAsked()) ?: return@LaunchedEffect
        delay(1_500)
        vm.asked()
        when (next) {
            Ask.ACCOUNT -> offering = true
            Ask.SHARE_TIP -> shareTip = true
            Ask.NOTIFICATIONS -> askForNotifications()
        }
    }
    // Leaving the page counts as read, so a tip never comes twice.
    DisposableEffect(tip) {
        onDispose { if (tip != null) seenTips = markTipSeen(context, tipKey) }
    }
    // Any screen change brings the dock back, or a short list would leave it hidden.
    LaunchedEffect(state.activeTab, state.storesSection, state.upgradeSection, state.showUpdates, state.showBeginnerTutorial) {
        navShown = true
    }
    val dockTravel = with(LocalDensity.current) { 24.dp.toPx() }
    val dockScroll = remember(dockTravel) { DockScroll(dockTravel) { navShown = it } }

    val activeDetailKey = remember(state.detailApp?.id, state.detailOrigin) {
        state.detailApp?.let { "${state.detailOrigin ?: "app_icon"}:${it.id}" }
    }

    val phoneReceipt by produceState<ReceiptResult?>(null, state.phoneReport, state.currency, state.includeUnofficialInTotal, state.appsById.size) {
        value = state.phoneReport?.takeIf { state.appsById.isNotEmpty() }?.let { withContext(Dispatchers.Default) { vm.receiptOf(it) } }
    }
    val recap by produceState<SavedSoFar?>(null, state.onPhone, state.storeApps.size, state.currency) {
        value = if (state.storeApps.isEmpty()) null else vm.savedSoFar()
    }
    val swapDone by vm.swapDone.collectAsStateWithLifecycle()
    val screenBackdrop = rememberLayerBackdrop()
    val useGlassBlur = state.themeStyle.usesGlassBlur
    val rootBg = HandsetColors.BgChassis

    SharedTransitionLayout {
        CompositionLocalProvider(
            LocalSharedTransition provides this,
            LocalReducedMotion provides state.reducedMotion,
            LocalOpenDetailKey provides activeDetailKey,
            LocalDockVisible provides navShown,
            LocalLaunchApp provides vm::launchApp,
            LocalScreenBackdrop provides if (useGlassBlur) screenBackdrop else null,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(rootBg),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(dockScroll),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (useGlassBlur) Modifier.layerBackdrop(screenBackdrop) else Modifier),
                    ) {
                        AnimatedContent(
                            targetState = state.activeTab,
                            transitionSpec = {
                                // Slide and fade only: scaling a screen that feeds the glass blur drops frames.
                                val calm = state.reducedMotion
                                val side = if (targetState.ordinal > initialState.ordinal) 1 else -1
                                (slideInHorizontally(HandsetMotion.fastSpatial(calm)) { side * it / 5 } +
                                    fadeIn(HandsetMotion.fastEffects(calm))) togetherWith
                                    (slideOutHorizontally(HandsetMotion.fastSpatial(calm)) { -side * it / 5 } +
                                        fadeOut(HandsetMotion.fastEffects(calm)))
                            },
                            label = "tabSwap",
                        ) { tab ->
                            tabStateHolder.SaveableStateProvider(tab) {
                                when (tab) {
                                    MainTab.HOME -> HomeScreen(
                                        state = state,
                                        onOpenDetail = vm::openDetail,
                                        onInstall = vm::requestInstall,
                                        onCancelDownload = vm::cancelDownload,
                                        onOpenScan = vm::startTotalAutoScan,
                                        phoneReceipt = phoneReceipt,
                                        recap = recap,
                                        onDebloat = { vm.openUpgrade(UpgradeSection.DEBLOAT) },
                                        onSend = { app, device -> sending = app to device },
                                        onRefreshCatalog = vm::syncCatalog,
                                        onOpenSettings = vm::openSettings,
                                        onOpenUpdates = { vm.openUpdates() },
                                        onSubmitApp = { showSubmit = true },
                                        onOpenAnnouncements = vm::openAnnouncements,
                                        onFollowLink = { vm.addRadarRepo(it) },
                                        openDevice = openDevice,
                                        onDeviceOpened = { openDevice = null },
                                    )
                                    MainTab.STORES -> SectionedScreen(
                                        title = "Stores",
                                        icons = listOf(
                                            MorpheTabIcon,
                                            Icons.Rounded.Extension,
                                            ImageVector.vectorResource(R.drawable.ic_tab_shizuku),
                                            Icons.Rounded.Radar,
                                        ),
                                        labels = StoresSection.entries.map { it.label },
                                        selected = state.storesSection.ordinal,
                                        onSelect = { vm.openStores(StoresSection.entries[it]) },
                                        onOpenSettings = vm::openSettings,
                                    ) { section ->
                                        when (StoresSection.entries[section]) {
                                            StoresSection.MORPHE -> MorpheScreen(
                                        state = state,
                                        onOpenDetail = { app -> vm.openDetail(app, "morphe") },
                                        onInstall = vm::requestInstall,
                                        onCancelDownload = vm::cancelDownload,
                                        onSyncRepo = { vm.syncMorpheRepo(silent = false) },
                                        onChangeRepoSlug = vm::setMorpheRepoSlug,
                                        onDownloadAllMissing = vm::downloadAllMissingMorphe,
                                        onOpenSettings = vm::openSettings,
                                    )
                                            StoresSection.SHIZUKU -> ShizukuShelfScreen(
                                                state = state,
                                                entries = vm.repo.shizukuEntries,
                                                hidden = vm.repo::isHidden,
                                                onOpenInstalls = { goTo("place:installs") },
                                                onOpenDetail = vm::openDetail,
                                                onInstall = vm::requestInstall,
                                                onCancelDownload = vm::cancelDownload,
                                            )
                                            StoresSection.RESEAM -> CatalogShelfScreen(
                                                state = state,
                                                onOpenDetail = vm::openDetail,
                                                onInstall = vm::requestInstall,
                                                onCancelDownload = vm::cancelDownload,
                                            )
                                            StoresSection.RADAR -> RadarScreen(
                                        state = state,
                                        discoveryPresets = vm.radarRepo.discoveryPresets,
                                        toAppItem = vm.radarRepo::toAppItem,
                                        onAddRepo = { url, name, pkg, pre, filter -> vm.addRadarRepo(url, name, pkg, pre, filter) },
                                        onLookUp = { url, pre, filter -> vm.radarRepo.lookUp(url, includePre = pre, assetFilter = filter).getOrNull() },
                                        onRefreshRadar = vm::refreshRadar,
                                        onRemoveRepo = vm::removeRadarRepo,
                                        onRestoreRepo = vm::restoreRadarRepo,
                                        onUpdateAll = vm::updateAllBatch,
                                        onFindSideloaded = vm::findSideloaded,
                                        onOpenDetail = vm::openDetail,
                                        onInstall = vm::requestInstall,
                                        onCancelDownload = vm::cancelDownload,
                                        onInstallFile = vm::installFromFile,
                                    )
                                        }
                                    }
                                    MainTab.UPGRADE -> SectionedScreen(
                                        title = str.tabUpgrade,
                                        icons = listOf(Icons.Rounded.Savings, Icons.Rounded.Checklist, Icons.Rounded.DeleteSweep, Icons.Rounded.Memory),
                                        labels = UpgradeSection.entries.map { it.label },
                                        selected = state.upgradeSection.ordinal,
                                        onSelect = { vm.openUpgrade(UpgradeSection.entries[it]) },
                                        onOpenSettings = vm::openSettings,
                                    ) { section ->
                                        when (UpgradeSection.entries[section]) {
                                            UpgradeSection.RECEIPT -> UpgradeScreen(
                                        state = state,
                                        prices = vm.prices,
                                        collections = vm.collections,
                                        haptics = vm.haptics,
                                        hasTopOverlay = hasAnyModal,
                                        onOpenScan = vm::startTotalAutoScan,
                                        onOpenPlan = { vm.openUpgrade(UpgradeSection.PLAN) },
                                        onReopenReceipt = vm::reopenLastReceipt,
                                        onOpenDetail = { app -> vm.openDetail(app, "upgrade") },
                                        onInstall = vm::requestInstall,
                                        onCancelDownload = vm::cancelDownload,
                                        onTogglePlan = vm::togglePlan,
                                        onLoadCollection = vm::loadStarterCollection,
                                        onOpenSettings = vm::openSettings,
                                    )
                                            UpgradeSection.PLAN -> PlanScreen(
                                        state = state,
                                        prices = vm.prices,
                                        onOpenDetail = { app -> vm.openDetail(app, "plan") },
                                        onToggleCompleted = vm::togglePlanCompleted,
                                        onRemoveFromPlan = vm::removeFromPlanWithUndo,
                                        onUndoRemove = vm::undoRemoveFromPlan,
                                        onInstall = vm::requestInstall,
                                        onCancelDownload = vm::cancelDownload,
                                        onExecutePlan = vm::executePlanBatch,
                                        onCancelAllDownloads = vm::cancelAllPlanDownloads,
                                        onReprintReceipt = vm::reopenLastReceipt,
                                        onOpenScan = vm::startTotalAutoScan,
                                        onExportObtainium = vm::exportObtainiumJson,
                                        onToast = vm::showToast,
                                        onOpenSettings = vm::openSettings,
                                    )
                                            UpgradeSection.DEBLOAT -> DebloaterScreen()
                                            UpgradeSection.SYSTEM -> SystemToolsScreen(
                                                state = state,
                                                onInspect = vm::openInspect,
                                                onInstallFile = vm::installFromFile,
                                            )
                                        }
                                    }
                                    MainTab.COMMUNITY -> CommunityScreen(
                                        state.allApps,
                                        onSuggestApp = { showSubmit = true },
                                        page = guide?.community,
                                        openPost = state.pendingPostId,
                                        onPostOpened = vm::consumePendingPost,
                                    )
                                    MainTab.PROFILE -> CompositionLocalProvider(LocalGuideCard provides guideCard.takeIf { guide != null }) {
                                        ProfileScreen(
                                            state = state,
                                            onCardLinkHandled = vm::consumePendingCard,
                                            recap = recap,
                                            onOpenUpdates = { vm.openUpdates() },
                                            onOpenSettings = vm::openSettings,
                                            unreadMessages = chat.unread,
                                            onOpenMessages = vm::openChat,
                                            onOpenDetail = vm::openDetail,
                                            onInstall = vm::requestInstall,
                                            onInstallAll = vm::installAll,
                                            onCancelDownload = vm::cancelDownload,
                                            onChooseInstallWay = vm::chooseInstallWay,
                                            onTogglePatches = vm::toggleChoosePatches,
                                            onJoinCredits = vm::joinCredits,
                                            guidePage = guide?.profile,
                                            openPage = profilePage,
                                            onPageOpened = { profilePage = null },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val waiting = state.downloadStates.entries
                        .firstOrNull { it.value is AppInstallProgress.ReadyToInstall }
                        ?.let { entry -> state.appsById[entry.key] }
                    NotificationsOffBanner(
                        waitingAppName = waiting?.name?.removeSuffix("*"),
                        onInstall = { waiting?.let(vm::requestInstall) },
                        modifier = Modifier.align(Alignment.TopCenter),
                    )

                    // True optical Liquid Glass floating 6-tab navigation bar (auto-switches to Normal/Material)
                    FloatingPillDock(
                        activeTab = state.activeTab,
                        remainingCount = state.remainingUnswappedCount,
                        updateCount = state.actionableUpdateCount,
                        messageCount = chat.unread,
                        shown = navShown,
                        reducedMotion = state.reducedMotion,
                        screenBackdrop = if (useGlassBlur) screenBackdrop else null,
                        onSelect = vm::selectTab,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }


                // Updates sits below the detail, inspect and receipt layers so they can open over it.
                AnimatedOverlay(value = if (state.showUpdates) Unit else null) {
                    UpdatesScreen(
                        onClose = vm::closeUpdates,
                                        state = state,
                                        onCheckUpdates = vm::checkUpdatesNow,
                                        onSyncCatalog = vm::syncCatalog,
                                        onInstall = vm::requestInstall,
                                        loadNotes = vm.repo::releaseNotes,
                                        onSkipUpdate = vm::skipUpdate,
                                        onShowAgain = vm::showUpdateAgain,
                                        onChangeSource = vm::openSources,
                                        onUpdateAll = vm::updateAllBatch,
                                        onCancelUpdateAll = vm::cancelAllPlanDownloads,
                                        onCancelDownload = vm::cancelDownload,
                                        onOpenDetail = { app -> vm.openDetail(app, "upd_icon") },
                                        onToggleBookmark = vm::toggleBookmark,
                                        onCleanApks = vm::cleanDownloadedApks,
                                        initialTab = state.updatesTab,
                                    )
                }

                // App detail sheet
                AnimatedOverlay(value = state.detailApp) { app ->
                    val origin = state.detailOrigin ?: "app_icon"
                    val trackAction: (() -> Unit)? = if (app.repoSlug.isNotBlank() && !app.id.startsWith("radar:")) {
                        {
                            vm.addRadarRepo(
                                rawUrl = app.repoSlug,
                                customName = app.name.removeSuffix("*"),
                                customPackage = app.packageName,
                                includePre = false,
                            )
                        }
                    } else null

                    AppDetailScreen(
                        app = app,
                        blogs = accountState.posts.filter { app.id in it.appIds },
                        sharedOrigin = origin,
                        remoteDetail = state.detailRemote,
                        priceEntry = app.savingsKey?.let { vm.prices[it] },
                        original = remember(app.id) { vm.originalOf(app) },
                        trackerCount = vm::trackerCount,
                        currency = state.currency,
                        inPlan = state.planItems.any { it.appId == app.id },
                        bookmarked = app.id in state.bookmarks,
                        isInstalled = app in state.onPhone,
                        installedVersion = state.installedVersionsByPackage[app.packageName],
                        progress = state.downloadStates[app.id] ?: AppInstallProgress.Idle,
                        onBack = vm::closeDetail,
                        onToggleBookmark = { vm.toggleBookmark(app.id) },
                        voted = app.id in accountState.votes,
                        crowd = accountState.crowd?.apps?.get(app.id),
                        votes = accountState.crowd?.votes?.get(app.id) ?: app.votes,
                        onSend = { sending = app to it },
                        onClaim = if (HandsetApi.configured && ':' !in app.id) ({ claiming = app }) else null,
                        onToggleVote = if (HandsetApi.configured) {
                            { account.toggleVote(app.id) }
                        } else {
                            null
                        },
                        onTogglePlan = { vm.togglePlan(app.id) },
                        onInstall = { vm.requestInstall(app) },
                        // Unofficial builds keep the one Get button, which shows their warning first.
                        loadOlder = vm.repo.githubProject(app)
                            ?.takeIf { app.trustTier != TrustTier.UNOFFICIAL }
                            ?.let { { vm.repo.olderReleases(app) } },
                        onInstallOlder = { vm.installOlder(app, it) },
                        loadNotes = vm.repo::releaseNotes,
                        onChoosePatch = if (state.choosePatches) ({ vm.openPatchList(app) }) else null,
                        helper = if (app in state.onPhone) missingHelper(app, state.allApps, state.installedPackageNames) else null,
                        onInstallHelper = vm::requestInstall,
                        onChangeInstallWay = if (state.installWay.isEmpty()) ({ goTo("place:installs") }) else null,
                        loadSize = vm.repo::downloadSize,
                        loadCurrent = vm.repo::current,
                        updatesFrom = remember(state.installedMatches, app.id) {
                            val mine = state.installedMatches.filter { it.app.packageName == app.packageName }
                            mine.firstOrNull { !it.otherKey && it.updatedBy.isEmpty() }?.let { sourceLabel(it.app) }
                                ?: mine.firstOrNull { it.updatedBy.isNotEmpty() }?.updatedBy
                                ?: "Another maker"
                        },
                        onChangeSource = if (app in state.onPhone) ({ vm.openSources(app) }) else null,
                        match = state.installedMatches.firstOrNull { it.app.id == app.id },
                        onOpenApp = { vm.launchApp(app.packageName) },
                        onUninstall = { vm.uninstallApp(app.packageName) },
                        onOpenAppInfo = { vm.openAppSettings(app.packageName) },
                        onCancelDownload = { vm.cancelDownload(app.id) },
                        onOpenVirusTotal = { vm.openVirusTotal(app) },
                        onOpenInspect = { vm.openInspect(app) },
                        onTrackRadar = trackAction,
                        onToast = vm::showToast,
                    )
                }

                // What is inside an app
                AnimatedOverlay(value = state.inspectApp) { target ->
                    ApkReportPage(
                        app = target,
                        repo = vm.repo,
                        downloader = vm.downloader,
                        onClose = vm::closeInspect,
                    )
                }

                // Virus check
                AnimatedOverlay(value = state.vtApp) { vtApp ->
                    FileCheckPage(
                        app = vtApp,
                        savedKey = state.virusTotalApiKey,
                        repo = vm.repo,
                        downloader = vm.downloader,
                        onSaveKey = vm::saveVirusTotalApiKey,
                        onClose = vm::closeVirusTotal,
                        onToast = vm::showToast,
                    )
                }

                // Installed-app scan progress
                AnimatedOverlay(value = state.activeScanSweep) { report ->
                    DiagnosticSweepOverlay(
                        report = report,
                        haptics = vm.haptics,
                        reducedMotionPref = state.reducedMotion,
                        onSweepComplete = vm::onDiagnosticSweepComplete,
                    )
                }

                // Manual replacement quiz
                AnimatedVisibility(
                    visible = state.showScanSheet,
                    enter = fadeIn(HandsetMotion.fastEffects(state.reducedMotion)) +
                        slideInVertically(HandsetMotion.defaultSpatial(state.reducedMotion)) { it / 12 },
                    exit = fadeOut(HandsetMotion.fastEffects(state.reducedMotion)) +
                        slideOutVertically(HandsetMotion.defaultSpatial(state.reducedMotion)) { it / 14 },
                ) {
                    ScanAndQuizOverlay(
                        initialQuiz = state.lastQuiz,
                        haptics = vm.haptics,
                        reducedMotion = state.reducedMotion,
                        onSubmitQuiz = vm::submitQuiz,
                        onClose = vm::closeScanSheet,
                    )
                }

                // Scan review configurator
                AnimatedOverlay(value = state.draftScanConfig) { draft ->
                    ScanConfiguratorOverlay(
                        draft = draft,
                        haptics = vm.haptics,
                        reducedMotion = state.reducedMotion,
                        onToggleKeep = vm::toggleDraftKeep,
                        onSelectOption = vm::selectDraftOption,
                        onToggleCurrency = vm::toggleDraftPreviewCurrency,
                        onFinalizePrintReceipt = vm::finalizeDraftReceipt,
                        onDismiss = vm::dismissDraftConfig,
                    )
                }

                // Summary receipt modal
                AnimatedOverlay(value = state.activeReceipt) { receipt ->
                    ThermalReceiptOverlay(
                        receipt = receipt,
                        prices = vm.prices,
                        animateOnOpen = state.animateReceipt,
                        haptics = vm.haptics,
                        reducedMotionPref = state.reducedMotion,
                        onToggleLine = vm::toggleReceiptLine,
                        onSelectAlternative = vm::selectReceiptAlternative,
                        onToggleUnofficialInTotal = vm::toggleIncludeUnofficial,
                        onShareList = {
                            vm.closeReceiptAndCommitPlan()
                            vm.openUpgrade(UpgradeSection.PLAN)
                        },
                        onClose = vm::closeReceiptAndCommitPlan,
                        onToast = vm::showToast,
                    )
                }

                // Interactive page-by-page Beginner Tour floating over the live pages
                AnimatedVisibility(
                    visible = state.showBeginnerTutorial && !state.showOnboardingSetup,
                    enter = fadeIn(HandsetMotion.fastEffects(state.reducedMotion)) +
                        slideInVertically(HandsetMotion.defaultSpatial(state.reducedMotion)) { it / 4 },
                    exit = fadeOut(HandsetMotion.fastEffects(state.reducedMotion)) +
                        slideOutVertically(HandsetMotion.fastEffects(state.reducedMotion)) { it / 4 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 104.dp, start = 16.dp, end = 16.dp),
                ) {
                    guideCard(Modifier)
                }

                // One line about a page, the first time it is opened
                var lastTip by remember { mutableStateOf<PageTip?>(null) }
                if (tip != null) lastTip = tip
                AnimatedVisibility(
                    visible = tip != null,
                    enter = fadeIn(HandsetMotion.fastEffects(state.reducedMotion)) +
                        slideInVertically(HandsetMotion.defaultSpatial(state.reducedMotion)) { it / 4 },
                    exit = fadeOut(HandsetMotion.fastEffects(state.reducedMotion)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 104.dp, start = 16.dp, end = 16.dp),
                ) {
                    lastTip?.let { shown -> 
                        PageTipCard(
                            shown,
                            onAction = {
                                seenTips = markTipSeen(context, tipKey)
                                profilePage = ProfilePage.LINKS
                                vm.selectTab(MainTab.PROFILE)
                            },
                            onClose = { seenTips = markTipSeen(context, tipKey) },
                        )
                    }
                }

                // Hardware Toast Banner
                AnimatedVisibility(
                    visible = state.toastMessage != null,
                    enter = fadeIn(HandsetMotion.fastEffects(state.reducedMotion)) +
                        slideInVertically(HandsetMotion.defaultSpatial(state.reducedMotion)) { it } +
                        scaleIn(HandsetMotion.fastSpatial(state.reducedMotion), initialScale = 0.92f),
                    exit = fadeOut(HandsetMotion.fastEffects(state.reducedMotion)) +
                        slideOutVertically(HandsetMotion.defaultSpatial(state.reducedMotion)) { it } +
                        scaleOut(HandsetMotion.fastSpatial(state.reducedMotion), targetScale = 0.92f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 102.dp, start = 20.dp, end = 20.dp),
                ) {
                    state.toastMessage?.let { msg ->
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(HandsetColors.DockBg)
                                .border(0.5.dp, HandsetColors.BorderHairline, CircleShape)
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                        ) {
                            Text(msg, color = HandsetColors.InkPrimary, style = HandsetType.BodySmall)
                        }
                    }
                }
            }
        }
    }

    state.sideloads?.let { report ->
        SideloadSheet(
            report = report,
            kept = remember(state.installedMatches) { state.installedMatches.associateBy { it.app.packageName } },
            inRadar = remember(state.radarEntries) { state.radarEntries.mapTo(HashSet()) { it.packageName } },
            onLookOnGithub = vm::followFromGithub,
            onLookUp = { url, pre, filter -> vm.radarRepo.lookUp(url, includePre = pre, assetFilter = filter).getOrNull() },
            onAddRepo = vm::addRadarRepo,
            onFollow = vm::followSideloaded,
            onClose = vm::closeSideloaded,
        )
    }

    // Grouped iOS Expandable Settings Modal Sheet
    SettingsModalSheet(
        visible = state.showSettings,
        state = state,
        onDismiss = vm::closeSettings,
        onSelectLanguage = vm::setLanguage,
        onSelectCurrency = vm::setCurrency,
        onSelectThemeStyle = vm::setThemeStyle,
        onSelectAbiPreference = vm::setAbiPreference,
        onToggleSound = vm::toggleSoundEffects,
        onToggleReducedMotion = { vm.setReducedMotion(!state.reducedMotion) },
        onToggleIncludeUnofficial = vm::toggleIncludeUnofficial,
        onCleanApks = {
            vm.cleanDownloadedApks()
            vm.closeSettings()
        },
        onSetVtKey = vm::saveVirusTotalApiKey,
        onOpenGuide = vm::openBeginnerTutorial,
        onOpenInstalls = { goTo("place:installs") },
        onOpenFeedback = vm::openManualFeedback,
        onOpenAnnouncements = vm::openAnnouncements,
        onSetSoundVolume = vm::setSoundVolume,
        onToggleSoundRespectSilent = vm::toggleSoundRespectSilent,
        onToggleSoundScrollTicks = vm::toggleSoundScrollTicks,
        onSelectSoundStyle = vm::setSoundStyle,
        onSelectAppearance = vm::setAppearance,
        onRefreshCatalog = vm::syncCatalog,
        onOpenQuiz = vm::openManualQuiz,
        onExportBackupJson = vm::exportLocalBackupJson,
        onImportBackupJson = vm::importLocalBackupJson,
        onAddCartridge = vm::addCartridge,
        onToggleCartridge = vm::toggleCartridge,
        onRemoveCartridge = vm::removeCartridge,
    )

    // One-time Unofficial Warning Bottom Sheet
    state.pendingUnofficialApp?.let { pending ->
        ModalBottomSheet(
            onDismissRequest = vm::dismissUnofficialInstall,
            containerColor = HandsetColors.BgSurface,
            shape = RoundedCornerShape(topStart = HandsetDimens.CardRadius, topEnd = HandsetDimens.CardRadius),
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("▲ UNOFFICIAL CLIENT WARNING", style = HandsetType.Telemetry, color = HandsetColors.TrustUnofficial)
                Spacer(Modifier.height(8.dp))
                Text(pending.name, style = HandsetType.ScreenTitle, color = HandsetColors.InkPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "This app is patched or community-maintained and is NOT distributed by the original developer. Handset never hosts installers and does not guarantee safety for Unofficial apps.",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
                Spacer(Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HardwareKeyButton(
                        label = "CANCEL",
                        tone = HardwareKeyTone.MUTED,
                        modifier = Modifier.weight(1f),
                        minHeight = 44.dp,
                        onClick = vm::dismissUnofficialInstall,
                    )
                    HardwareKeyButton(
                        label = "CONTINUE INSTALL",
                        tone = HardwareKeyTone.PRIMARY_ORANGE,
                        modifier = Modifier.weight(1.4f),
                        minHeight = 44.dp,
                        onClick = vm::confirmUnofficialInstall,
                    )
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    // Post-Install APK Cleanup Dialog
    state.pendingApkCleanup?.let { prompt ->
        val mbText = String.format(java.util.Locale.US, "%.1f", prompt.sizeBytes / (1024f * 1024f))
        HandsetAlertDialog(
            onDismissRequest = vm::dismissDeleteDownloadedApk,
            containerColor = HandsetColors.BgSurface,
            shape = RoundedCornerShape(HandsetDimens.CardRadius),
            title = {
                Text(
                    "Remove installer APK?",
                    style = HandsetType.CardTitle,
                    color = HandsetColors.InkPrimary,
                )
            },
            text = {
                Text(
                    "The APK file for ${prompt.appName} ($mbText MB) is no longer needed after installation. Remove it from storage?",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = vm::confirmDeleteDownloadedApk) {
                    Text("DELETE APK", style = HandsetType.Telemetry, color = HandsetColors.SignalOrange)
                }
            },
            dismissButton = {
                TextButton(onClick = vm::dismissDeleteDownloadedApk) {
                    Text("KEEP FOR NOW", style = HandsetType.Telemetry, color = HandsetColors.InkSecondary)
                }
            },
        )
    }

    // Per-Download Architecture Picker (shown on fresh install when multiple ABIs exist)
    state.patchPrompt?.let { PatchPicker(it, onPick = vm::installPatch, onDismiss = vm::dismissPatchPrompt) }

    state.sourcePrompt?.let { SourcePicker(it, onPick = vm::chooseSource, onDismiss = vm::dismissSources) }

    state.helperPrompt?.let { HelperDialog(it.app, it.helper, onAnswer = vm::answerHelperPrompt, onDismiss = vm::dismissHelperPrompt) }

    state.pendingAbiPick?.let { pick ->
        val str = LocalStrings.current
        ModalBottomSheet(
            onDismissRequest = vm::dismissAbiPick,
            containerColor = HandsetColors.BgSurface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "${pick.app.name.removeSuffix("*")} · ${str.abiPreferenceLabel}",
                    style = HandsetType.CardTitle.copy(fontSize = 19.sp),
                    color = HandsetColors.InkPrimary,
                )
                val firstTag = pick.variants.firstOrNull()?.versionTag.orEmpty()
                if (firstTag.isNotBlank()) {
                    Text(
                        text = "$firstTag · ${pick.variants.firstOrNull()?.hostLabel.orEmpty()}",
                        style = HandsetType.BodySmall,
                        color = HandsetColors.InkSecondary,
                    )
                }
                Spacer(Modifier.height(2.dp))
                pick.variants.forEachIndexed { idx, variant ->
                    val isRecommended = idx == 0
                    val sizeText = if (variant.sizeBytes > 0L) {
                        String.format(java.util.Locale.US, "%.1f MB", variant.sizeBytes / (1024f * 1024f))
                    } else {
                        "APK"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (isRecommended) HandsetColors.SignalOrange.copy(alpha = 0.16f) else HandsetColors.BgElevated,
                            )
                            .border(
                                width = if (isRecommended) 1.dp else 0.5.dp,
                                color = if (isRecommended) HandsetColors.SignalOrange else HandsetColors.BorderHairline,
                                shape = RoundedCornerShape(16.dp),
                            )
                            .clickable { vm.confirmAbiPick(variant) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = variant.abiMatch.ifBlank { "universal" },
                                    style = HandsetType.CardTitle.copy(fontSize = 15.5.sp),
                                    color = HandsetColors.InkPrimary,
                                )
                                if (isRecommended) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(HandsetColors.TrustVerifiedDim)
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = str.abiRecommendedBadge,
                                            style = HandsetType.Telemetry.copy(fontSize = 10.sp),
                                            color = HandsetColors.TrustVerified,
                                        )
                                    }
                                }
                            }
                            Text(
                                text = variant.assetName,
                                style = HandsetType.MonoData.copy(fontSize = 11.5.sp),
                                color = HandsetColors.InkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = sizeText,
                            style = HandsetType.Telemetry,
                            color = if (isRecommended) HandsetColors.SignalOrange else HandsetColors.InkSecondary,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    // Actionable Install / Update Error & Signature Conflict Dialog
    state.installIssuePrompt?.let { issue ->
        val str = LocalStrings.current
        HandsetAlertDialog(
            onDismissRequest = vm::dismissInstallIssue,
            containerColor = HandsetColors.BgSurface,
            shape = RoundedCornerShape(HandsetDimens.CardRadius),
            title = {
                Text(
                    issue.appName,
                    style = HandsetType.CardTitle,
                    color = HandsetColors.InkPrimary,
                )
            },
            text = {
                Text(
                    issue.message,
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
            },
            confirmButton = {
                if (issue.needsUnknownSources) {
                    TextButton(onClick = vm::openUnknownSourcesSettings) {
                        Text("OPEN SETTINGS", style = HandsetType.Telemetry, color = HandsetColors.SignalOrange)
                    }
                } else if (issue.isSignatureConflict && issue.packageName.isNotBlank()) {
                    TextButton(onClick = vm::uninstallAndPrepareReinstall) {
                        Text(str.reinstallCleanAction, style = HandsetType.Telemetry, color = HandsetColors.SignalOrange)
                    }
                } else if (issue.canUseSystemInstaller) {
                    TextButton(onClick = vm::retryIssueWithSystemInstaller) {
                        Text(str.openInstallerAction, style = HandsetType.Telemetry, color = HandsetColors.SignalOrange)
                    }
                } else {
                    TextButton(onClick = vm::dismissInstallIssue) {
                        Text("OK", style = HandsetType.Telemetry, color = HandsetColors.SignalOrange)
                    }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (issue.isSignatureConflict && issue.packageName.isNotBlank()) {
                        TextButton(onClick = vm::keepInstalledCopy) {
                            Text(str.keepMyCopy, style = HandsetType.Telemetry, color = HandsetColors.Accent)
                        }
                    }
                    TextButton(onClick = vm::dismissInstallIssue) {
                        Text(str.cancelLabel, style = HandsetType.Telemetry, color = HandsetColors.InkSecondary)
                    }
                }
            },
        )
    }

    if (state.showOnboardingSetup) {
        OnboardingScreen(
            languageTag = state.languageTag,
            currency = state.currency,
            themeStyle = state.themeStyle,
            onLanguage = vm::setLanguage,
            onTheme = vm::setThemeStyle,
            onDone = vm::completeOnboardingSetup,
        )
    }

    if (showShareHow) ShareHowPage { showShareHow = false }
    sending?.let { (app, device) -> SendToDeviceDialog(app, device, vm.repo) { sending = null } }
    claiming?.let { app -> ClaimDialog(app, accountState, account) { claiming = null } }

    if (state.showStart && !state.showOnboardingSetup) StartScreen(phoneReceipt, vm::checkPhone, vm::startWith, vm::startPlan, vm::start) { startTips(context) }

    swapDone?.let { done -> SwapDoneDialog(done, recap) { vm.swapDone.value = null } }

    if (state.showOnboardingScanPrompt && !state.showOnboardingSetup && !state.showBeginnerTutorial) {
        val str = LocalStrings.current
        HandsetAlertDialog(
            onDismissRequest = vm::dismissOnboardingScanPrompt,
            containerColor = HandsetColors.BgSurface,
            title = {
                Text(str.scanPromptTitle, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
            },
            text = {
                Text(
                    str.scanPromptBody,
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = vm::acceptOnboardingScanPrompt) {
                    Text(str.scanNowLabel, style = HandsetType.Telemetry, color = HandsetColors.SignalOrange)
                }
            },
            dismissButton = {
                TextButton(onClick = vm::dismissOnboardingScanPrompt) {
                    Text(str.laterLabel, style = HandsetType.Telemetry, color = HandsetColors.InkSecondary)
                }
            },
        )
    }

    // Immediate Self-Update Prompt on launch
    state.selfUpdatePrompt?.let { upd ->
        val dl = state.downloadStates[upd.app.id] ?: AppInstallProgress.Idle
        ModalBottomSheet(
            onDismissRequest = vm::dismissSelfUpdatePrompt,
            containerColor = HandsetColors.BgSurface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("UPDATE AVAILABLE", style = HandsetType.Telemetry, color = HandsetColors.SignalOrange)
                Text(
                    "Handset Store ${upd.latestVersion}",
                    style = HandsetType.ScreenTitle.copy(fontSize = 24.sp),
                    color = HandsetColors.InkPrimary,
                )
                Text(
                    "Installed: v${upd.installedVersion} → New: ${upd.latestVersion}",
                    style = HandsetType.MonoData,
                    color = HandsetColors.InkSecondary,
                )
                if (upd.releaseNotes.isNotBlank()) {
                    Text(
                        text = upd.releaseNotes.lines().take(6).joinToString("\n"),
                        style = HandsetType.BodySmall,
                        color = HandsetColors.InkSecondary,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (dl.isActiveDownload) {
                    val frac = if (dl is AppInstallProgress.Downloading && dl.totalBytes > 0L) dl.fraction else null
                    WavyDownloadBar(
                        label = "Downloading ${upd.latestVersion}…",
                        fraction = frac,
                        onCancel = { vm.cancelDownload(upd.app.id) },
                    )
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HardwareKeyButton(
                            label = "Later",
                            tone = HardwareKeyTone.MUTED,
                            modifier = Modifier.weight(1f),
                            minHeight = 44.dp,
                            onClick = vm::dismissSelfUpdatePrompt,
                        )
                        HardwareKeyButton(
                            label = "Update Now",
                            tone = HardwareKeyTone.PRIMARY_ORANGE,
                            modifier = Modifier.weight(1.4f),
                            minHeight = 44.dp,
                            onClick = vm::installSelfUpdate,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.checkAnnouncements()
                delay(ANNOUNCEMENT_GAP_MS)
            }
        }
    }
    if (chat.open) {
        CompositionLocalProvider(LocalGuideCard provides guideCard.takeIf { guide != null }) {
            DevsChatScreen(chat, vm::followChat, vm::writeToDevs, goTo, vm::closeChat)
        }
    }
    if (state.showAnnouncements) {
        AnnouncementsScreen(state.announcements, state.freshAnnouncements, state.votedPolls, onVote = vm::answerPoll, onGo = goTo, onClose = vm::closeAnnouncements)
    }
    state.remotePrompt?.takeIf { !offering }?.let { prompt ->
        RemotePromptDialog(
            prompt = prompt,
            onVote = vm::voteRemotePrompt,
            onGo = { to ->
                // A poll still waits for its vote, and a blocking notice for what it asks.
                if (!prompt.isBlocking) vm.dismissRemotePrompt(used = prompt.type != "poll")
                goTo(to)
            },
            onDismiss = { vm.dismissRemotePrompt() },
        )
    }

// Optional Feedback Prompt from the third launch or via Settings -> Send Feedback
    state.feedbackPrompt?.let { fp ->
        FeedbackDialog(fp, username = accountState.username, onSend = vm::submitFeedback, onDismiss = vm::dismissFeedbackPrompt)
    }

    // Shared Plan Deep-Link Preview
    state.pendingSource?.let { url ->
        HandsetAlertDialog(
            onDismissRequest = vm::dismissSource,
            title = { Text("Add this source?") },
            text = { Text("Apps from a source are not checked by Handset Store. Add it only if you trust it.\n\n$url") },
            confirmButton = { TextButton(onClick = vm::confirmSource) { Text("Add") } },
            dismissButton = { TextButton(onClick = vm::dismissSource) { Text("Cancel") } },
        )
    }

    state.sharedPlanPreview?.let { sharedApps ->
        HandsetAlertDialog(
            onDismissRequest = vm::dismissSharedPlan,
            containerColor = HandsetColors.BgSurface,
            shape = RoundedCornerShape(HandsetDimens.CardRadius),
            title = { Text(if (sharedApps.size == 1) "1 app picked for you" else "${sharedApps.size} apps picked for you", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sharedApps.forEach { a -> Text(a.name.removeSuffix("*"), style = HandsetType.Body, color = HandsetColors.InkPrimary) }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.importSharedPlan(sharedApps) }) {
                    Text("Add to my plan", color = HandsetColors.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = vm::dismissSharedPlan) {
                    Text("Not now", color = HandsetColors.InkSecondary)
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FloatingPillDock(
    activeTab: MainTab,
    remainingCount: Int,
    updateCount: Int,
    messageCount: Int,
    shown: Boolean,
    reducedMotion: Boolean,
    screenBackdrop: Backdrop?,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val drop by animateFloatAsState(
        targetValue = if (shown) 0f else 1f,
        animationSpec = HandsetMotion.defaultSpatial(reducedMotion),
        label = "dockDrop",
    )
    val density = LocalDensity.current
    val navInsetPx = WindowInsets.navigationBars.getBottom(density)
    val str = LocalStrings.current
    val tabSpecs = remember(str, remainingCount, updateCount, messageCount) {
        listOf(
            GlassNavTabSpec(MainTab.HOME, "Home", Icons.Rounded.Home, badgeCount = updateCount),
            GlassNavTabSpec(MainTab.STORES, "Stores", Icons.Rounded.Storefront),
            GlassNavTabSpec(MainTab.UPGRADE, str.tabUpgrade, Icons.Rounded.PhoneAndroid, badgeCount = remainingCount),
            GlassNavTabSpec(MainTab.COMMUNITY, "Community", Icons.Rounded.Forum),
            GlassNavTabSpec(MainTab.PROFILE, "Profile", Icons.Rounded.Person, badgeCount = messageCount),
        )
    }

    val themeStyle = LocalAppThemeStyle.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            // Only the floating glass pill sits above the system bar; the other bars fill behind it.
            .then(if (themeStyle.isGlass) Modifier.navigationBarsPadding() else Modifier)
            .graphicsLayer {
                translationY = drop * (size.height + navInsetPx + 28.dp.toPx())
            },
        contentAlignment = Alignment.Center,
    ) {
        when (themeStyle) {
            AppThemeStyle.LIQUID_GLASS, AppThemeStyle.FROSTED, AppThemeStyle.OPAQUE -> LiquidTabBar(
                tabs = tabSpecs,
                selected = activeTab,
                onSelect = onSelect,
                backdrop = screenBackdrop ?: rememberCanvasBackdrop { drawRect(HandsetColors.BgChassis) },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
            AppThemeStyle.MATERIAL -> MaterialTabBar(tabSpecs, activeTab, onSelect)
        }
    }
}

private class TourStep(
    val tab: MainTab,
    val icon: ImageVector,
    val title: String,
    val body: String,
    val stores: StoresSection? = null,
    val upgrade: UpgradeSection? = null,
    /** 0 is blogs, 1 is requests. */
    val community: Int? = null,
    val profile: ProfilePage? = null,
    val chat: Boolean = false,
    /** Has a button that shows it step by step. */
    val tryShare: Boolean = false,
)

private val SHARE_STEP = TourStep(
    MainTab.PROFILE, Icons.Rounded.Share, "Share a page, get its apps",
    "In your browser or the Play Store, tap Share and pick Handset.\n• A page gives you a list of every app on it\n• A Play Store app gives you free apps to use instead",
    profile = ProfilePage.LINKS,
    tryShare = true,
)
private val LINKS_STEP = TourStep(
    MainTab.PROFILE, Icons.Rounded.Link, "Links and sharing",
    "This page is on Profile. Here you can:\n• let app links open in Handset\n• choose patches yourself",
    profile = ProfilePage.LINKS,
)
private val INSTALLS_STEP = TourStep(
    MainTab.PROFILE, Icons.Rounded.InstallMobile, "How apps install",
    "Android asks before each install. On this page of Profile you can turn that off with Shizuku, or use an installer app you like.",
    profile = ProfilePage.INSTALLS,
)
private val MESSAGES_STEP = TourStep(
    MainTab.PROFILE, Icons.Rounded.Campaign, DEVS_MESSAGES,
    "Write to us here and we answer. Our news lands here too, and you can reply to it.\nThe number on Profile is how many you have not read.",
    chat = true,
)

// One card for each tab and sub-tab, short enough to read at a glance.
private val TOUR = listOf(
    TourStep(MainTab.HOME, Icons.Rounded.Search, "Find an app", "Search or scroll, then tap Get.\nUpdates sit beside search, with a red number."),
    TourStep(MainTab.STORES, Icons.Rounded.Storefront, "Patched apps", "Morphe, Reseam and Shizuku each have their own page.", stores = StoresSection.MORPHE),
    TourStep(MainTab.STORES, Icons.Rounded.Radar, "Radar", "Paste a project link to follow its new releases.", stores = StoresSection.RADAR),
    TourStep(MainTab.UPGRADE, Icons.Rounded.Savings, "Stop paying for apps", "Scan your phone to see free apps that can replace paid ones.", upgrade = UpgradeSection.RECEIPT),
    TourStep(MainTab.UPGRADE, Icons.Rounded.Checklist, "Plan", "The free apps you picked wait here. Install them together.", upgrade = UpgradeSection.PLAN),
    TourStep(MainTab.UPGRADE, Icons.Rounded.DeleteSweep, "Debloat", "Remove apps that came with your phone, or bring them back. Needs Shizuku.", upgrade = UpgradeSection.DEBLOAT),
    TourStep(MainTab.UPGRADE, Icons.Rounded.Memory, "System", "Phone details, app permissions and an APK check.", upgrade = UpgradeSection.SYSTEM),
    TourStep(MainTab.COMMUNITY, Icons.Rounded.Article, "Blogs", "Read and like posts. Writing one needs an account.", community = 0),
    TourStep(MainTab.COMMUNITY, Icons.Rounded.HowToVote, "Requests", "Ask for an app, and vote for the ones you want.", community = 1),
    TourStep(MainTab.PROFILE, Icons.Rounded.Person, "Your things", "Updates, saved apps, votes and settings."),
    SHARE_STEP,
    LINKS_STEP,
    INSTALLS_STEP,
    MESSAGES_STEP,
)

/** Says when a scroll has gone far enough down to hide the dock, or far enough up to bring it back. */
private class DockScroll(private val travelPx: Float, private val show: (Boolean) -> Unit) : NestedScrollConnection {
    private var travelled = 0f

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        // Turning around starts the count again, so a shaky finger does nothing.
        val turned = travelled * available.y < 0f
        travelled = if (turned) available.y else travelled + available.y
        if (kotlin.math.abs(travelled) >= travelPx) {
            show(travelled > 0f)
            travelled = 0f
        }
        return Offset.Zero
    }
}
