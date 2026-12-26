package app.handset.store.ui.screens

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import app.handset.store.ui.components.pressSink
import app.handset.store.ui.components.reveal
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Bookmark
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.handset.store.data.local.CartridgeEntity
import app.handset.store.data.model.AbiChoice
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.LanguageCatalog
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.InstalledAppMatch
import app.handset.store.engine.ShizukuBridge
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.UpdatesLayoutHelper
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.AppIconWell
import app.handset.store.ui.components.HandsetMotion
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.components.IosLiquidGlassCircleButton
import app.handset.store.ui.components.IosLiquidSwitch
import app.handset.store.ui.components.IosProgressiveStatusBarBlur
import app.handset.store.ui.components.IosSectionTitle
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
    onUpdateAll: (List<InstalledAppMatch>) -> Unit,
    onCancelUpdateAll: () -> Unit,
    onCancelDownload: (String) -> Unit,
    onOpenDetail: (HandsetAppItem) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onCleanApks: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onClose: () -> Unit = {},
    initialTab: Int = 0,
) {
    val context = LocalContext.current
    val sounds = LocalHandsetSounds.current
    val str = LocalStrings.current
    val listState = rememberLazyListState()
    ScrollTickEffect(listState)
    var subTab by rememberSaveable { mutableIntStateOf(initialTab) }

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
        state.installedMatches.filter { !it.hasUpdate && !it.isPendingBuild }
    }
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
                            IosLiquidGlassCircleButton(onClick = onClose, size = 38.dp, contentDescription = "Back") {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = HandsetColors.InkPrimary, modifier = Modifier.size(19.dp))
                            }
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
                            IosLiquidGlassCircleButton(
                                onClick = onOpenSettings,
                                size = 38.dp,
                                contentDescription = "Settings",
                            ) {
                                Icon(Icons.Rounded.Settings, contentDescription = null, tint = HandsetColors.AccentBlue, modifier = Modifier.size(19.dp))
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
                        if (selfUpdateMatch != null) {
                            item("pinned_self_update") {
                                val progress = state.downloadStates[selfUpdateMatch.app.id] ?: AppInstallProgress.Idle
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 6.dp)
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color(0xFF0E294D), Color(0xFF171D29)),
                                            ),
                                        )
                                        .border(0.75.dp, HandsetColors.AccentBlue.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                                        .clickable { onOpenDetail(selfUpdateMatch.app) }
                                        .padding(16.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        AppIconWell(app = selfUpdateMatch.app, sizeDp = 52, progress = progress)
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = str.storeUpdateBadge,
                                                color = HandsetColors.AccentBlue,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.5.sp,
                                            )
                                            Text(
                                                text = selfUpdateMatch.app.name.removeSuffix("*"),
                                                color = Color.White,
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                            )
                                            Text(
                                                text = "${selfUpdateMatch.installedVersion} → ${selfUpdateMatch.latestVersion}",
                                                color = Color.White.copy(alpha = 0.80f),
                                                fontSize = 13.sp,
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        IosAppActionPill(
                                            label = str.btnUpdate,
                                            variant = ActionPillVariant.PRIMARY_BLUE,
                                            progress = progress,
                                            onClick = { onInstall(selfUpdateMatch.app) },
                                            onCancel = { onCancelDownload(selfUpdateMatch.app.id) },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                        }

                        if (readyUpdates.isNotEmpty()) {
                            item("ready_hdr") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = str.availableUpdatesTitle,
                                        color = HandsetColors.InkPrimary,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.4).sp,
                                    )
                                    Text(
                                        text = if (state.isUpdatingAll) str.stopUpdates else "${str.updateAll} ($totalReadyCount)",
                                        color = if (state.isUpdatingAll) HandsetColors.DangerLocked else HandsetColors.AccentBlue,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable {
                                            if (state.isUpdatingAll) onCancelUpdateAll()
                                            else onUpdateAll(readyUpdates)
                                        },
                                    )
                                }
                            }
                            updateLedgerRows(
                                matches = otherReadyUpdates,
                                state = state,
                                onOpenDetail = onOpenDetail,
                                onInstall = onInstall,
                                onCancelDownload = onCancelDownload,
                            )
                        } else if (state.installedMatches.isEmpty()) {
                            item("empty_updates") {
                                IosGroupedCard(modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF30D158), modifier = Modifier.size(40.dp))
                                        Spacer(Modifier.height(10.dp))
                                        Text(str.allUpToDateTitle, color = HandsetColors.InkPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = str.allUpToDateSubtitle,
                                            color = HandsetColors.InkSecondary,
                                            fontSize = 14.sp,
                                        )
                                        Spacer(Modifier.height(16.dp))
                                        IosAppActionPill(
                                            label = if (state.isSyncing) str.syncingLabel else str.checkNow,
                                            variant = ActionPillVariant.PRIMARY_BLUE,
                                            onClick = onCheckUpdates,
                                        )
                                    }
                                }
                            }
                        }

                        if (pendingBuilds.isNotEmpty()) {
                            item("pending_hdr") {
                                Spacer(Modifier.height(16.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = str.pendingBuildsTitle,
                                        color = HandsetColors.InkPrimary,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text("${pendingBuilds.size}", color = HandsetColors.InkSecondary, fontSize = 14.sp)
                                }
                            }
                            updateLedgerRows(
                                matches = pendingBuilds,
                                state = state,
                                onOpenDetail = onOpenDetail,
                                onInstall = onInstall,
                                onCancelDownload = onCancelDownload,
                            )
                        }

                        if (upToDateInstalled.isNotEmpty()) {
                            item("uptodate_hdr") {
                                Spacer(Modifier.height(16.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = str.upToDateTitle,
                                        color = HandsetColors.InkPrimary,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text("${upToDateInstalled.size}", color = HandsetColors.InkSecondary, fontSize = 14.sp)
                                }
                            }
                            updateLedgerRows(
                                matches = upToDateInstalled,
                                state = state,
                                onOpenDetail = onOpenDetail,
                                onInstall = onInstall,
                                onCancelDownload = onCancelDownload,
                            )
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
                                val isInstalled = app.packageName in state.installedPackageNames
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
                                    IosAppActionPill(
                                        label = str.removeLabel,
                                        variant = ActionPillVariant.MUTED,
                                        onClick = { onToggleBookmark(app.id) },
                                    )
                                    Spacer(Modifier.width(6.dp))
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

private fun LazyListScope.updateLedgerRows(
    matches: List<InstalledAppMatch>,
    state: HandsetUiState,
    onOpenDetail: (HandsetAppItem) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancelDownload: (String) -> Unit,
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
                .reveal(idx)
                .pressSink(source)
                .clickable(interactionSource = source, indication = LocalIndication.current) {
                    sounds?.tap()
                    onOpenDetail(match.app)
                }
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .drawBehind {
                    if (idx < matches.lastIndex) {
                        drawLine(
                            color = HandsetColors.InkPrimary.copy(alpha = 0.10f),
                            start = Offset(72.dp.toPx(), size.height + 10.dp.toPx()),
                            end = Offset(size.width, size.height + 10.dp.toPx()),
                            strokeWidth = 0.5.dp.toPx(),
                        )
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconWell(app = match.app, sizeDp = 52, sharedKey = "upd_icon:${match.app.id}", progress = progress)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = match.app.name.removeSuffix("*"),
                    color = HandsetColors.InkPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        match.isPendingBuild -> "${match.installedVersion} → Pending build"
                        // An arrow only where there is something newer to move to.
                        !match.hasUpdate -> match.installedVersion
                        else -> "${match.installedVersion} → ${match.latestVersion}"
                    },
                    color = if (match.hasUpdate && !match.isPendingBuild) HandsetColors.AccentBlue else HandsetColors.InkSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            when {
                progress.isActiveDownload -> {
                    StoreActionPill(
                        isInstalled = true,
                        progress = progress,
                        onInstall = { onInstall(match.app) },
                        onCancel = { onCancelDownload(match.app.id) },
                    )
                }
                progress is AppInstallProgress.Installing -> {
                    IosAppActionPill(
                        label = "...",
                        variant = ActionPillVariant.MUTED,
                        progress = progress,
                        enabled = false,
                        onClick = {},
                    )
                }
                progress is AppInstallProgress.ReadyToInstall -> {
                    IosAppActionPill(
                        label = str.btnInstallCached,
                        variant = ActionPillVariant.PRIMARY_BLUE,
                        onClick = { onInstall(match.app) },
                    )
                }
                progress is AppInstallProgress.Failed -> {
                    IosAppActionPill(
                        label = str.btnRetry,
                        variant = ActionPillVariant.PRIMARY_BLUE,
                        onClick = { onInstall(match.app) },
                    )
                }
                match.isPendingBuild -> {
                    val repoTarget = when {
                        match.app.downloadUrl.contains("codeberg.org", true) && match.app.repoSlug.isNotBlank() ->
                            "https://codeberg.org/${match.app.repoSlug}"
                        match.app.downloadUrl.contains("gitlab.com", true) && match.app.repoSlug.isNotBlank() ->
                            "https://gitlab.com/${match.app.repoSlug}"
                        match.app.repoSlug.isNotBlank() -> "https://github.com/${match.app.repoSlug}"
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
                else -> {
                    IosAppActionPill(
                        label = if (match.hasUpdate) str.btnUpdate else "REINSTALL",
                        variant = if (match.hasUpdate) ActionPillVariant.PRIMARY_BLUE else ActionPillVariant.SECONDARY_GRAY,
                        onClick = { onInstall(match.app) },
                    )
                }
            }
        }
    }
}
