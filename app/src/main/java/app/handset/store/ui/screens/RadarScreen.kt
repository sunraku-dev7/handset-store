package app.handset.store.ui.screens

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.handset.store.data.local.RadarRepoEntity
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.radar.RadarDiscoveryPreset
import app.handset.store.data.radar.RadarRepository
import app.handset.store.data.repo.FileApp
import app.handset.store.data.repo.ReleaseLink
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.InstalledAppMatch
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.components.ActionMenu
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.ActionTileGrid
import app.handset.store.ui.components.AppIconWell
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.components.IosLiquidSwitch
import app.handset.store.ui.components.IosProgressiveStatusBarBlur
import app.handset.store.ui.components.StorePtrIndicator
import app.handset.store.ui.components.TileAction
import app.handset.store.ui.components.reveal
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalHandsetSounds
import app.handset.store.ui.theme.LocalStrings
import app.handset.store.ui.theme.ScrollTickEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadarScreen(
    state: HandsetUiState,
    discoveryPresets: List<RadarDiscoveryPreset>,
    toAppItem: (RadarRepoEntity) -> HandsetAppItem,
    onAddRepo: (url: String, customName: String, customPkg: String, includePre: Boolean, assetFilter: String?) -> Unit,
    /** What following an address would give, without following it. */
    onLookUp: suspend (url: String, includePre: Boolean, assetFilter: String) -> RadarRepoEntity?,
    onRefreshRadar: () -> Unit,
    onRemoveRepo: (String) -> Unit,
    onRestoreRepo: (RadarRepoEntity) -> Unit,
    onOpenDetail: (HandsetAppItem, String) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onUpdateAll: (List<InstalledAppMatch>) -> Unit,
    onCancelDownload: (String) -> Unit,
    onFindSideloaded: () -> Unit,
    onInstallFile: (android.net.Uri) -> Unit = {},
) {
    val listState = rememberLazyListState()
    ScrollTickEffect(listState)
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onInstallFile(uri)
    }
    var showAddDialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<RadarRepoEntity?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var removed by remember { mutableStateOf<RadarRepoEntity?>(null) }
    LaunchedEffect(removed) {
        if (removed != null) {
            delay(5_000)
            removed = null
        }
    }

    val entries = state.radarEntries
    val searchable = entries.size > SEARCH_FROM
    val shown = remember(entries, searchQuery, searchable) {
        val q = searchQuery.trim()
        if (q.isEmpty() || !searchable) entries
        else entries.filter { it.name.contains(q, true) || it.author.contains(q, true) || it.repoUrl.contains(q, true) }
    }
    val updates = remember(state.installedMatches) { state.installedMatches.filter { it.hasUpdate && !it.isPendingBuild }.associateBy { it.app.id } }
    // What needs a tap comes first, then what is on the phone, then what is only being watched.
    val groups = remember(shown, updates, state.installedPackageNames) {
        val (ready, rest) = shown.partition { it.id in updates }
        val (here, watched) = rest.partition { it.packageName in state.installedPackageNames }
        listOf("Updates" to ready, "Up to date" to here, "Not installed" to watched).filter { it.second.isNotEmpty() }
    }

    val showStatusBlur by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 12 }
    }
    val screenHaze = rememberHazeState()
    val ptrState = rememberPullToRefreshState()

    PullToRefreshBox(
        isRefreshing = state.isRefreshingRadar,
        onRefresh = onRefreshRadar,
        state = ptrState,
        modifier = Modifier
            .fillMaxSize()
            .background(HandsetColors.BgChassis),
        indicator = {
            StorePtrIndicator(
                state = ptrState,
                refreshing = state.isRefreshingRadar,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(screenHaze),
            contentPadding = PaddingValues(bottom = 128.dp),
        ) {
            item("actions") {
                ActionTileGrid(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    actions = listOf(
                        TileAction("Follow an app", Icons.Rounded.Add, active = true) { showAddDialog = true },
                        TileAction("Find my apps", Icons.Rounded.PhoneAndroid, onClick = onFindSideloaded),
                        TileAction("Install a file", Icons.Rounded.FileOpen) { pickFile.launch(arrayOf("*/*")) },
                    ),
                )
            }
            if (entries.isEmpty()) {
                item("empty") { NothingFollowed() }
                item("start") { SectionTitle("Good ones to start with") }
                itemsIndexed(discoveryPresets, key = { _, it -> it.repoUrl }) { at, preset ->
                    PresetRow(preset, Modifier.reveal()) { onAddRepo(preset.repoUrl, preset.name, preset.packageName, false, null) }
                }
            } else {
                item("status") { RadarStatus(entries, state.isRefreshingRadar, onRefreshRadar) }
                if (searchable) item("search") { RadarSearch(searchQuery) { searchQuery = it } }
                if (shown.isEmpty()) {
                    item("none") {
                        Text(
                            "Nothing here matches “${searchQuery.trim()}”.",
                            style = HandsetType.Body,
                            color = HandsetColors.InkSecondary,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        )
                    }
                }
                groups.forEach { (title, inGroup) ->
                    item("title_$title") {
                        val ready = inGroup.mapNotNull { updates[it.id] }
                        SectionTitle("$title · ${inGroup.size}", action = "Update all".takeIf { ready.size > 1 }) { onUpdateAll(ready) }
                    }
                    itemsIndexed(inGroup, key = { _, it -> it.id }, contentType = { _, _ -> "app" }) { at, entry ->
                        RadarRow(
                            entry = entry,
                            app = remember(entry) { toAppItem(entry) },
                            update = updates[entry.id],
                            installed = title != "Not installed",
                            progress = state.downloadStates[entry.id] ?: AppInstallProgress.Idle,
                            onOpenDetail = onOpenDetail,
                            onInstall = onInstall,
                            onCancelDownload = onCancelDownload,
                            onOptions = { editing = entry },
                            onRemove = {
                                removed = entry
                                onRemoveRepo(entry.id)
                            },
                            modifier = Modifier.animateItem().reveal(),
                        )
                    }
                }
            }
            item("own") {
                Text(
                    "Radar adds the apps on your phone that it can update, even when they are not in the store. To find them, it looks up their names on GitHub.",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            }
        }

        if (showStatusBlur) {
            IosProgressiveStatusBarBlur(
                hazeState = screenHaze,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        removed?.let { gone ->
            Row(
                Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 20.dp, bottom = 108.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.BgElevated)
                    .padding(start = 16.dp, end = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Stopped following ${gone.name}",
                    style = HandsetType.Body,
                    color = HandsetColors.InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onRestoreRepo(gone); removed = null }) {
                    Text("Undo", style = HandsetType.Body, color = HandsetColors.Accent)
                }
            }
        }
    }

    if (showAddDialog || editing != null) {
        RadarDialog(editing, onLookUp, onSave = onAddRepo, onClose = { showAddDialog = false; editing = null })
    }
}

// A short list is quicker to read than to search.
private const val SEARCH_FROM = 8

@Composable
private fun SectionTitle(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.weight(1f).semantics { heading() })
        if (action != null) {
            TextButton(onClick = onAction) { Text(action, style = HandsetType.Body, color = HandsetColors.Accent) }
        }
    }
}

