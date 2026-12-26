package app.handset.store.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import app.handset.store.ui.theme.LocalHandsetSounds
import app.handset.store.ui.components.IosGroupedCard
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.vector.ImageVector
import app.handset.store.ui.components.HandsetMotion
import app.handset.store.ui.components.LargeScreenHeader
import app.handset.store.ui.components.LocalReducedMotion
import app.handset.store.ui.components.LocalUnderSectionHeader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import app.handset.store.ui.components.IosLiquidGlassCircleButton
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import app.handset.store.ui.theme.ScrollTickEffect
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.engine.AppInstallProgress
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.StoresSection
import app.handset.store.ui.components.IosSegmentedControl
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

/** A main tab with its title, its section tabs and the selected section below. */
@Composable
fun SectionedScreen(
    title: String,
    labels: List<String>,
    icons: List<ImageVector>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    content: @Composable (Int) -> Unit,
) {
    val calm = LocalReducedMotion.current
    val sectionState = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize().background(HandsetColors.BgChassis)) {
        LargeScreenHeader(
            title = title,
            actions = {
                IosLiquidGlassCircleButton(onClick = onOpenSettings, size = 38.dp, contentDescription = "Settings") {
                    Icon(Icons.Rounded.Settings, contentDescription = null, tint = HandsetColors.AccentBlue, modifier = Modifier.size(19.dp))
                }
            },
        )
        IosSegmentedControl(
            options = labels,
            icons = icons,
            selectedIndex = selected,
            onSelect = onSelect,
            modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad),
        )
        Spacer(Modifier.height(8.dp))
        // The status bar inset is already used up, so the screen below must not add it again.
        AnimatedContent(
            targetState = selected,
            modifier = Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars),
            transitionSpec = {
                val side = if (targetState > initialState) 1 else -1
                (slideInHorizontally(HandsetMotion.defaultSpatial(calm)) { side * it / 6 } +
                    fadeIn(HandsetMotion.fastEffects(calm))) togetherWith
                    (slideOutHorizontally(HandsetMotion.defaultSpatial(calm)) { -side * it / 6 } +
                        fadeOut(HandsetMotion.fastEffects(calm)))
            },
            label = "section",
        ) { section ->
            sectionState.SaveableStateProvider(section) {
                CompositionLocalProvider(LocalUnderSectionHeader provides true) { content(section) }
            }
        }
    }
}

/** The apps a store needs before anything else in it works. */
@Composable
internal fun RequiredAppsCard(
    apps: List<HandsetAppItem>,
    title: String,
    note: String,
    origin: String,
    state: HandsetUiState,
    onOpen: (HandsetAppItem) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancelDownload: (String) -> Unit,
) {
    IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
        Column(Modifier.padding(top = 16.dp, bottom = 6.dp)) {
            Text(title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.padding(horizontal = 16.dp))
            Text(note, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
            apps.forEachIndexed { index, app ->
                CleanAppStoreRow(
                    app = app,
                    isInstalled = app.packageName.isNotBlank() && app.packageName in state.installedPackageNames,
                    progress = state.downloadStates[app.id] ?: AppInstallProgress.Idle,
                    origin = origin,
                    horizontalPad = 16.dp,
                    showDivider = index < apps.lastIndex,
                    onClick = { onOpen(app) },
                    onInstall = { onInstall(app) },
                    onCancel = { onCancelDownload(app.id) },
                )
            }
        }
    }
}

/** Catalog apps for the Reseam section of Stores. */
@Composable
fun CatalogShelfScreen(
    state: HandsetUiState,
    onOpenDetail: (HandsetAppItem, String) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancelDownload: (String) -> Unit,
) {
    val (required, apps) = remember(state.allApps) {
        val requiredIds = listOf("reseam-manager", "reseam-gmscore")
        val mine = state.allApps.filter {
            it.repoSlug.startsWith("reseam/") || it.id.endsWith("-reseam")
        }
        requiredIds.mapNotNull { id -> mine.find { it.id == id } } to
            mine.filter { it.id !in requiredIds }.sortedBy { it.name.removeSuffix("*").lowercase() }
    }
    val listState = rememberLazyListState()
    ScrollTickEffect(listState)
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = 4.dp, bottom = 128.dp)) {
        if (required.isNotEmpty()) {
            item("required") {
                RequiredAppsCard(
                    apps = required,
                    title = "Required for Patched Apps",
                    note = "Install both, then patch your apps in Reseam Manager.",
                    origin = "stores",
                    state = state,
                    onOpen = { onOpenDetail(it, "stores") },
                    onInstall = onInstall,
                    onCancelDownload = onCancelDownload,
                )
            }
        }
        if (apps.isNotEmpty()) {
            item("header") {
                Text(
                    "Apps (${apps.size})",
                    style = HandsetType.CardTitle,
                    color = HandsetColors.InkPrimary,
                    modifier = Modifier.padding(start = HandsetDimens.ScreenPad, top = 22.dp, bottom = 6.dp),
                )
            }
        }
        itemsIndexed(apps, key = { _, app -> app.id }) { index, app ->
            CleanAppStoreRow(
                app = app,
                isInstalled = app.packageName.isNotBlank() && app.packageName in state.installedPackageNames,
                progress = state.downloadStates[app.id] ?: AppInstallProgress.Idle,
                origin = "stores",
                showDivider = index < apps.lastIndex,
                onClick = { onOpenDetail(app, "stores") },
                onInstall = { onInstall(app) },
                onCancel = { onCancelDownload(app.id) },
            )
        }
    }
}

/** The rounded search field at the top of a store. */
@Composable
internal fun StoreSearchPill(query: String, onQueryChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val sounds = LocalHandsetSounds.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(CircleShape)
            .background(HandsetColors.InkPrimary.copy(alpha = 0.10f))
            .border(0.5.dp, HandsetColors.InkPrimary.copy(alpha = 0.12f), CircleShape)
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = if (query.isNotEmpty()) HandsetColors.AccentBlue else HandsetColors.InkSecondary,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(9.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = HandsetType.Body.copy(color = HandsetColors.InkPrimary),
            cursorBrush = SolidColor(HandsetColors.AccentBlue),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(hint, style = HandsetType.Body, color = HandsetColors.InkSecondary, maxLines = 1)
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Clear search",
                tint = HandsetColors.InkSecondary,
                modifier = Modifier.size(18.dp).clickable {
                    sounds?.tap()
                    onQueryChange("")
                },
            )
        }
    }
}
