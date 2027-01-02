package app.handset.store.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.AppTierDetail
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.PriceEntry
import app.handset.store.data.model.ResolvedReleaseAsset
import app.handset.store.data.model.TrustTier
import app.handset.store.data.remote.AppCrowd
import app.handset.store.data.remote.CommunityPost
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.repo.Original
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.InstalledAppMatch
import app.handset.store.ui.components.ActionMenu
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.ActionTileGrid
import app.handset.store.ui.components.AppIconWell
import app.handset.store.ui.components.InstallButton
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.components.IosLiquidGlassCircleButton
import app.handset.store.ui.components.IosProgressiveStatusBarBlur
import app.handset.store.ui.components.LocalReducedMotion
import app.handset.store.ui.components.reveal
import app.handset.store.ui.components.TileAction
import app.handset.store.ui.components.TrustCard
import app.handset.store.ui.components.iconGlow
import app.handset.store.ui.components.knownSize
import app.handset.store.ui.components.knownVersion
import app.handset.store.ui.components.pictureAt
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalAppThemeStyle
import app.handset.store.ui.theme.LocalHandsetSounds
import app.handset.store.ui.theme.LocalStrings
import app.handset.store.ui.theme.ScrollTickEffect
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch

/** Pixels wide for a screenshot in the row, about what its 216dp card can show. */
private const val SHOT_WIDTH = 600