@Composable
private fun RadarStatus(entries: List<RadarRepoEntity>, refreshing: Boolean, onRefresh: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val checked = entries.maxOf { it.lastCheckedAt }
        val ago = remember(checked, refreshing) {
            if (System.currentTimeMillis() - checked < DateUtils.MINUTE_IN_MILLIS) "just now"
            else DateUtils.getRelativeTimeSpanString(checked, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
        }
        Text(
            "Following ${entries.size} app${if (entries.size == 1) "" else "s"} · " + if (refreshing) "checking…" else "checked $ago",
            style = HandsetType.BodySmall,
            color = HandsetColors.InkSecondary,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onRefresh, enabled = !refreshing) {
            Icon(Icons.Rounded.Refresh, contentDescription = "Check for updates", tint = if (refreshing) HandsetColors.InkSecondary else HandsetColors.Accent)
        }
    }
}

@Composable
private fun RadarSearch(query: String, onQuery: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .height(48.dp)
            .clip(CircleShape)
            .background(HandsetColors.BgElevated)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = HandsetColors.InkSecondary, modifier = Modifier.size(20.dp))
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            textStyle = HandsetType.Body.copy(color = HandsetColors.InkPrimary),
            cursorBrush = SolidColor(HandsetColors.Accent),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(LocalStrings.current.radarFilterHint, style = HandsetType.Body, color = HandsetColors.InkSecondary)
                    inner()
                }
            },
        )
    }
}

