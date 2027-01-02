package app.handset.store.ui.screens

import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.components.TileAction
import app.handset.store.ui.components.OverflowMenu
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import app.handset.store.ui.components.pressSink
import app.handset.store.ui.components.reveal
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Bookmark
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.InstalledAppMatch
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.UpdatesLayoutHelper
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.AppIconWell
import app.handset.store.ui.components.HandsetMotion
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosLiquidGlassCircleButton
import app.handset.store.ui.components.IosProgressiveStatusBarBlur
import app.handset.store.ui.components.IosSegmentedControl
import app.handset.store.ui.components.LargeScreenHeader
import app.handset.store.ui.components.StorePtrIndicator
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalHandsetSounds
import app.handset.store.ui.theme.LocalStrings
import app.handset.store.ui.theme.ScrollTickEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesScreen(
    state: HandsetUiState,
    onCheckUpdates: () -> Unit,
    onSyncCatalog: () -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    loadNotes: suspend (HandsetAppItem) -> String,
    onSkipUpdate: (InstalledAppMatch, Boolean) -> Unit,
    onShowAgain: (InstalledAppMatch) -> Unit,
    onChangeSource: (HandsetAppItem) -> Unit,
    onUpdateAll: (List<InstalledAppMatch>) -> Unit,
    onCancelUpdateAll: () -> Unit,
    onCancelDownload: (String) -> Unit,
    onOpenDetail: (HandsetAppItem) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onCleanApks: () -> Unit,
    onClose: () -> Unit = {},
    initialTab: Int = 0,
) {
    val context = LocalContext.current
    val sounds = LocalHandsetSounds.current
    val str = LocalStrings.current
    val listState = rememberLazyListState()
    ScrollTickEffect(listState)
    var subTab by rememberSaveable { mutableIntStateOf(initialTab) }
    var showCurrent by rememberSaveable { mutableStateOf(false) }
    var showElsewhere by rememberSaveable { mutableStateOf(false) }
    var showSkipped by rememberSaveable { mutableStateOf(false) }

    val (selfUpdateMatch, otherReadyUpdates) = remember(state.installedMatches) {
        UpdatesLayoutHelper.partitionReadyUpdates(state.installedMatches)
    }
    val totalReadyCount = (if (selfUpdateMatch != null) 1 else 0) + otherReadyUpdates.size
    val readyUpdates = remember(selfUpdateMatch, otherReadyUpdates) {
        if (selfUpdateMatch != null) listOf(selfUpdateMatch) + otherReadyUpdates else otherReadyUpdates
    }
    val pendingBuilds = remember(state.installedMatches) {
        state.installedMatches.filter { it.isPendingBuild }
    }
    val upToDateInstalled = remember(state.installedMatches) {
        state.installedMatches.filter { !it.hasUpdate && !it.isPendingBuild && !it.heldBack }
    }
    val skipped = remember(state.installedMatches) { state.installedMatches.filter { it.heldBack } }
    val bookmarkedApps = remember(state.bookmarks, state.appsById) {
        state.bookmarks.mapNotNull { state.appsById[it] }
    }

    val showStatusBlur by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 12 }
    }
    val screenHaze = rememberHazeState()
    val ptrState = rememberPullToRefreshState()

    PullToRefreshBox(
        isRefreshing = state.isSyncing,
        onRefresh = { if (subTab == 0) onCheckUpdates() else onSyncCatalog() },
        state = ptrState,
        modifier = Modifier
            .fillMaxSize()
            .background(HandsetColors.BgChassis),
        indicator = {
            StorePtrIndicator(
                state = ptrState,
                refreshing = state.isSyncing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(screenHaze),
                contentPadding = PaddingValues(bottom = 128.dp),
            ) {
                item("updates_header") {
                    LargeScreenHeader(
                        title = str.tabUpdates,
                        actions = {
                            if (state.leftoverApkCount > 0) {
                                IosLiquidGlassCircleButton(
                                    onClick = onCleanApks,
                                    size = 38.dp,
                                    badgeCount = state.leftoverApkCount,
                                    contentDescription = "Clean APKs",
                                ) {
                                    Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = HandsetColors.InkPrimary, modifier = Modifier.size(18.dp))
                                }
                            }
                            IosLiquidGlassCircleButton(
                                onClick = { if (subTab == 0) onCheckUpdates() else onSyncCatalog() },
                                size = 38.dp,
                                contentDescription = str.checkNow,
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = HandsetColors.InkPrimary, modifier = Modifier.size(19.dp))
                            }
                            IosLiquidGlassCircleButton(onClick = onClose, size = 38.dp, contentDescription = "Back") {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = HandsetColors.InkPrimary, modifier = Modifier.size(19.dp))
                            }
                        },
                    )
                    IosSegmentedControl(
                        options = listOf(
                            "${str.updatesTab} ($totalReadyCount)",
                            "${str.savedTab} (${bookmarkedApps.size})",
                        ),
                        selectedIndex = subTab,
                        icons = listOf(Icons.Rounded.SystemUpdate, Icons.Rounded.Bookmark),
                        onSelect = { subTab = it },
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                }

                when (subTab) {
                    0 -> {
                        if (readyUpdates.isNotEmpty()) {
                            // One tap must not raise a question for every copy from another store.
                            val (easy, asks) = readyUpdates.partition { it.fitsCopy }
                            fun rows(matches: List<InstalledAppMatch>): @Composable () -> Unit = {
                                IosGroupedCard(Modifier.padding(horizontal = HandsetDimens.ScreenPad).animateContentSize(HandsetMotion.defaultSpatial(state.reducedMotion))) {
                                    matches.forEachIndexed { idx, match ->
                                        key(match.app.id) {
                                            UpdateRow(
                                                match = match,
                                                progress = state.downloadStates[match.app.id] ?: AppInstallProgress.Idle,
                                                onOpen = { onOpenDetail(match.app) },
                                                onInstall = { onInstall(match.app) },
                                                onCancel = { onCancelDownload(match.app.id) },
                                            ) { UpdateMenu(match, loadNotes, onSkipUpdate, onChangeSource) }
                                            if (idx < matches.lastIndex) {
                                                Box(Modifier.fillMaxWidth().padding(start = 74.dp).height(0.5.dp).background(HandsetColors.InkPrimary.copy(alpha = 0.10f)))
                                            }
                                        }
                                    }
                                }
                            }
                            if (easy.isNotEmpty()) {
                                item("ready_hdr") {
                                    UpdatesHeading(str.availableUpdatesTitle, easy.size) {
                                        if (state.isUpdatingAll) {
                                            IosAppActionPill(label = str.stopUpdates, variant = ActionPillVariant.SECONDARY_GRAY, onClick = onCancelUpdateAll)
                                        } else if (easy.size > 1) {
                                            IosAppActionPill(label = str.updateAll, variant = ActionPillVariant.PRIMARY, onClick = { onUpdateAll(easy) })
                                        }
                                    }
                                }
                                item("ready") { rows(easy)() }
                            }
                            if (asks.isNotEmpty()) {
                                item("asks_hdr") {
                                    UpdatesHeading("Need your OK", asks.size, "Your copy of these apps was made by someone else than this update. Android may have to remove your copy first, with its data. We always ask you before that.")
                                }
                                item("asks") { rows(asks)() }
                            }
                        } else {
                            item("empty_updates") {
                                IosGroupedCard(modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = HandsetColors.TrustVerified, modifier = Modifier.size(40.dp))
                                        Spacer(Modifier.height(10.dp))
                                        Text(str.allUpToDateTitle, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = str.allUpToDateSubtitle,
                                            style = HandsetType.BodySmall,
                                            color = HandsetColors.InkSecondary,
                                            textAlign = TextAlign.Center,
                                        )
                                        Spacer(Modifier.height(16.dp))
                                        IosAppActionPill(
                                            label = if (state.isSyncing) str.syncingLabel else str.checkNow,
                                            variant = ActionPillVariant.PRIMARY,
                                            onClick = onCheckUpdates,
                                        )
                                    }
                                }
                            }
                        }

                        if (pendingBuilds.isNotEmpty()) {
                            item("pending_hdr") { UpdatesHeading(str.pendingBuildsTitle, pendingBuilds.size) }
                            updateLedgerRows(
                                matches = pendingBuilds,
                                state = state,
                                onOpenDetail = onOpenDetail,
                                onInstall = onInstall,
                                onCancelDownload = onCancelDownload,
                            )
                        }

                        val (elsewhere, current) = upToDateInstalled.partition { it.otherKey || it.updatedBy.isNotEmpty() }
                        if (current.isNotEmpty()) item("uptodate_hdr") { FoldHeading(str.upToDateTitle, current.size, showCurrent) { showCurrent = !showCurrent } }
                        if (showCurrent) {
                            updateLedgerRows(
                                matches = current,
                                state = state,
                                onOpenDetail = onOpenDetail,
                                onInstall = onInstall,
                                onCancelDownload = onCancelDownload,
                            )
                        }

                        if (elsewhere.isNotEmpty()) {
                            item("elsewhere_hdr") {
                                FoldHeading("From somewhere else", elsewhere.size, showElsewhere, "Tap Change to get their updates here.") { showElsewhere = !showElsewhere }
                            }
                        }
                        if (showElsewhere) {
                            updateLedgerRows(
                                matches = elsewhere,
                                state = state,
                                onOpenDetail = onOpenDetail,
                                onInstall = onInstall,
                                onCancelDownload = onCancelDownload,
                                onChangeSource = onChangeSource,
                            )
                        }

                        if (skipped.isNotEmpty()) item("skipped_hdr") { FoldHeading(str.skippedTitle, skipped.size, showSkipped) { showSkipped = !showSkipped } }
                        if (showSkipped) {
                            itemsIndexed(skipped, key = { _, it -> "skip:${it.app.id}" }) { _, match ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AppIconWell(app = match.app, sizeDp = 44)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(match.app.name.removeSuffix("*"), style = HandsetType.Body, color = HandsetColors.InkPrimary, maxLines = 1)
                                        Text("You have ${match.installedVersion}", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, maxLines = 1)
                                    }
                                    IosAppActionPill(label = str.showAgain, variant = ActionPillVariant.MUTED, onClick = { onShowAgain(match) })
                                }
                            }
                        }
                    }

                    else -> {
                        if (bookmarkedApps.isEmpty()) {
                            item("saved_empty") {
                                IosGroupedCard(modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                                    Column(modifier = Modifier.padding(22.dp)) {
                                        Text(str.noSavedAppsTitle, color = HandsetColors.InkPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = str.noSavedAppsSubtitle,
                                            color = HandsetColors.InkSecondary,
                                            fontSize = 14.sp,
                                        )
                                    }
                                }
                            }
                        } else {
                            itemsIndexed(bookmarkedApps, key = { _, it -> "saved:${it.id}" }) { idx, app ->
                                val isInstalled = app in state.onPhone
                                val dl = state.downloadStates[app.id] ?: AppInstallProgress.Idle
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            sounds?.tap()
                                            onOpenDetail(app)
                                        }
                                        .padding(horizontal = 20.dp, vertical = 9.dp)
                                        .drawBehind {
                                            if (idx < bookmarkedApps.lastIndex) {
                                                drawLine(
                                                    color = HandsetColors.InkPrimary.copy(alpha = 0.10f),
                                                    start = Offset(72.dp.toPx(), size.height + 9.dp.toPx()),
                                                    end = Offset(size.width, size.height + 9.dp.toPx()),
                                                    strokeWidth = 0.5.dp.toPx(),
                                                )
                                            }
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AppIconWell(app = app, sizeDp = 54, sharedKey = "upd_icon:${app.id}", progress = dl)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(app.name.removeSuffix("*"), color = HandsetColors.InkPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(humanPayoffSubtitle(app), color = HandsetColors.InkSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    IconButton(onClick = { onToggleBookmark(app.id) }) {
                                        Icon(Icons.Rounded.Bookmark, contentDescription = "${str.removeLabel} ${app.name}", tint = HandsetColors.InkSecondary)
                                    }
                                    StoreActionPill(
                                        isInstalled = isInstalled,
                                        progress = dl,
                                        packageName = app.packageName,
                                        subtleGetPill = true,
                                        onInstall = { onInstall(app) },
                                        onCancel = { onCancelDownload(app.id) },
                                    )
                                }
                            }
                        }
                    }

                }
            }

            if (showStatusBlur) {
                IosProgressiveStatusBarBlur(
                    hazeState = screenHaze,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}

@Composable
private fun UpdatesHeading(title: String, count: Int, about: String = "", action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = HandsetType.PostTitle, color = HandsetColors.InkPrimary, modifier = Modifier.alignByBaseline())
                Text("$count", style = HandsetType.Body, color = HandsetColors.InkSecondary, modifier = Modifier.alignByBaseline())
            }
            action()
        }
        if (about.isNotEmpty()) {
            Text(about, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** A group that stays shut until someone wants it, so the page is about what needs doing. */
@Composable
private fun FoldHeading(title: String, count: Int, open: Boolean, about: String = "", onToggle: () -> Unit) {
    val sounds = LocalHandsetSounds.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clickable(role = Role.Button, onClickLabel = if (open) "Hide" else "Show") {
                sounds?.tap()
                onToggle()
            }
            .heightIn(min = 52.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = HandsetType.PostTitle, color = HandsetColors.InkPrimary, modifier = Modifier.alignByBaseline())
                Text("$count", style = HandsetType.Body, color = HandsetColors.InkSecondary, modifier = Modifier.alignByBaseline())
            }
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = HandsetColors.InkSecondary)
        }
        if (open && about.isNotEmpty()) Text(about, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
    }
}

