package app.handset.store.ui.screens

import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import app.handset.store.ui.components.pressSink
import app.handset.store.ui.components.reveal
import app.handset.store.ui.components.HandsetAlertDialog
import androidx.compose.material.icons.rounded.DownloadDone
import app.handset.store.ui.components.OverflowMenu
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.MorpheCatalog
import app.handset.store.data.model.SearchMatcher
import app.handset.store.data.model.StoreCategory
import app.handset.store.engine.AppInstallProgress
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Source
import app.handset.store.ui.components.ActionTileGrid
import app.handset.store.ui.components.SortMenu
import app.handset.store.ui.components.TileAction
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.AppIconWell
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.IosCategoryPillRow
import app.handset.store.ui.components.IosCategoryPillSpec
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosLiquidGlassCircleButton
import app.handset.store.ui.components.IosProgressiveStatusBarBlur
import app.handset.store.ui.components.LargeScreenHeader
import app.handset.store.ui.components.StorePtrIndicator
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalHandsetSounds
import app.handset.store.ui.theme.LocalStrings
import app.handset.store.ui.theme.ScrollTickEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private enum class MorpheFilterGroup(val label: String) {
    ALL("All"),
    MEDIA("Media & Music"),
    SOCIAL("Social"),
    PRODUCTIVITY("Productivity"),
    CUSTOMIZATION("Customization"),
    UTILITY("Utility"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MorpheScreen(
    state: HandsetUiState,
    onOpenDetail: (HandsetAppItem) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancelDownload: (String) -> Unit,
    onSyncRepo: () -> Unit,
    onChangeRepoSlug: (String) -> Unit,
    onDownloadAllMissing: (List<HandsetAppItem>) -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val sounds = LocalHandsetSounds.current
    val str = LocalStrings.current
    val listState = rememberLazyListState()
    ScrollTickEffect(listState)
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeFilter by rememberSaveable { mutableStateOf(MorpheFilterGroup.ALL) }
    var sortMode by rememberSaveable { mutableIntStateOf(0) }
    var installedOnly by rememberSaveable { mutableStateOf(false) }
    var editingRepo by rememberSaveable { mutableStateOf(false) }

    val coreApps = remember(state.allApps) {
        state.allApps.filter { it.id in MorpheCatalog.CORE_COMPANION_IDS }
    }

    val allMorpheBuilds = remember(state.allApps) {
        state.allApps.filter { MorpheCatalog.isRunnableReleaseBuild(it) }
            .sortedWith(
                compareByDescending<HandsetAppItem> { it.isRecommended }
                    .thenBy { it.name.removeSuffix("*").lowercase() },
            )
    }

    val totalMorpheCount = coreApps.size + allMorpheBuilds.size
    val showCoreCard = coreApps.isNotEmpty() && searchQuery.isBlank() && activeFilter == MorpheFilterGroup.ALL && !installedOnly

    val displayedBuilds = remember(
        allMorpheBuilds,
        coreApps,
        state.installedPackageNames,
        searchQuery,
        activeFilter,
        sortMode,
        installedOnly,
        showCoreCard,
    ) {
        val q = searchQuery.trim()
        val pool = if (showCoreCard) allMorpheBuilds else coreApps + allMorpheBuilds
        val matched = pool.filter { app ->
            val catOk = when (activeFilter) {
                MorpheFilterGroup.ALL -> true
                MorpheFilterGroup.MEDIA -> app.category == StoreCategory.MEDIA || app.category == StoreCategory.MUSIC
                MorpheFilterGroup.SOCIAL -> app.category == StoreCategory.SOCIAL
                MorpheFilterGroup.PRODUCTIVITY -> app.category == StoreCategory.PRODUCTIVITY || app.category == StoreCategory.EDUCATION || app.category == StoreCategory.READING
                MorpheFilterGroup.CUSTOMIZATION -> app.category == StoreCategory.CUSTOMIZATION
                MorpheFilterGroup.UTILITY -> app.category == StoreCategory.UTILITY || app.category == StoreCategory.PRIVACY || app.category == StoreCategory.HEALTH || app.category == StoreCategory.DEVELOPMENT ||
                    app.category == StoreCategory.BROWSERS
            }
            val installedOk = !installedOnly || (app.packageName.isNotBlank() && app.packageName in state.installedPackageNames)
            (q.isNotEmpty() || catOk) && installedOk && SearchMatcher.matches(app, q)
        }
        SearchMatcher.sortApps(matched, sortMode, q, state.installedPackageNames)
    }

    val pills = remember(str) {
        listOf(
            IosCategoryPillSpec(MorpheFilterGroup.ALL, str.allFilter, Icons.Rounded.Apps),
            IosCategoryPillSpec(MorpheFilterGroup.MEDIA, "Media", Icons.Rounded.PlayCircle),
            IosCategoryPillSpec(MorpheFilterGroup.SOCIAL, "Social", Icons.Rounded.Groups),
            IosCategoryPillSpec(MorpheFilterGroup.PRODUCTIVITY, "Productivity", Icons.Rounded.WorkOutline),
            IosCategoryPillSpec(MorpheFilterGroup.CUSTOMIZATION, "Custom", Icons.Rounded.Palette),
            IosCategoryPillSpec(MorpheFilterGroup.UTILITY, "Utility", Icons.Rounded.Handyman),
        )
    }

    val showStatusBlur by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 12 }
    }
    val screenHaze = rememberHazeState()
    val ptrState = rememberPullToRefreshState()

    if (editingRepo) {
        var slug by remember { mutableStateOf(state.morpheRepoSlug) }
        HandsetAlertDialog(
            onDismissRequest = { editingRepo = false },
            containerColor = HandsetColors.BgSurface,
            title = { Text("Build source", style = HandsetType.CardTitle) },
            text = {
                BasicTextField(
                    value = slug,
                    onValueChange = { slug = it },
                    singleLine = true,
                    textStyle = HandsetType.MonoData.copy(color = HandsetColors.InkPrimary),
                    cursorBrush = SolidColor(HandsetColors.AccentBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(HandsetColors.BgElevated)
                        .padding(14.dp),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    editingRepo = false
                    onChangeRepoSlug(slug)
                }) { Text("Use") }
            },
            dismissButton = { TextButton(onClick = { editingRepo = false }) { Text("Cancel") } },
        )
    }

    PullToRefreshBox(
        isRefreshing = state.isSyncingMorphe,
        onRefresh = onSyncRepo,
        state = ptrState,
        modifier = Modifier
            .fillMaxSize()
            .background(HandsetColors.BgChassis),
        indicator = {
            StorePtrIndicator(
                state = ptrState,
                refreshing = state.isSyncingMorphe,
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
                item("morphe_search") {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                        StoreSearchPill(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            hint = "${str.morpheSearchHint} ($totalMorpheCount)",
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }

                item("morphe_pills") {
                    IosCategoryPillRow(
                        items = pills,
                        selected = activeFilter,
                        onSelect = { activeFilter = it },
                    )
                    Spacer(Modifier.height(16.dp))
                }

                if (showCoreCard) {
                    item("morphe_core") {
                        RequiredAppsCard(
                            apps = coreApps.take(2),
                            title = str.morpheCompanionHeading,
                            // The sync line only matters when no release could be checked.
                            note = state.morpheSyncStatus.takeIf { state.morpheLiveAssetCount == 0 && it.isNotBlank() }
                                ?: "Install these before any patched app.",
                            origin = "morphe",
                            state = state,
                            onOpen = onOpenDetail,
                            onInstall = onInstall,
                            onCancelDownload = onCancelDownload,
                        )
                        Spacer(Modifier.height(22.dp))
                    }
                }

                item("morphe_section_hdr") {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                modifier = Modifier.weight(1f),
                                text = "${if (searchQuery.isNotBlank()) str.morpheMatchingTitle else str.morpheReleasesTitle} (${displayedBuilds.size})",
                                color = HandsetColors.InkPrimary,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp,
                            )
                            SortMenu(sortMode = sortMode, onSelect = { sortMode = it })
                            Spacer(Modifier.width(8.dp))
                            val missing = displayedBuilds.filter {
                                it.packageName.isBlank() || it.packageName !in state.installedPackageNames
                            }
                            OverflowMenu(
                                buildList {
                                    if (missing.isNotEmpty()) {
                                        add(TileAction("Get all (${missing.size})", Icons.Rounded.Download) { onDownloadAllMissing(missing) })
                                    }
                                    add(TileAction(str.morpheInstalledOnly, Icons.Rounded.DownloadDone, active = installedOnly) { installedOnly = !installedOnly })
                                    add(TileAction("Build source", Icons.Rounded.Source) { editingRepo = true })
                                    add(TileAction("Refresh", Icons.Rounded.Refresh, onClick = onSyncRepo))
                                },
                            )
                        }
                    }
                }

                itemsIndexed(
                    items = displayedBuilds,
                    key = { _, it -> "mrp:${it.id}" },
                    contentType = { _, _ -> "morphe_row" },
                ) { idx, app ->
                    val isInstalled = app.packageName.isNotBlank() && app.packageName in state.installedPackageNames
                    val dl = state.downloadStates[app.id] ?: AppInstallProgress.Idle
                    val subtitle = remember(app.id, app.summary, app.replacesLabel) {
                        if (app.replacesLabel.isNotBlank() && app.replacesLabel != "Legacy Android App") {
                            "Replaces ${app.replacesLabel}"
                        } else {
                            humanPayoffSubtitle(app)
                        }
                    }

                    val source = remember { MutableInteractionSource() }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .reveal(idx)
                            .pressSink(source)
                            .clickable(interactionSource = source, indication = LocalIndication.current) {
                                sounds?.tap()
                                onOpenDetail(app)
                            }
                            .padding(horizontal = 20.dp, vertical = 9.dp)
                            .drawBehind {
                                if (idx < displayedBuilds.lastIndex) {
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
                        AppIconWell(app = app, sizeDp = 58, sharedKey = "morphe:${app.id}", progress = dl)
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.name.removeSuffix("*"),
                                color = HandsetColors.InkPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                color = HandsetColors.InkSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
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

            if (showStatusBlur) {
                IosProgressiveStatusBarBlur(
                    hazeState = screenHaze,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}
