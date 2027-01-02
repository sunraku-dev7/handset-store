package app.handset.store.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.repo.ShizukuEntry
import app.handset.store.data.repo.shizukuShelf
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.ShizukuBridge
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.components.AppIconWell
import app.handset.store.ui.components.IosCategoryPillRow
import app.handset.store.ui.components.IosCategoryPillSpec
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.components.pressSink
import app.handset.store.ui.components.reveal
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalHandsetSounds
import app.handset.store.ui.theme.ScrollTickEffect
import kotlinx.coroutines.launch

private const val LIST_URL = "https://github.com/timschneeb/awesome-shizuku"

/** How many apps the Popular row holds. */
private const val POPULAR = 12

/** Every Shizuku app in one list, grouped by category, with chips to narrow it. */
@Composable
fun ShizukuShelfScreen(
    state: HandsetUiState,
    entries: List<ShizukuEntry>,
    hidden: (HandsetAppItem) -> Boolean,
    onOpenInstalls: () -> Unit,
    onOpenDetail: (HandsetAppItem, String) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancelDownload: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf("") }
    val shizuku = state.allApps.find { it.id == "shizuku" }
    val shelves = remember(state.allApps, entries) {
        val others = state.allApps.filter { it.id != "shizuku" && it.summary.contains("Shizuku", ignoreCase = true) }
        shizukuShelf(entries, state.allApps, others)
            .map { (category, apps) -> category to apps.filter { it.id != "shizuku" && !hidden(it) } }
            .filter { it.second.isNotEmpty() }
    }
    val popular = remember(shelves, entries) {
        val byRepo = shelves.flatMap { it.second }.associateBy { it.repoSlug }
        entries.sortedWith(compareByDescending<ShizukuEntry> { it.pick }.thenByDescending { it.stars })
            .mapNotNull { byRepo[it.repo.lowercase()] }
            .filter { it.iconUrl.isNotBlank() }
            .distinctBy { it.id }
            .take(POPULAR)
    }
    val words = query.trim()
    val found = remember(shelves, words) {
        if (words.isEmpty()) {
            emptyList()
        } else {
            shelves.flatMap { it.second }.filter { it.name.contains(words, true) || it.summary.contains(words, true) }
        }
    }
    val open = shelves.find { it.first == chosen }
    BackHandler(enabled = open != null) { chosen = "" }
    val pills = remember(shelves) {
        listOf(IosCategoryPillSpec("", "All", Icons.Rounded.Apps)) +
            shelves.map { IosCategoryPillSpec(it.first, it.first, shizukuIcon(it.first)) }
    }

    val listState = rememberLazyListState()
    val popularState = rememberLazyListState()
    ScrollTickEffect(listState)
    ScrollTickEffect(popularState)
    val scope = rememberCoroutineScope()
    val links = LocalUriHandler.current
    val showStatus = shizuku != null && words.isEmpty()
    // Where the category chips sit in the list.
    val chipsAt = if (showStatus) 2 else 1

    fun LazyListScope.rows(apps: List<HandsetAppItem>) {
        itemsIndexed(apps, key = { _, app -> app.id }) { index, app ->
            CleanAppStoreRow(
                app = app,
                isInstalled = app in state.onPhone,
                progress = state.downloadStates[app.id] ?: AppInstallProgress.Idle,
                origin = "stores",
                modifier = Modifier.reveal(),
                showDivider = index < apps.lastIndex,
                onClick = { onOpenDetail(app, "stores") },
                onInstall = { onInstall(app) },
                onCancel = { onCancelDownload(app.id) },
            )
        }
    }

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = 4.dp, bottom = 128.dp)) {
        if (shizuku != null && showStatus) {
            item("status") {
                ShizukuStatusCard(shizuku, state, onOpenInstalls, onOpenDetail, onInstall, onCancelDownload)
            }
        }
        item("search") {
            StoreSearchPill(
                query = query,
                onQueryChange = { query = it.take(60) },
                hint = "Search ${shelves.sumOf { it.second.size }} Shizuku apps",
                modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp),
            )
        }
        if (words.isNotEmpty()) {
            if (found.isEmpty()) item("none") { NoMatch() }
            rows(found)
        } else {
            // Stays at the top, so another category is one tap from anywhere in the list.
            stickyHeader("chips") {
                IosCategoryPillRow(
                    items = pills,
                    selected = open?.first.orEmpty(),
                    onSelect = { picked ->
                        chosen = picked
                        if (listState.firstVisibleItemIndex >= chipsAt) scope.launch { listState.scrollToItem(chipsAt) }
                    },
                    modifier = Modifier.background(HandsetColors.BgChassis).padding(vertical = 6.dp),
                )
            }
            if (open == null && popular.isNotEmpty()) {
                item("popular") {
                    Column {
                        Text(
                            "Popular",
                            style = HandsetType.CardTitle,
                            color = HandsetColors.InkPrimary,
                            modifier = Modifier.padding(start = HandsetDimens.ScreenPad, top = 14.dp),
                        )
                        LazyRow(
                            state = popularState,
                            contentPadding = PaddingValues(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(popular, key = { it.id }) { app ->
                                PopularTile(app, state.downloadStates[app.id]) { onOpenDetail(app, "popular") }
                            }
                        }
                    }
                }
            }
            (if (open != null) listOf(open) else shelves).forEach { (category, apps) ->
                item("title:$category") { CategoryHeader(category, apps.size) }
                rows(apps)
            }
        }
        item("credit") {
            TextButton(onClick = { links.openUri(LIST_URL) }, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) {
                Text(
                    "List from awesome-shizuku by timschneeb and contributors, CC BY-SA 3.0. Handset has not tested these apps.",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
            }
        }
    }
}