private fun LazyListScope.updateLedgerRows(
    matches: List<InstalledAppMatch>,
    state: HandsetUiState,
    onOpenDetail: (HandsetAppItem) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancelDownload: (String) -> Unit,
    /** For apps whose copy the store cannot simply install over. */
    onChangeSource: ((HandsetAppItem) -> Unit)? = null,
) {
    itemsIndexed(matches, key = { _, it -> "upd:${it.app.id}" }) { idx, match ->
        val context = LocalContext.current
        val sounds = LocalHandsetSounds.current
        val str = LocalStrings.current
        val progress = state.downloadStates[match.app.id] ?: AppInstallProgress.Idle
        val source = remember { MutableInteractionSource() }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .animateItem(
                    fadeInSpec = null,
                    fadeOutSpec = null,
                    placementSpec = HandsetMotion.defaultSpatial(state.reducedMotion),
                )
                .reveal()
                .pressSink(source, 0.97f)
                .clickable(interactionSource = source, indication = LocalIndication.current) {
                    sounds?.tap()
                    onOpenDetail(match.app)
                }
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .drawBehind {
                    if (idx < matches.lastIndex) {
                        drawLine(
                            color = HandsetColors.InkPrimary.copy(alpha = 0.10f),
                            start = Offset(56.dp.toPx(), size.height + 10.dp.toPx()),
                            end = Offset(size.width, size.height + 10.dp.toPx()),
                            strokeWidth = 0.5.dp.toPx(),
                        )
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconWell(app = match.app, sizeDp = 44, sharedKey = "upd_icon:${match.app.id}", progress = progress)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = match.app.name.removeSuffix("*"),
                    style = HandsetType.Body,
                    color = HandsetColors.InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        match.isPendingBuild -> "${match.installedVersion} → Pending build"
                        match.updatedBy.isNotEmpty() -> "${match.installedVersion} · from ${match.updatedBy}"
                        else -> match.installedVersion
                    },
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            when {
                progress !is AppInstallProgress.Idle && progress !is AppInstallProgress.Installed ->
                    UpdateButton(match, progress, onInstall = { onInstall(match.app) }, onCancel = { onCancelDownload(match.app.id) })
                match.isPendingBuild -> {
                    val repoTarget = when {
                        match.app.projectUrl.isNotEmpty() -> match.app.projectUrl
                        match.app.downloadUrl.startsWith("http") -> match.app.downloadUrl
                        else -> "https://f-droid.org/packages/${match.app.packageName}"
                    }
                    IosAppActionPill(
                        label = str.btnBuilding,
                        variant = ActionPillVariant.MUTED,
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repoTarget)))
                            }
                        },
                    )
                }
                onChangeSource != null -> {
                    IosAppActionPill(label = "CHANGE", variant = ActionPillVariant.SECONDARY_GRAY, onClick = { onChangeSource(match.app) })
                }
                else -> {
                    OverflowMenu(listOf(TileAction("Reinstall", Icons.Rounded.Refresh) { onInstall(match.app) }))
                }
            }
        }
    }
}