@Composable
private fun NothingFollowed() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Radar, contentDescription = null, tint = HandsetColors.Accent, modifier = Modifier.size(40.dp))
        Text("Never miss an update", style = HandsetType.PostTitle, color = HandsetColors.InkPrimary, textAlign = TextAlign.Center)
        Text(
            "Follow any app from GitHub, GitLab, Codeberg, F-Droid or Google Play, and its new versions show up here.",
            style = HandsetType.Body,
            color = HandsetColors.InkSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PresetRow(preset: RadarDiscoveryPreset, modifier: Modifier, onFollow: () -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FastRemoteIcon(url = "https://github.com/${preset.author}.png?size=160", name = preset.name, iconSize = 48.dp)
        Column(Modifier.weight(1f)) {
            Text(preset.name, style = HandsetType.Body, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(preset.description, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        IosAppActionPill(label = "FOLLOW", variant = ActionPillVariant.SECONDARY_GRAY, onClick = onFollow)
    }
}

@Composable
private fun RadarRow(
    entry: RadarRepoEntity,
    app: HandsetAppItem,
    update: InstalledAppMatch?,
    installed: Boolean,
    progress: AppInstallProgress,
    onOpenDetail: (HandsetAppItem, String) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancelDownload: (String) -> Unit,
    onOptions: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sounds = LocalHandsetSounds.current
    val pages = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .clickable {
                sounds?.tap()
                onOpenDetail(app, "radar")
            }
            .padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconWell(app = app, sizeDp = 48, sharedKey = "radar:${app.id}", progress = progress)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(entry.name, style = HandsetType.Body, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (update != null) {
                Text(
                    versionStep(update.installedVersion, update.latestVersion),
                    style = HandsetType.BodySmall,
                    color = HandsetColors.Accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                listOfNotNull(
                    entry.latestVersion.removePrefix("v").takeIf { it.isNotBlank() && update == null },
                    ReleaseLink.read(entry.repoUrl)?.host?.label ?: RadarRepository.detectKind(entry.repoUrl).label,
                    entry.sizeLabel.takeIf { it.isNotBlank() },
                    "betas too".takeIf { entry.includePreReleases },
                ).joinToString(" · "),
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (update != null && progress !is AppInstallProgress.Installed) {
            IosAppActionPill(
                label = if (progress is AppInstallProgress.Failed) LocalStrings.current.btnRetry else LocalStrings.current.btnUpdate,
                variant = ActionPillVariant.GET,
                progress = progress,
                onClick = { onInstall(app) },
                onCancel = { onCancelDownload(app.id) },
            )
        } else {
            StoreActionPill(
                isInstalled = installed,
                progress = progress,
                packageName = app.packageName,
                subtleGetPill = true,
                onInstall = { onInstall(app) },
                onCancel = { onCancelDownload(app.id) },
            )
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "More for ${entry.name}", tint = HandsetColors.InkSecondary)
            }
            ActionMenu(
                actions = buildList {
                    if (!app.isFromPlay) add(TileAction("Options", Icons.Rounded.Tune, onClick = onOptions))
                    add(TileAction("Open its page", Icons.AutoMirrored.Rounded.OpenInNew) { pages.openUri(entry.repoUrl) })
                    add(TileAction("Stop following", Icons.Rounded.Close, onClick = onRemove))
                },
                expanded = menu,
                onDismiss = { menu = false },
            )
        }
    }
}

private class LookedUp(val entry: RadarRepoEntity?)

/** Adds a project, or changes how [entry] is followed. What it finds shows before anything is saved. */
@Composable
internal fun RadarDialog(
    entry: RadarRepoEntity?,
    onLookUp: suspend (String, Boolean, String) -> RadarRepoEntity?,
    onSave: (String, String, String, Boolean, String?) -> Unit,
    onClose: () -> Unit,
    /** The app on the phone that the address is for. */
    forApp: FileApp? = null,
) {
    val str = LocalStrings.current
    var repoUrl by remember { mutableStateOf(entry?.repoUrl.orEmpty()) }
    var customName by remember { mutableStateOf(entry?.name ?: forApp?.name.orEmpty()) }
    var customPkg by remember { mutableStateOf(entry?.packageName ?: forApp?.packageName.orEmpty()) }
    var includePre by remember { mutableStateOf(entry?.includePreReleases ?: false) }
    var fileHas by remember { mutableStateOf(entry?.assetFilter.orEmpty()) }
    val address = repoUrl.trim()
    val lookedUp by produceState<LookedUp?>(null, address, includePre, fileHas) {
        value = null
        if (RadarRepository.parseSlug(address) == null) return@produceState
        // Not for every letter typed: GitHub answers only so many questions an hour.
        delay(800)
        value = LookedUp(onLookUp(address, includePre, fileHas))
    }

    HandsetAlertDialog(
        onDismissRequest = onClose,
        containerColor = HandsetColors.BgSurface,
        shape = RoundedCornerShape(22.dp),
        title = { Text(entry?.name ?: forApp?.name ?: "Follow an app", color = HandsetColors.InkPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (entry == null) {
                    Text(
                        "Paste its page on GitHub, GitLab, Codeberg, F-Droid or APKMirror.",
                        color = HandsetColors.InkSecondary,
                        style = HandsetType.BodySmall,
                    )
                    RadarField(repoUrl, { repoUrl = it }, "Link, owner/repo or package")
                }
                RadarField(customName, { customName = it }, "Name (optional)")
                RadarField(customPkg, { customPkg = it }, "Package (optional)")
                RadarField(fileHas, { fileHas = it }, FILE_HINT)
                IosGroupedNavigationRow(
                    title = str.radarTrackPreReleases,
                    showChevron = false,
                    showDivider = false,
                    trailing = {
                        IosLiquidSwitch(checked = includePre, onCheckedChange = { includePre = it })
                    },
                )
                if (RadarRepository.parseSlug(address) != null) Found(lookedUp)
            }
        },
        confirmButton = {
            TextButton(
                enabled = address.isNotEmpty(),
                onClick = {
                    onSave(repoUrl, customName, customPkg, includePre, fileHas)
                    onClose()
                },
            ) {
                Text(if (entry == null) "Add" else "Save", color = HandsetColors.Accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) {
                Text("Cancel", color = HandsetColors.InkSecondary)
            }
        },
    )
}

@Composable
private fun Found(lookedUp: LookedUp?) {
    val entry = lookedUp?.entry
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.BgElevated).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            lookedUp == null -> Text(LocalStrings.current.releaseLooking, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
            entry == null || entry.downloadUrl.isBlank() -> Text(
                "No app file found there. You can still follow it and get one when it appears.",
                style = HandsetType.BodySmall,
                color = HandsetColors.InkPrimary,
            )
            else -> {
                FastRemoteIcon(url = entry.iconUrl, name = entry.name, iconSize = 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(entry.name, style = HandsetType.Body, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(entry.latestVersion, entry.sizeLabel).filter { it.isNotBlank() }.joinToString(" · "),
                        style = HandsetType.BodySmall,
                        color = HandsetColors.InkSecondary,
                    )
                    Text(
                        entry.downloadUrl.substringAfterLast('/'),
                        style = HandsetType.TileLabel,
                        color = HandsetColors.InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                }
            }
        }
    }
}

internal const val FILE_HINT = "File name contains (optional)"

@Composable
internal fun RadarField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        textStyle = HandsetType.Body.copy(color = HandsetColors.InkPrimary),
        shape = RoundedCornerShape(HandsetDimens.WellRadius),
        modifier = Modifier.fillMaxWidth(),
    )
}