/** Says whether Shizuku is ready, with the next step when it is not. */
@Composable
private fun ShizukuStatusCard(
    shizuku: HandsetAppItem,
    state: HandsetUiState,
    onOpenInstalls: () -> Unit,
    onOpenDetail: (HandsetAppItem, String) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancelDownload: (String) -> Unit,
) {
    var running by remember { mutableStateOf(ShizukuBridge.isAvailable()) }
    // The user starts Shizuku in its own app, so check again on the way back.
    LifecycleResumeEffect(state.installedPackageNames) {
        running = ShizukuBridge.isAvailable()
        onPauseOrDispose {}
    }
    val installed = shizuku.packageName in state.installedPackageNames
    val progress = state.downloadStates[shizuku.id] ?: AppInstallProgress.Idle
    IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
        Row(
            Modifier.fillMaxWidth().clickable { onOpenDetail(shizuku, "stores") }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconWell(app = shizuku, sizeDp = 52, sharedKey = "stores:${shizuku.id}", progress = progress)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(8.dp).clip(CircleShape)
                            .background(if (running) HandsetColors.TrustVerified else HandsetColors.TrustUnofficial),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        when {
                            running -> "Running"
                            installed -> "Not running"
                            else -> "Not installed"
                        },
                        style = HandsetType.CardTitle,
                        color = HandsetColors.InkPrimary,
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    when {
                        running -> "Shizuku is ready for the apps below."
                        installed -> "Open Shizuku and tap Start."
                        else -> "Install Shizuku before any app below."
                    },
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
            }
            StoreActionPill(
                isInstalled = installed,
                progress = progress,
                packageName = shizuku.packageName,
                subtleGetPill = true,
                onInstall = { onInstall(shizuku) },
                onCancel = { onCancelDownload(shizuku.id) },
            )
        }
        IosGroupedNavigationRow(
            title = "Install apps without questions",
            valueText = if (state.useShizuku) "On" else "Set up",
            valueColor = if (state.useShizuku) HandsetColors.TrustVerified else HandsetColors.Accent,
            showDivider = false,
            onClick = onOpenInstalls,
        )
    }
}

@Composable
private fun PopularTile(app: HandsetAppItem, progress: AppInstallProgress?, onClick: () -> Unit) {
    val sounds = LocalHandsetSounds.current
    val source = remember { MutableInteractionSource() }
    Column(
        Modifier.width(76.dp).pressSink(source)
            .clickable(interactionSource = source, indication = null) {
                sounds?.tap()
                onClick()
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIconWell(app = app, sizeDp = 64, sharedKey = "popular:${app.id}", progress = progress)
        Spacer(Modifier.height(8.dp))
        Text(
            app.name,
            style = HandsetType.BodySmall,
            color = HandsetColors.InkPrimary,
            textAlign = TextAlign.Center,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun shizukuIcon(category: String): ImageVector = when (category) {
    "Android Auto" -> Icons.Rounded.DirectionsCar
    "Android TV" -> Icons.Rounded.Tv
    "AI agents" -> Icons.Rounded.SmartToy
    "Audio" -> Icons.Rounded.Headphones
    "Automation" -> Icons.Rounded.Bolt
    "Communication" -> Icons.Rounded.Forum
    "Customization" -> Icons.Rounded.Palette
    "Development utilities" -> Icons.Rounded.Code
    "Device owner (DPM)" -> Icons.Rounded.AdminPanelSettings
    "Display management" -> Icons.Rounded.BrightnessMedium
    "Entertainment" -> Icons.Rounded.Movie
    "File management" -> Icons.Rounded.Folder
    "Games" -> Icons.Rounded.SportsEsports
    "Input methods" -> Icons.Rounded.Keyboard
    "Installer & app stores" -> Icons.Rounded.InstallMobile
    "Network" -> Icons.Rounded.Wifi
    "Patching" -> Icons.Rounded.Build
    "Power management" -> Icons.Rounded.BatteryChargingFull
    "Privacy" -> Icons.Rounded.Lock
    "Productivity" -> Icons.Rounded.WorkOutline
    "Quick settings" -> Icons.Rounded.Tune
    "Shizuku implementations" -> Icons.Rounded.Extension
    "Software management" -> Icons.Rounded.Inventory2
    "Task manager" -> Icons.Rounded.Speed
    "Terminals" -> Icons.Rounded.Terminal
    "Vendor-specific" -> Icons.Rounded.PhoneAndroid
    else -> Icons.Rounded.Apps
}

@Composable
private fun CategoryHeader(category: String, count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 20.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(HandsetColors.SignalOrangeDim),
            contentAlignment = Alignment.Center,
        ) {
            Icon(shizukuIcon(category), contentDescription = null, tint = HandsetColors.Accent, modifier = Modifier.size(18.dp))
        }
        Text(category, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.weight(1f).padding(start = 12.dp))
        Text("$count", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
    }
}

@Composable
private fun NoMatch() {
    Text(
        "No app matches.",
        style = HandsetType.Body,
        color = HandsetColors.InkSecondary,
        modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp),
    )
}