@Composable
fun AppDetailScreen(
    app: HandsetAppItem,
    sharedOrigin: String = "app_icon",
    remoteDetail: AppTierDetail?,
    priceEntry: PriceEntry?,
    /** The app this one takes the place of, as package and facts. */
    original: Pair<String, Original>? = null,
    trackerCount: (String) -> Int? = { null },
    currency: String,
    inPlan: Boolean,
    bookmarked: Boolean,
    isInstalled: Boolean,
    installedVersion: String? = null,
    progress: AppInstallProgress,
    onBack: () -> Unit,
    onToggleBookmark: () -> Unit,
    voted: Boolean = false,
    onToggleVote: (() -> Unit)? = null,
    /** What people here think of it, as the newest count says. */
    crowd: AppCrowd? = null,
    votes: Int = 0,
    /** Says the app is this person's own. */
    onClaim: (() -> Unit)? = null,
    onSend: (Device) -> Unit = {},
    onTogglePlan: () -> Unit,
    onInstall: () -> Unit,
    onOpenApp: () -> Unit = {},
    onUninstall: () -> Unit = {},
    onOpenAppInfo: () -> Unit = {},
    onCancelDownload: () -> Unit,
    onOpenVirusTotal: () -> Unit,
    onOpenInspect: () -> Unit,
    onTrackRadar: (() -> Unit)? = null,
    onToast: (String) -> Unit,
    blogs: List<CommunityPost> = emptyList(),
    loadOlder: (suspend () -> List<ResolvedReleaseAsset>)? = null,
    onInstallOlder: (ResolvedReleaseAsset) -> Unit = {},
    loadNotes: suspend (HandsetAppItem) -> String = { "" },
    /** Null unless the person switched on choosing patches. */
    onChoosePatch: (() -> Unit)? = null,
    /** What the installed app still needs to sign in. */
    helper: HandsetAppItem? = null,
    onInstallHelper: (HandsetAppItem) -> Unit = {},
    /** Set while Android still asks before each install, which is when people look for another way. */
    onChangeInstallWay: (() -> Unit)? = null,
    loadSize: suspend (HandsetAppItem) -> String = { "" },
    /** The app with the version its project offers now, which can be newer than the catalog's. */
    loadCurrent: suspend (HandsetAppItem) -> HandsetAppItem = { it },
    /** Where the updates of the installed copy come from, and what opens the list to change it. */
    updatesFrom: String = "",
    onChangeSource: (() -> Unit)? = null,
    /** What the last update check said about the copy on this phone. */
    match: InstalledAppMatch? = null,
) {
    val updateTo = match?.takeIf { it.hasUpdate && !it.isPendingBuild && progress !is AppInstallProgress.Installed }?.latestVersion?.removePrefix("v")
    val context = LocalContext.current

    val sounds = LocalHandsetSounds.current
    val str = LocalStrings.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    ScrollTickEffect(listState)

    val detailHaze = rememberHazeState()

    // The list was counted from the usual build.
    val blocks = rememberBlocks(app).takeIf { app.patchKey.isEmpty() || app.patchKey == app.patchChoices.firstOrNull()?.key }
    val saving = savingOf(
        str, ReceiptEngine.computeSavingsDetail(priceEntry, currency),
        original = original?.second,
        trackers = original?.let { trackerCount(it.first) },
        patched = app.trustTier == TrustTier.UNOFFICIAL,
        blocks = blocks,
        patchedSummary = app.summary,
    )
    val screenshots = remoteDetail?.screenshots?.takeIf { it.isNotEmpty() } ?: app.screenshots
    val fullDescription = remoteDetail?.description?.takeIf { it.isNotBlank() } ?: app.summary
    var descExpanded by remember(app.id) { mutableStateOf(false) }
    val current by produceState(app, app) { value = loadCurrent(app) }
    val size by produceState(knownSize(app).ifEmpty { null }, app.id, app.downloadUrl, current) {
        value = knownSize(current).ifEmpty { loadSize(app).ifEmpty { NO_SIZE } }
    }
    val hostUrl = remember(app.id, app.repoSlug, app.downloadUrl, app.packageName, remoteDetail?.officialSite) {
        resolveRepoUrl(app, remoteDetail)
    }
    var previewIndex by remember(app.id) { mutableStateOf<Int?>(null) }

    // The row only draws what is on screen, so fetch the rest as the page opens.
    LaunchedEffect(screenshots) {
        val loader = SingletonImageLoader.get(context)
        screenshots.take(8).forEach { shot ->
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(pictureAt(shot, SHOT_WIDTH, null))
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .build(),
            )
        }
    }


    BackHandler(enabled = previewIndex != null) {
        previewIndex = null
    }

    val shareApp: () -> Unit = {
        val cleanName = app.name.removeSuffix("*")
        val shareText = buildString {
            if (app.isCurated) {
                append("Replace ${app.replacesLabel} with $cleanName")
            } else {
                append("Check out $cleanName on Handset Store")
            }
            // Apps the person tracks privately have no page, so those links lead to the store itself.
            val listed = if (':' in app.id) "handset-store" else app.id
            if (HandsetApi.configured) append("\n${HandsetApi.appPage(listed)}")
        }
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        context.startActivity(Intent.createChooser(share, "Share $cleanName"))
    }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val heroThresholdPx = with(density) { 170.dp.toPx() }
    val calm = LocalReducedMotion.current
    val showStickyMiniHeader by remember(listState, heroThresholdPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > heroThresholdPx
        }
    }
    val miniAlpha by animateFloatAsState(
        targetValue = if (showStickyMiniHeader) 1f else 0f,
        animationSpec = tween(180),
        label = "detailMiniAlpha",
    )
    val miniScale by animateFloatAsState(
        targetValue = if (showStickyMiniHeader) 1f else 0.88f,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 500f),
        label = "detailMiniScale",
    )

    val useGlassBlur = LocalAppThemeStyle.current.usesGlassBlur
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HandsetColors.BgChassis),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (useGlassBlur) {
                        Modifier.hazeSource(detailHaze)
                    } else {
                        Modifier
                    },
                )
                .background(HandsetColors.BgChassis),
            contentPadding = PaddingValues(
                top = statusTop + 62.dp,
                bottom = navBottom + 44.dp,
            ),
        ) {
            // What it is and the one button that matters, then everything else.
            item("detail_hero") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .iconGlow(app.iconUrl)
                        .padding(horizontal = HandsetDimens.ScreenPad)
                        .padding(top = 6.dp),
                ) {
                    // Sinks back as the page moves up, while the small title at the top takes over.
                    Row(
                        Modifier.graphicsLayer {
                            val gone = if (calm || listState.firstVisibleItemIndex > 0) 0f else (listState.firstVisibleItemScrollOffset / heroThresholdPx).coerceIn(0f, 1f)
                            scaleX = 1f - 0.14f * gone
                            scaleY = scaleX
                            alpha = 1f - gone
                            translationY = heroThresholdPx * 0.1f * gone
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(88.dp).clip(RoundedCornerShape(20.dp))) {
                            AppIconWell(
                                app = app,
                                sizeDp = 88,
                                sharedKey = "$sharedOrigin:${app.id}",
                                isSharedTarget = true,
                                progress = progress,
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                app.name.removeSuffix("*"),
                                style = HandsetType.PageTitle,
                                color = HandsetColors.InkPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { heading() },
                            )
                            Text(
                                app.author.ifBlank { app.category.label },
                                style = HandsetType.Body,
                                color = HandsetColors.InkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val replaces = when {
                                app.isCurated && app.replacesLabel.isNotBlank() && app.replacesLabel != "Legacy Android App" -> app.replacesLabel
                                app.trustTier == TrustTier.VERIFIED_SOURCE && original != null -> original.second.name
                                else -> ""
                            }
                            if (replaces.isNotEmpty()) {
                                Text(
                                    "Replaces $replaces",
                                    style = HandsetType.BodySmall,
                                    color = HandsetColors.InkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (progress is AppInstallProgress.Failed) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp)
                                .clip(RoundedCornerShape(HandsetDimens.WellRadius))
                                .background(HandsetColors.DangerLockedDim)
                                .padding(start = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                progress.reason,
                                style = HandsetType.BodySmall,
                                color = HandsetColors.InkPrimary,
                                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                            )
                            TextButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("Error", progress.reason))
                                    onToast("Error details copied")
                                },
                            ) { Text("Copy", style = HandsetType.BodySmall, color = HandsetColors.InkPrimary) }
                        }
                    }

                    val installed = updateTo == null && progress !is AppInstallProgress.ReadyToInstall && (progress is AppInstallProgress.Installed || isInstalled)
                    InstallButton(
                        label = when {
                            installed -> str.btnOpen
                            progress is AppInstallProgress.ReadyToInstall -> str.btnInstallCached
                            progress is AppInstallProgress.Failed -> str.btnRetry
                            updateTo != null -> "Update to $updateTo"
                            size.isNullOrEmpty() || size == NO_SIZE -> str.installLabel
                            else -> "${str.installLabel} · $size"
                        },
                        progress = progress,
                        onClick = { if (installed) onOpenApp() else onInstall() },
                        onCancel = onCancelDownload,
                        modifier = Modifier.padding(top = 18.dp),
                        open = installed,
                    )
                    if (!installed && onChangeInstallWay != null) {
                        TextButton(onClick = onChangeInstallWay, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)) {
                            Text("Install without Android asking", style = HandsetType.BodySmall, color = HandsetColors.Accent)
                        }
                    }

                    // Every action, labelled and on screen
                    var moreOpen by remember { mutableStateOf(false) }
                    val everyday = 3
                    val actions = buildList {
                        add(TileAction(if (bookmarked) "Saved" else "Save", if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, bookmarked, onClick = onToggleBookmark))
                        add(TileAction(if (inPlan) str.inPlanLabel else str.addToPlan, if (inPlan) Icons.Rounded.Check else Icons.Rounded.Add, inPlan, onClick = onTogglePlan))
                        add(TileAction("Share", Icons.Rounded.Share, onClick = shareApp))
                        if (onToggleVote != null) {
                            add(TileAction(if (votes > 0) "Upvote · $votes" else "Upvote", Icons.Rounded.ThumbUp, voted, onClick = onToggleVote))
                        }
                        add(TileAction("Virus scan", Icons.Rounded.Security, onClick = onOpenVirusTotal))
                        add(TileAction(str.apkInfoLabel, Icons.Rounded.Info, onClick = onOpenInspect))
                        if (hostUrl != null) {
                            add(TileAction(str.sourceLinkLabel, Icons.Rounded.OpenInNew) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(hostUrl)))
                                }.onFailure { onToast("Could not open link") }
                            })
                        }
                        if (onTrackRadar != null) {
                            add(TileAction("Track updates", Icons.Rounded.Radar, onClick = onTrackRadar))
                        }
                        if (onClaim != null) add(TileAction("I made this app", Icons.Rounded.Code, onClick = onClaim))
                        if (isInstalled && app.packageName.isNotBlank()) {
                            if (updateTo != null) add(TileAction(str.btnOpen, Icons.Rounded.OpenInNew, onClick = onOpenApp))
                            add(TileAction(str.btnAppInfo, Icons.Rounded.Settings, onClick = onOpenAppInfo))
                            add(TileAction(str.btnUninstall, Icons.Rounded.DeleteOutline, onClick = onUninstall))
                        }
                    }
                    Box(Modifier.padding(top = 10.dp)) {
                        ActionTileGrid(
                            actions = actions.take(everyday) + TileAction("More", Icons.Rounded.MoreHoriz) { moreOpen = true },
                        )
                        Box(Modifier.align(Alignment.TopEnd)) {
                            ActionMenu(actions.drop(everyday), expanded = moreOpen, onDismiss = { moreOpen = false })
                        }
                    }
                }
            }

            if (updateTo != null && !match.fitsCopy) {
                item("detail_elsewhere") {
                    Text(
                        replaceNote(match),
                        style = HandsetType.BodySmall,
                        color = HandsetColors.InkSecondary,
                        modifier = Modifier.padding(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 14.dp),
                    )
                }
            }

            if (helper != null) {
                item("detail_helper") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 14.dp)
                            .clip(RoundedCornerShape(HandsetDimens.CardRadius))
                            .background(HandsetColors.BgSurface)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            str.helperBody.format(helper.name),
                            style = HandsetType.BodySmall,
                            color = HandsetColors.InkPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        IosAppActionPill(label = str.installLabel.uppercase(), variant = ActionPillVariant.GET, onClick = { onInstallHelper(helper) })
                    }
                }
            }

            item("detail_stats") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 14.dp)
                        .clip(RoundedCornerShape(HandsetDimens.CardRadius))
                        .background(HandsetColors.BgSurface)
                        .height(IntrinsicSize.Min)
                        .padding(vertical = 16.dp),
                ) {
                    val version = updateTo ?: knownVersion(current).ifEmpty { "Latest" }
                    val facts = listOfNotNull(
                        (size ?: "…") to "Size",
                        version to if (isInstalled && !installedVersion.isNullOrBlank() && installedVersion.removePrefix("v") != version) "You have $installedVersion" else "Version",
                        crowd?.average?.let { "${ratingText(it)} ★" to reviewCount(crowd.n) } ?: (app.category.label to "Category"),
                        if (app.stars > 0) shortCount(app.stars) to "GitHub stars" else null,
                    ).take(4)
                    facts.forEachIndexed { at, (value, label) ->
                        if (at > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(HandsetColors.BorderHairline))
                        Column(Modifier.weight(1f).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(value, style = HandsetType.FactValue, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(label, style = HandsetType.TileLabel, color = HandsetColors.InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            if (saving != null) {
                item("detail_savings") {
                    Box(Modifier.padding(top = 10.dp)) { SavingsCard(saving, currency) }
                }
            }

            item("detail_rate") {
                RateCard(app, isInstalled, Modifier.padding(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 10.dp))
            }

            item("detail_devices") {
                OtherDevicesCard(app, onSend, Modifier.padding(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 10.dp))
            }

            if (screenshots.isNotEmpty()) {
                item("detail_preview") {
                    val shotsRowState = rememberLazyListState()
                    ScrollTickEffect(shotsRowState)
                    Column(modifier = Modifier.fillMaxWidth()) {
                        PageHeading(str.detailPreview)
                        LazyRow(
                            state = shotsRowState,
                            contentPadding = PaddingValues(horizontal = HandsetDimens.ScreenPad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(screenshots) { idx, shotUrl ->
                                var stage by remember(shotUrl) { mutableIntStateOf(0) }
                                val proxied = remember(shotUrl) { pictureAt(shotUrl, SHOT_WIDTH, null) }
                                Box(
                                    modifier = Modifier
                                        .reveal()
                                        .size(width = 180.dp, height = 320.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(HandsetColors.BgSurface)
                                        .border(0.5.dp, HandsetColors.BorderHairline, RoundedCornerShape(18.dp))
                                        .clickable {
                                            sounds?.tap()
                                            previewIndex = idx
                                        },
                                ) {
                                    if (stage < 2) {
                                        AsyncImage(
                                            model = if (stage == 0) proxied else shotUrl,
                                            contentDescription = "Screenshot ${idx + 1}",
                                            placeholder = ColorPainter(HandsetColors.BgSurface),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                            onError = { stage = if (stage == 0 && proxied != shotUrl) 1 else 2 },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (fullDescription.isNotBlank()) {
                item("detail_description") {
                    PageHeading("About")
                    Column(Modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad).animateContentSize()) {
                        Text(
                            fullDescription,
                            style = HandsetType.Body,
                            color = HandsetColors.InkPrimary,
                            maxLines = if (descExpanded) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (fullDescription.length > 160) {
                            TextButton(onClick = { descExpanded = !descExpanded }, contentPadding = PaddingValues(0.dp)) {
                                Text(if (descExpanded) "Show less" else "Read more", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                            }
                        }
                    }
                }
            }

            if (app.isCurated && app.tradeoffGain.isNotBlank()) {
                item("detail_why_switch") {
                    PageHeading(str.detailWhySwitch)
                    Column(Modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(app.tradeoffGain, style = HandsetType.Body, color = HandsetColors.InkPrimary)
                        if (app.tradeoffLoss.isNotBlank()) {
                            Text("Note: ${app.tradeoffLoss}", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                        }
                    }
                }
            }

            item("detail_trust") {
                PageHeading("Can you trust it")
                TrustCard(app, Modifier.padding(horizontal = HandsetDimens.ScreenPad))
            }

            item("detail_reviews") { ReviewsSection(app) }

            if (blogs.isNotEmpty()) {
                item("detail_blogs") { Box(Modifier.padding(top = 10.dp)) { AppBlogsBar(app.name, blogs) } }
            }

            // 6. Clean Grouped Information Table
            item("detail_info") {
                PageHeading(str.detailInformation)
                Column(Modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad)) {
                    val versionDisplay = when {
                        isInstalled && !installedVersion.isNullOrBlank() && app.version.isNotBlank() && installedVersion != app.version ->
                            "$installedVersion -> ${app.version}"
                        isInstalled && !installedVersion.isNullOrBlank() ->
                            "${str.installedBadge} ($installedVersion)"
                        else -> app.version.ifBlank { "Latest" }
                    }
                    IosGroupedCard(cornerRadius = 18.dp) {
                        IosGroupedNavigationRow(title = "Version", valueText = versionDisplay, showChevron = false)
                        if (app.packageName.isNotBlank()) {
                            IosGroupedNavigationRow(
                                title = "Package",
                                valueText = app.packageName,
                                showChevron = false,
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("Package", app.packageName))
                                    onToast("Copied package ID")
                                },
                            )
                        }
                        if (app.repoSlug.isNotBlank()) IosGroupedNavigationRow(
                            title = "Project",
                            valueText = app.repoSlug,
                            showChevron = hostUrl != null,
                            onClick = hostUrl?.let { target ->
                                {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                                    }.onFailure { onToast("Could not open $target") }
                                }
                            },
                        )
                        if (app.signingFingerprint.isNotBlank()) {
                            IosGroupedNavigationRow(
                                title = "Signing SHA-256",
                                valueText = app.signingFingerprint.take(12) + "…",
                                showChevron = false,
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("SHA-256", app.signingFingerprint))
                                    onToast("Signing fingerprint copied")
                                },
                            )
                        }
                        if (onChangeSource != null) {
                            IosGroupedNavigationRow(title = "Updates from", valueText = updatesFrom, onClick = onChangeSource)
                        }
                        if (onChoosePatch != null && app.patchChoices.size > 1) {
                            IosGroupedNavigationRow(
                                title = str.patchesBy,
                                valueText = app.patchChoices.firstOrNull { it.key == app.patchKey }?.by.orEmpty(),
                                onClick = onChoosePatch,
                            )
                        }
                        if (loadOlder != null || app.notesUrl.isNotBlank()) {
                            var showNotes by remember(app.id) { mutableStateOf(false) }
                            IosGroupedNavigationRow(title = str.whatChanged, onClick = { showNotes = true })
                            if (showNotes) WhatChangedDialog(current, current.version, loadNotes) { showNotes = false }
                        }
                        if (loadOlder != null) {
                            OlderVersionsRow(app.id, isInstalled, loadOlder, onInstallOlder, onUninstall)
                        }
                        ReportProblemRow(app, progress, onToast)
                        val note = app.permissionsNote.takeIf { it.isNotBlank() && !it.startsWith("Inspect") }
                        IosGroupedNavigationRow(title = "Permissions", showDivider = false, onClick = onOpenInspect)
                        if (note != null) {
                            Text(
                                note,
                                style = HandsetType.BodySmall,
                                color = HandsetColors.InkSecondary,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 13.dp),
                            )
                        }
                    }
                }
            }
        }

        // Progressive top status blur
        IosProgressiveStatusBarBlur(
            hazeState = detailHaze,
            modifier = Modifier.align(Alignment.TopCenter),
            extraHeightBelowStatusBar = 48.dp,
        )

        // Sticky Floating Glass Back Button + Mini Hero Header
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp, start = 16.dp, end = 16.dp)
                .height(44.dp),
        ) {
            IosLiquidGlassCircleButton(
                onClick = onBack,
                size = 40.dp,
                contentDescription = "Back",
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    tint = HandsetColors.InkPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }

            if (showStickyMiniHeader || miniAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .graphicsLayer {
                            alpha = miniAlpha
                            scaleX = miniScale
                            scaleY = miniScale
                        }
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(0.5.dp, HandsetColors.BgElevated, RoundedCornerShape(8.dp))
                        .clickable(enabled = showStickyMiniHeader) {
                            scope.launch { listState.animateScrollToItem(0) }
                        },
                ) {
                    AppIconWell(app = app, sizeDp = 32, progress = null)
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .graphicsLayer {
                            alpha = miniAlpha
                            scaleX = miniScale
                            scaleY = miniScale
                        },
                ) {
                    val stickyInstalled = updateTo == null && progress !is AppInstallProgress.ReadyToInstall &&
                                        (progress is AppInstallProgress.Installed || isInstalled)
                    IosAppActionPill(
                        label = when {
                            progress is AppInstallProgress.Installing -> "..."
                            stickyInstalled -> str.btnOpen
                            progress is AppInstallProgress.ReadyToInstall -> str.btnInstallCached
                            progress is AppInstallProgress.Failed -> str.btnRetry
                            updateTo != null -> str.btnUpdate
                            else -> str.btnGet
                        },
                        variant = if (stickyInstalled) ActionPillVariant.SECONDARY_GRAY else ActionPillVariant.GET,
                        progress = progress,
                        enabled = progress !is AppInstallProgress.Installing,
                        onClick = { if (stickyInstalled) onOpenApp() else onInstall() },
                        onCancel = onCancelDownload,
                    )
                }
            }
        }

        // Screenshot Fullscreen Lightbox
        previewIndex?.let { startIdx ->
            if (screenshots.isNotEmpty()) {
                PreviewLightboxOverlay(
                    screenshots = screenshots,
                    initialIndex = startIdx.coerceIn(0, screenshots.lastIndex),
                    appName = app.name.removeSuffix("*"),
                    onClose = { previewIndex = null },
                )
            }
        }
    }
}

private const val NO_SIZE = "Not given"

/** Names the part of the page under it. */
@Composable
private fun PageHeading(text: String) {
    Text(
        text,
        style = HandsetType.PostTitle,
        color = HandsetColors.InkPrimary,
        modifier = Modifier.padding(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 28.dp, bottom = 12.dp).semantics { heading() },
    )
}

@Composable
private fun PreviewLightboxOverlay(
    screenshots: List<String>,
    initialIndex: Int,
    appName: String,
    onClose: () -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = initialIndex) { screenshots.size }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val url = screenshots[page]
            var stage by remember(url) { mutableIntStateOf(0) }
            val proxied = remember(url) { pictureAt(url, 1080, null) }
            var scale by remember(url) { mutableFloatStateOf(1f) }
            var offset by remember(url) { mutableStateOf(Offset.Zero) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(url) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else scale = 2.2f
                            },
                        )
                    }
                    .pointerInput(url) {
                        awaitEachGesture {
                            while (true) {
                                val event = awaitPointerEvent()
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                if (event.changes.size >= 2 || scale > 1.05f) {
                                    val ns = (scale * zoom).coerceIn(1f, 3.5f)
                                    scale = ns
                                    offset = if (ns > 1.05f) offset + pan else Offset.Zero
                                    event.changes.forEach { it.consume() }
                                }
                                if (event.changes.none { it.pressed }) break
                            }
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 64.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (stage < 2) {
                    AsyncImage(
                        model = if (stage == 0) proxied else url,
                        contentDescription = "$appName preview ${page + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y,
                            ),
                        onError = { stage = if (stage == 0 && proxied != url) 1 else 2 },
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${pagerState.currentPage + 1} of ${screenshots.size} · $appName",
                color = Color.White,
                style = HandsetType.Body,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            IosLiquidGlassCircleButton(
                onClick = onClose,
                size = 36.dp,
                contentDescription = "Close",
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

private fun resolveRepoUrl(app: HandsetAppItem, remoteDetail: AppTierDetail?): String? {
    val official = remoteDetail?.officialSite?.trim().orEmpty()
    return when {
        official.startsWith("https://") -> official
        app.projectUrl.isNotEmpty() -> app.projectUrl
        app.packageName.isNotBlank() -> "https://f-droid.org/packages/${app.packageName}"
        else -> null
    }
}

/** 940, 1.2k, 98k. */
internal fun shortCount(count: Int): String = when {
    count < 1_000 -> "$count"
    count < 10_000 -> "${count / 1_000}.${count % 1_000 / 100}k".replace(".0k", "k")
    else -> "${count / 1_000}k"
}
