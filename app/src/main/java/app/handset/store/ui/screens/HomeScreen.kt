package app.handset.store.ui.screens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Recommend
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ImportContacts
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.graphicsLayer
import app.handset.store.ui.components.pressSink
import app.handset.store.ui.components.reveal
import app.handset.store.ui.components.LocalReducedMotion
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import app.handset.store.ui.components.SortMenu
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.OnPhone
import app.handset.store.data.model.MorpheCatalog
import app.handset.store.data.model.SearchMatcher
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.model.TrustTier
import app.handset.store.engine.AppInstallProgress
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.AppIconWell
import app.handset.store.ui.components.HandsetMotion
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.IosCategoryPill
import app.handset.store.ui.components.IosCategoryPillSpec
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosLiquidGlassCircleButton
import app.handset.store.ui.components.IosProgressiveStatusBarBlur
import app.handset.store.ui.components.LargeScreenHeader
import androidx.compose.material.icons.rounded.SystemUpdate
import app.handset.store.ui.components.IosSegmentedControl
import app.handset.store.ui.components.LiquidGlassSearchPill
import app.handset.store.ui.components.LocalDockVisible
import app.handset.store.ui.components.LocalLaunchApp
import app.handset.store.ui.components.MorpheTabIcon
import app.handset.store.ui.components.StorePtrIndicator
import app.handset.store.ui.components.TrustBadges
import app.handset.store.ui.components.iconGlow
import app.handset.store.data.repo.ReceiptResult
import app.handset.store.ui.components.ListPlaceholder
import app.handset.store.ui.components.pictureAt
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalAppThemeStyle
import app.handset.store.ui.theme.LocalHandsetSounds
import app.handset.store.ui.theme.LocalStrings
import app.handset.store.ui.theme.ScrollTickEffect
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch

/** The Home tab with the apps for other devices. */
private const val OTHER_DEVICES = 3

/** Every kind of app at once, to pick one from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KindSheet(kinds: List<IosCategoryPillSpec<Any?>>, selected: Any?, onSelect: (Any?) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = HandsetColors.BgSheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text("What are you looking for?", style = HandsetType.PostTitle, color = HandsetColors.InkPrimary, modifier = Modifier.padding(bottom = 14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                kinds.forEach { kind -> IosCategoryPill(kind, kind.value == selected) { onSelect(kind.value) } }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    state: HandsetUiState,
    onOpenDetail: (HandsetAppItem, String) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancelDownload: (String) -> Unit,
    onOpenScan: () -> Unit,
    onRefreshCatalog: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenUpdates: () -> Unit = {},
    onSubmitApp: () -> Unit = {},
    onOpenAnnouncements: () -> Unit = {},
    onFollowLink: (String) -> Unit = {},
    /** What a scan of this phone comes to. Null until it has run. */
    phoneReceipt: ReceiptResult? = null,
    recap: SavedSoFar? = null,
    onDebloat: () -> Unit = {},
    onSend: (HandsetAppItem, Device) -> Unit = { _, _ -> },
    /** A list for another device to open once. */
    openDevice: Device? = null,
    onDeviceOpened: () -> Unit = {},
) {
    val str = LocalStrings.current
    val sounds = LocalHandsetSounds.current
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeFilterId by rememberSaveable { mutableStateOf<String?>(null) }
    var sortMode by rememberSaveable { mutableIntStateOf(0) }
    var isSearchFocused by remember { mutableStateOf(false) }
    var webQuery by rememberSaveable { mutableStateOf<String?>(null) }
    webQuery?.let { asked ->
        WebSearchSheet(asked, onFollow = { webQuery = null; onFollowLink(it) }, onDismiss = { webQuery = null })
    }
    val focusManager = LocalFocusManager.current
    val searchFocusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val mainListState = rememberLazyListState()
    ScrollTickEffect(mainListState)

    var homeTab by rememberSaveable { mutableIntStateOf(0) }
    val platforms = rememberPlatforms(state.storeApps)
    var otherDevice by rememberSaveable { mutableStateOf(Device.TV) }
    LaunchedEffect(openDevice) {
        if (openDevice != null) {
            searchQuery = ""
            otherDevice = openDevice
            homeTab = OTHER_DEVICES
            mainListState.scrollToItem(0)
            onDeviceOpened()
        }
    }
    val onPhoneList = homeTab != OTHER_DEVICES
    val device = if (onPhoneList) Device.PHONE else otherDevice
    var choosingKind by rememberSaveable { mutableStateOf(false) }
    var system by rememberSaveable { mutableStateOf("") }
    val deviceApps = remember(state.storeApps, device, platforms, system) {
        if (device == Device.PHONE) emptyList() else state.storeApps.filter {
            device.shows(it, platforms) && (device != Device.PC || system.isEmpty() || system in platforms.pc[it.id].orEmpty())
        }.distinctBy { it.name.lowercase() }
    }
    val searchHint = if (onPhoneList) "${str.searchPlaceholder} (${state.storeApps.size})" else "Search ${device.label} apps (${deviceApps.size})"
    val otherPicks = remember(deviceApps, searchQuery) { if (searchQuery.isEmpty()) deviceApps.sortedByDescending { it.stars }.take(8) else emptyList() }
    val deviceShown = remember(deviceApps, otherPicks, searchQuery) { deviceGroups((deviceApps - otherPicks.toSet()).filter { SearchMatcher.matches(it, searchQuery.trim()) }) }

    val activeFilter = remember(activeFilterId) {
        when (activeFilterId) {
            "FOSS" -> "FOSS"
            "MORPHE" -> "MORPHE"
            else -> activeFilterId?.let { id -> StoreCategory.entries.firstOrNull { it.name == id } }
        }
    }

    val categoryPills = remember(str.allFilter, str.openSourceFilter, str.morpheFilter) {
        buildList {
            add(IosCategoryPillSpec<Any?>(null, str.allFilter, Icons.Rounded.Apps))
            add(IosCategoryPillSpec<Any?>("FOSS", str.openSourceFilter, Icons.Rounded.Code))
            add(IosCategoryPillSpec<Any?>("MORPHE", str.morpheFilter, MorpheTabIcon))
            StoreCategory.entries.forEach { cat ->
                add(IosCategoryPillSpec<Any?>(cat, cat.label, categoryIconFor(cat)))
            }
        }
    }

    val featuredApps = remember(state.storeApps) {
        val rec = state.storeApps.filter { it.isRecommended && it.trustTier != TrustTier.UNOFFICIAL }
        val diverse = rec.distinctBy { it.category }.take(8)
        (diverse + rec).distinctBy { it.id }.take(8)
            .ifEmpty { state.storeApps.filter { it.isCurated }.take(8) }
    }

    val popularUpgrades = remember(state.storeApps, featuredApps) {
        val featIds = featuredApps.mapTo(HashSet()) { it.id }
        state.storeApps.filter { it.isCurated && it.id !in featIds }.take(6)
            .ifEmpty { state.storeApps.take(6) }
    }

    val devicePicks = remember(state.storeApps, state.onPhone, featuredApps, popularUpgrades) {
        val usedIds = (featuredApps + popularUpgrades).mapTo(HashSet()) { it.id }
        val installedCats = state.storeApps
            .filter { it in state.onPhone }
            .mapTo(HashSet()) { it.category }
        val notInstalledRecs = state.storeApps.filter {
            it.isRecommended && it !in state.onPhone && it.id !in usedIds
        }
        val catMatched = if (installedCats.isNotEmpty()) {
            notInstalledRecs.filter { it.category in installedCats }
        } else {
            emptyList()
        }
        (catMatched + notInstalledRecs).distinctBy { it.id }.take(9)
    }

    val fossShelfApps = remember(state.storeApps) {
        state.storeApps.asSequence().filter {
            it.trustTier != TrustTier.UNOFFICIAL && !MorpheCatalog.isRunnableReleaseBuild(it)
        }.take(12).toList()
    }

    val morpheShelfApps = remember(state.storeApps) {
        state.storeApps.asSequence().filter { MorpheCatalog.isRunnableReleaseBuild(it) }.take(12).toList()
    }

    val filtered = remember(state.storeApps, state.onPhone, activeFilter, searchQuery, sortMode, homeTab) {
        val q = searchQuery.trim()
        val matching = state.storeApps.filter { app ->
            val filterOk = q.isNotEmpty() || when (activeFilter) {
                null -> true
                "FOSS" -> app.trustTier != TrustTier.UNOFFICIAL && !MorpheCatalog.isRunnableReleaseBuild(app)
                "MORPHE" -> MorpheCatalog.isStoreMorpheFilterMatch(app)
                is StoreCategory -> app.category == activeFilter
                else -> true
            }
            val isReseam = app.repoSlug.startsWith("reseam/", true) || app.id.endsWith("-reseam")
            // Home search and directory offer the Morphe builds only; Reseam lives under Stores -> Reseam.
            val queryOk = SearchMatcher.matches(app, q) && !isReseam
            filterOk && queryOk
        }
        val sorted = SearchMatcher.sortApps(matching, sortMode, q, state.onPhone)
        // A search keeps its own relevance order on every tab. So does an order the user picked.
        // Otherwise submitted and other apps lead the directory and Morphe builds follow them.
        when {
            q.isNotEmpty() -> sorted
            homeTab == 2 -> sorted.sortedBy { it.name.lowercase() }
            homeTab == 1 && sortMode != 0 -> sorted
            // Asks once for each app. Asking while sorting took long enough to hold up the first picture.
            else -> (if (homeTab == 0) sorted.sortedWith(compareByDescending<HandsetAppItem> { it.addedAt }.thenByDescending { it.updatedAt }) else sorted)
                .partition { !MorpheCatalog.isStoreMorpheFilterMatch(it) }.let { (others, patched) -> others + patched }
        }
    }


    if (choosingKind) {
        KindSheet(
            kinds = categoryPills,
            selected = activeFilter,
            onSelect = { sel ->
                activeFilterId = when (sel) {
                    is String -> sel
                    is StoreCategory -> sel.name
                    else -> null
                }
                choosingKind = false
            },
            onDismiss = { choosingKind = false },
        )
    }

    val ptrState = rememberPullToRefreshState()
    var isManualRefreshing by remember { mutableStateOf(false) }

    val showStatusBlur by remember(mainListState) {
        derivedStateOf {
            mainListState.firstVisibleItemIndex > 0 || mainListState.firstVisibleItemScrollOffset > 12
        }
    }
    val showPinnedSearch by remember(mainListState, searchQuery, isSearchFocused) {
        derivedStateOf {
            searchQuery.isEmpty() && !isSearchFocused &&
                mainListState.firstVisibleItemIndex > 0 && mainListState.layoutInfo.visibleItemsInfo.none { it.key == "inline_search" }
        }
    }
    val showScrollTop by remember {
        derivedStateOf { mainListState.firstVisibleItemIndex > 4 }
    }

    val homeListBackdrop = rememberLayerBackdrop()
    val screenHaze = rememberHazeState()

    PullToRefreshBox(
        isRefreshing = isManualRefreshing,
        onRefresh = {
            isManualRefreshing = true
            onRefreshCatalog()
            scope.launch {
                kotlinx.coroutines.delay(900)
                isManualRefreshing = false
            }
        },
        state = ptrState,
        modifier = Modifier
            .fillMaxSize()
            .background(HandsetColors.BgChassis),
        indicator = {
            StorePtrIndicator(
                state = ptrState,
                refreshing = isManualRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val useGlassBlur = LocalAppThemeStyle.current.usesGlassBlur
            LazyColumn(
                state = mainListState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (useGlassBlur) {
                            Modifier.hazeSource(screenHaze).layerBackdrop(homeListBackdrop)
                        } else {
                            Modifier
                        },
                    ),
                contentPadding = PaddingValues(bottom = 128.dp),
            ) {
                // 1. Single Apple-Store Style Header
                item("header") {
                    LargeScreenHeader(
                        title = "Home",
                        actions = {
                            IosAppActionPill(
                                label = "Submit app",
                                variant = ActionPillVariant.PRIMARY,
                                onClick = onSubmitApp,
                            )
                            IosLiquidGlassCircleButton(
                                onClick = onOpenAnnouncements,
                                size = 38.dp,
                                contentDescription = if (state.unreadAnnouncements > 0) "Announcements, new" else "Announcements",
                            ) {
                                Box {
                                    Icon(
                                        imageVector = Icons.Rounded.Notifications,
                                        contentDescription = null,
                                        tint = HandsetColors.Accent,
                                        modifier = Modifier.size(19.dp),
                                    )
                                    if (state.unreadAnnouncements > 0) {
                                        Box(
                                            Modifier.align(Alignment.TopEnd).size(10.dp)
                                                .clip(CircleShape).background(HandsetColors.DangerLocked)
                                                .border(1.5.dp, HandsetColors.BgElevated, CircleShape),
                                        )
                                    }
                                }
                            }
                            IosLiquidGlassCircleButton(
                                onClick = onOpenSettings,
                                size = 38.dp,
                                contentDescription = "Settings",
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = null,
                                    tint = HandsetColors.Accent,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        },
                    )
                }

                item("inline_search") {
                    Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(CircleShape)
                                .background(HandsetColors.BgElevated)
                                .border(0.5.dp, HandsetColors.BorderHairline, CircleShape)
                                .padding(horizontal = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = if (isSearchFocused || searchQuery.isNotEmpty()) HandsetColors.Accent else HandsetColors.InkSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                            Spacer(Modifier.width(9.dp))
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = HandsetType.Body.copy(fontSize = 15.sp, color = HandsetColors.InkPrimary),
                                cursorBrush = SolidColor(HandsetColors.Accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(searchFocusRequester)
                                    .onFocusChanged { isSearchFocused = it.isFocused },
                                decorationBox = { inner ->
                                    Box(contentAlignment = Alignment.CenterStart) {
                                        if (searchQuery.isEmpty()) {
                                            Text(
                                                text = searchHint,
                                                fontSize = 15.sp,
                                                color = HandsetColors.InkSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        inner()
                                    }
                                },
                            )
                            if (searchQuery.isNotEmpty()) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear",
                                    tint = HandsetColors.InkSecondary,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable {
                                            sounds?.tap()
                                            searchQuery = ""
                                            focusManager.clearFocus()
                                        },
                                )
                            }
                        }
                            val updateCount = state.installedMatches.count { it.hasUpdate && !it.isPendingBuild }
                            IosLiquidGlassCircleButton(
                                onClick = onOpenUpdates,
                                modifier = Modifier.padding(start = 10.dp),
                                size = 48.dp,
                                badgeCount = updateCount,
                                contentDescription = if (updateCount > 0) "${str.tabUpdates}, $updateCount available" else str.tabUpdates,
                            ) {
                                Icon(
                                    Icons.Rounded.SystemUpdate,
                                    contentDescription = null,
                                    tint = HandsetColors.Accent,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                // A search wants its results near the top, so the cards make room for them.
                if (searchQuery.isEmpty() && onPhoneList) {
                    item("moment") {
                        HomeCards(
                            apps = state.storeApps,
                            onPhone = state.onPhone,
                            receipt = phoneReceipt,
                            recap = recap,
                            currency = state.currency,
                            onOpenScan = onOpenScan,
                            onOpenApp = { onOpenDetail(it, CARD_ORIGIN) },
                            onDebloat = onDebloat,
                            onDevices = { homeTab = OTHER_DEVICES },
                            onUpdates = onOpenUpdates,
                            onSubmit = onSubmitApp,
                            modifier = Modifier.reveal().padding(bottom = 6.dp),
                        )
                    }
                }

                item("home_tabs") {
                    IosSegmentedControl(
                        options = listOf("New", "For you", "A–Z", "TV & PC"),
                        icons = listOf(Icons.Rounded.NewReleases, Icons.Rounded.Recommend, Icons.Rounded.SortByAlpha, Icons.Rounded.Tv),
                        selectedIndex = homeTab,
                        highlighted = OTHER_DEVICES,
                        onSelect = { homeTab = it },
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                }

                if (!onPhoneList) {
                    item("device_switch") {
                        DeviceSwitch(device, onSelect = { otherDevice = it }, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
                    }
                    if (searchQuery.isEmpty()) {
                        item("device_banner") { DeviceBanner(device, otherPicks, deviceApps.size, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp)) }
                        if (device == Device.PC) {
                            item("device_system") { SystemPicker(system, { system = it }, Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
                        }
                        if (otherPicks.isNotEmpty()) {
                            item("device_picks_title") {
                                Text(
                                    "Most popular",
                                    style = HandsetType.PostTitle,
                                    color = HandsetColors.InkPrimary,
                                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
                                )
                            }
                            item("device_picks") { DevicePicks(otherPicks, onOpen = { onOpenDetail(it, "device") }, onSend = { onSend(it, device) }) }
                        }
                    }
                    if (deviceShown.isEmpty() && otherPicks.isEmpty() && state.storeApps.isNotEmpty()) {
                        item("device_none") {
                            Text(
                                if (searchQuery.isEmpty()) "Nothing here yet." else "No ${device.label} app matches.",
                                style = HandsetType.Body,
                                color = HandsetColors.InkSecondary,
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                    }
                    deviceShown.forEach { (title, apps) ->
                        item("device_title:$title") {
                            Text(
                                title,
                                style = HandsetType.PostTitle,
                                color = HandsetColors.InkPrimary,
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
                            )
                        }
                        items(apps, key = { "device:${it.id}" }, contentType = { "device_row" }) { app ->
                            DeviceRow(app, device, platforms, onOpen = { onOpenDetail(app, "device") }, onSend = { onSend(app, device) })
                        }
                    }
                    return@LazyColumn
                }

                // 4. Spotlight Hero Pager + Grouped Popular + 3-Row Shelves (when not actively filtering)
                if (homeTab == 1 && searchQuery.isEmpty() && activeFilter == null) {
                    if (state.storeApps.isEmpty()) {
                        item("loading_skel") {
                            ListPlaceholder()
                        }
                    } else {
                        if (featuredApps.isNotEmpty()) {
                            item("hero_carousel") {
                                StoreSpotlightCarousel(
                                    modifier = Modifier.reveal(),
                                    apps = featuredApps,
                                    onPhone = state.onPhone,
                                    downloadStates = state.downloadStates,
                                    onOpenDetail = { onOpenDetail(it, "hero") },
                                    onInstall = onInstall,
                                    onCancel = onCancelDownload,
                                )
                                Spacer(Modifier.height(22.dp))
                            }
                        }

                        if (popularUpgrades.isNotEmpty()) {
                            item("popular_card") {
                                StoreGroupedSpotlightList(
                                    eyebrow = str.curatedBundlesTitle.uppercase(),
                                    title = str.popularUpgradesTitle,
                                    apps = popularUpgrades,
                                    onPhone = state.onPhone,
                                    downloadStates = state.downloadStates,
                                    onOpenDetail = { onOpenDetail(it, "pop") },
                                    onInstall = onInstall,
                                    onCancel = onCancelDownload,
                                )
                                Spacer(Modifier.height(22.dp))
                            }
                        }

                        if (devicePicks.size >= 3) {
                            item("device_picks_shelf") {
                                StoreThreeRowShelfSection(
                                    title = str.pickedForYouTitle,
                                    origin = "picks",
                                    apps = devicePicks,
                                    onPhone = state.onPhone,
                                    downloadStates = state.downloadStates,
                                    onOpenDetail = { onOpenDetail(it, "picks") },
                                    onInstall = onInstall,
                                    onCancel = onCancelDownload,
                                )
                                Spacer(Modifier.height(22.dp))
                            }
                        }

                        if (fossShelfApps.size >= 3) {
                            item("foss_shelf") {
                                StoreThreeRowShelfSection(
                                    title = str.openSourceEssentialsTitle,
                                    origin = "foss",
                                    apps = fossShelfApps,
                                    onPhone = state.onPhone,
                                    downloadStates = state.downloadStates,
                                    onOpenDetail = { onOpenDetail(it, "foss") },
                                    onInstall = onInstall,
                                    onCancel = onCancelDownload,
                                )
                                Spacer(Modifier.height(22.dp))
                            }
                        }

                        if (morpheShelfApps.size >= 3) {
                            item("morphe_shelf") {
                                StoreThreeRowShelfSection(
                                    title = str.patchedBuildsTitle,
                                    origin = "patched",
                                    apps = morpheShelfApps,
                                    onPhone = state.onPhone,
                                    downloadStates = state.downloadStates,
                                    onOpenDetail = { onOpenDetail(it, "patched") },
                                    onInstall = onInstall,
                                    onCancel = onCancelDownload,
                                )
                                Spacer(Modifier.height(22.dp))
                            }
                        }
                    }
                }

                // 5. Full Catalog Directory
                item("directory_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when (activeFilter) {
                                    "FOSS" -> str.openSourceFilter
                                    "MORPHE" -> str.morpheFilter
                                    is StoreCategory -> activeFilter.label
                                    else -> str.directoryTitle
                                },
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp,
                                color = HandsetColors.InkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${filtered.size} ${str.resultsLabel}",
                                fontSize = 13.sp,
                                color = HandsetColors.InkSecondary,
                            )
                        }
                        IosAppActionPill(
                            label = "Filter",
                            variant = if (activeFilter == null) ActionPillVariant.SECONDARY_GRAY else ActionPillVariant.PRIMARY,
                            onClick = { choosingKind = true },
                        )
                        // New and A–Z set their own order, so the menu only shows where it applies.
                        if (homeTab == 1 || searchQuery.isNotBlank()) {
                            Spacer(Modifier.width(12.dp))
                            SortMenu(sortMode = sortMode, onSelect = { sortMode = it })
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                if (filtered.isEmpty() && state.storeApps.isNotEmpty()) {
                    item("empty_search") {
                        IosGroupedCard(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("No Matching Apps", color = HandsetColors.InkPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Try another search query or reset filters.",
                                    color = HandsetColors.InkSecondary,
                                    fontSize = 14.sp,
                                )
                                Spacer(Modifier.height(14.dp))
                                IosAppActionPill(
                                    label = "Clear Filters",
                                    variant = ActionPillVariant.SECONDARY_GRAY,
                                    onClick = {
                                        searchQuery = ""
                                        activeFilterId = null
                                    },
                                )
                                Spacer(Modifier.height(8.dp))
                                IosAppActionPill(
                                    label = "Submit an app",
                                    variant = ActionPillVariant.SECONDARY_GRAY,
                                    onClick = onSubmitApp,
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(filtered, key = { _, it -> "dir:${it.id}" }, contentType = { _, _ -> "dir_row" }) { idx, app ->
                        val isInstalled = app in state.onPhone
                        val dl = state.downloadStates[app.id] ?: AppInstallProgress.Idle
                        CleanAppStoreRow(
                            modifier = Modifier.reveal(),
                            app = app,
                            isInstalled = isInstalled,
                            progress = dl,
                            showDivider = idx < filtered.lastIndex,
                            onClick = { onOpenDetail(app, "dir") },
                            onInstall = { onInstall(app) },
                            onCancel = { onCancelDownload(app.id) },
                        )
                    }
                }
                if (searchQuery.trim().length >= 2) {
                    item("search_web") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                            IosAppActionPill(
                                label = str.searchWeb,
                                variant = ActionPillVariant.SECONDARY_GRAY,
                                onClick = {
                                    focusManager.clearFocus()
                                    webQuery = searchQuery.trim()
                                },
                            )
                        }
                    }
                }
            }

            // Progressive status-bar blur
            if (showStatusBlur) {
                IosProgressiveStatusBarBlur(
                    hazeState = screenHaze,
                    modifier = Modifier.align(Alignment.TopCenter),
                    extraHeightBelowStatusBar = if (showPinnedSearch) 64.dp else 40.dp,
                )
            }

            // Sticky Floating Liquid Glass Search Pill when scrolled down
            AnimatedVisibility(
                visible = showPinnedSearch,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp),
            ) {
                LiquidGlassSearchPill(
                    placeholder = searchHint,
                    backdrop = homeListBackdrop,
                    onClick = {
                        scope.launch {
                            // The search field comes right after the title.
                            mainListState.animateScrollToItem(1)
                            runCatching { searchFocusRequester.requestFocus() }
                        }
                    },
                )
            }

            // Floating Scroll-to-Top pill
            val dockVisible = LocalDockVisible.current
            val fabBottom by animateDpAsState(
                targetValue = if (dockVisible) 98.dp else 22.dp,
                animationSpec = HandsetMotion.defaultSpatial(state.reducedMotion),
                label = "scrollTopFab",
            )
            AnimatedVisibility(
                visible = showScrollTop,
                enter = scaleIn(HandsetMotion.fastSpatial(state.reducedMotion)) + fadeIn(),
                exit = scaleOut(HandsetMotion.fastSpatial(state.reducedMotion)) + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = fabBottom),
            ) {
                IosLiquidGlassCircleButton(
                    onClick = {
                        scope.launch {
                            if (mainListState.firstVisibleItemIndex > 15) mainListState.scrollToItem(5)
                            mainListState.animateScrollToItem(0)
                        }
                    },
                    size = 40.dp,
                    contentDescription = "Scroll to top",
                ) {
                    Text("↑", color = HandsetColors.InkPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StoreSpotlightCarousel(
    apps: List<HandsetAppItem>,
    onPhone: OnPhone,
    downloadStates: Map<String, AppInstallProgress>,
    onOpenDetail: (HandsetAppItem) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val pageW = (maxWidth - 40.dp) * 0.92f
        val pagerState = rememberPagerState(pageCount = { apps.size })
        HorizontalPager(
            state = pagerState,
            pageSize = PageSize.Fixed(pageW),
            contentPadding = PaddingValues(horizontal = 20.dp),
            pageSpacing = 12.dp,
            key = { apps[it].id },
            modifier = Modifier.fillMaxWidth(),
        ) { idx ->
            val app = apps[idx]
            val isInstalled = app in onPhone
            val dl = downloadStates[app.id] ?: AppInstallProgress.Idle
            val shotUrl = app.screenshots.firstOrNull()

            val calm = LocalReducedMotion.current
            val away = { if (calm) 0f else ((pagerState.currentPage - idx) + pagerState.currentPageOffsetFraction).coerceIn(-1f, 1f) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(296.dp)
                    .graphicsLayer {
                        val distance = kotlin.math.abs(away())
                        scaleX = 1f - 0.08f * distance
                        scaleY = 1f - 0.08f * distance
                        alpha = 1f - 0.35f * distance
                    }
                    .clip(RoundedCornerShape(20.dp))
                    .background(HandsetColors.SpotlightBase)
                    .iconGlow(app.iconUrl, strength = 2f)
                    .clickable { onOpenDetail(app) },
            ) {
                // Visual backdrop: screenshot blend if available, else radial tinted studio gradient + crisp app icon
                Box(
                    modifier = Modifier
                        .fillMaxSize(),
                ) {
                    if (!shotUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(pictureAt(shotUrl, 600, 420))
                                .build(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alpha = 0.50f,
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                scaleX = 1.18f
                                scaleY = 1.18f
                                translationX = away() * size.width * 0.08f
                            },
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 34.dp),
                        ) {
                            AppIconWell(app = app, sizeDp = 96)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.00f to Color.Transparent,
                                    0.38f to Color.Transparent,
                                    0.72f to HandsetColors.SpotlightBase.copy(alpha = 0.78f),
                                    1.00f to HandsetColors.SpotlightBase,
                                ),
                            ),
                    )
                }

                // Flush Top-Start ribbon matching TodayScreen cards
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(bottomEnd = 12.dp))
                        .background(Color.Black.copy(alpha = 0.42f))
                        .padding(horizontal = 13.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = if (app.trustTier == TrustTier.UNOFFICIAL) "COMMUNITY PICK" else "SPOTLIGHT · ${app.category.label.uppercase()}",
                        color = Color.White,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp,
                        maxLines = 1,
                    )
                }

                // Editorial headline + bottom 64.dp frosted footer strip
                Column(modifier = Modifier.fillMaxSize()) {
                    Spacer(Modifier.weight(1f))
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            text = if (app.isCurated && app.replacesLabel.isNotBlank() && app.replacesLabel != "Legacy Android App") {
                                "REPLACE ${app.replacesLabel.uppercase()}"
                            } else {
                                app.category.label.uppercase()
                            },
                            color = Color.White.copy(alpha = 0.74f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.5.sp,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = app.name.removeSuffix("*"),
                            color = Color.White,
                            fontSize = 24.sp,
                            lineHeight = 28.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = humanPayoffSubtitle(app),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .background(Color.Black.copy(alpha = 0.36f))
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIconWell(app = app, sizeDp = 42, sharedKey = "hero:${app.id}", progress = dl)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.name.removeSuffix("*"),
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = app.category.label,
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        IosAppActionPill(
                            label = pillLabelFor(isInstalled, dl),
                            variant = ActionPillVariant.HERO_TRANSLUCENT,
                            progress = dl,
                            enabled = !isInstalled && dl !is AppInstallProgress.Installing,
                            onClick = { onInstall(app) },
                            onCancel = { onCancel(app.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreGroupedSpotlightList(
    eyebrow: String,
    title: String,
    apps: List<HandsetAppItem>,
    onPhone: OnPhone,
    downloadStates: Map<String, AppInstallProgress>,
    onOpenDetail: (HandsetAppItem) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancel: (String) -> Unit,
) {
    IosGroupedCard(modifier = Modifier.padding(horizontal = 20.dp)) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = eyebrow,
                color = HandsetColors.InkSecondary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.4.sp,
                maxLines = 1,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = title,
                color = HandsetColors.InkPrimary,
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                maxLines = 1,
            )
            Spacer(Modifier.height(12.dp))
            apps.forEachIndexed { idx, app ->
                val isInstalled = app in onPhone
                val dl = downloadStates[app.id] ?: AppInstallProgress.Idle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenDetail(app) }
                        .padding(vertical = 8.dp)
                        .drawBehind {
                            if (idx < apps.lastIndex) {
                                val startX = 62.dp.toPx()
                                drawLine(
                                    color = HandsetColors.InkPrimary.copy(alpha = 0.10f),
                                    start = Offset(startX, size.height + 8.dp.toPx()),
                                    end = Offset(size.width, size.height + 8.dp.toPx()),
                                    strokeWidth = 0.5.dp.toPx(),
                                )
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIconWell(app = app, sizeDp = 50, sharedKey = "pop:${app.id}", progress = dl)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = app.name.removeSuffix("*"),
                            color = HandsetColors.InkPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = humanPayoffSubtitle(app),
                            color = HandsetColors.InkSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TrustBadges(app, Modifier.padding(top = 3.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    StoreActionPill(
                        isInstalled = isInstalled,
                        progress = dl,
                        packageName = app.packageName,
                        subtleGetPill = true,
                        onInstall = { onInstall(app) },
                        onCancel = { onCancel(app.id) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StoreThreeRowShelfSection(
    title: String,
    origin: String,
    apps: List<HandsetAppItem>,
    onPhone: OnPhone,
    downloadStates: Map<String, AppInstallProgress>,
    onOpenDetail: (HandsetAppItem) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onCancel: (String) -> Unit,
) {
    val columns = remember(apps) { apps.chunked(3) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            color = HandsetColors.InkPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
            modifier = Modifier.padding(horizontal = 20.dp),
            maxLines = 1,
        )
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val pagerState = rememberPagerState(pageCount = { columns.size })
            val pageW = maxWidth * 0.88f
            HorizontalPager(
                state = pagerState,
                pageSize = PageSize.Fixed(pageW),
                contentPadding = PaddingValues(horizontal = 20.dp),
                pageSpacing = 12.dp,
                key = { columns[it].first().id },
                modifier = Modifier.fillMaxWidth(),
            ) { pageIndex ->
                val colApps = columns[pageIndex]
                Column(modifier = Modifier.fillMaxWidth()) {
                    colApps.forEachIndexed { rowIdx, app ->
                        val isInstalled = app in onPhone
                        val dl = downloadStates[app.id] ?: AppInstallProgress.Idle
                        CleanAppStoreRow(
                            app = app,
                            isInstalled = isInstalled,
                            progress = dl,
                            origin = origin,
                            showDivider = rowIdx < colApps.lastIndex,
                            horizontalPad = 0.dp,
                            onClick = { onOpenDetail(app) },
                            onInstall = { onInstall(app) },
                            onCancel = { onCancel(app.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CleanAppStoreRow(
    app: HandsetAppItem,
    isInstalled: Boolean,
    progress: AppInstallProgress,
    showDivider: Boolean,
    horizontalPad: androidx.compose.ui.unit.Dp = 20.dp,
    /** Must match the origin passed to openDetail, or the icon does not animate across. */
    origin: String = "dir",
    onClick: () -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sounds = LocalHandsetSounds.current
    val source = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressSink(source, 0.97f)
            .clickable(interactionSource = source, indication = LocalIndication.current) {
                sounds?.tap()
                onClick()
            }
            .padding(horizontal = horizontalPad, vertical = 9.dp)
            .drawBehind {
                if (showDivider) {
                    val startX = 72.dp.toPx()
                    drawLine(
                        color = HandsetColors.InkPrimary.copy(alpha = 0.10f),
                        start = Offset(startX, size.height + 9.dp.toPx()),
                        end = Offset(size.width, size.height + 9.dp.toPx()),
                        strokeWidth = 0.5.dp.toPx(),
                    )
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconWell(app = app, sizeDp = 58, sharedKey = "$origin:${app.id}", progress = progress)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.name.removeSuffix("*"),
                        color = HandsetColors.InkPrimary,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = humanPayoffSubtitle(app),
                        color = HandsetColors.InkSecondary,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(12.dp))
                StoreActionPill(
                    isInstalled = isInstalled,
                    progress = progress,
                    packageName = app.packageName,
                    subtleGetPill = true,
                    onInstall = onInstall,
                    onCancel = onCancel,
                )
            }
            TrustBadges(app, Modifier.padding(top = 4.dp))
        }
    }
}

internal fun categoryIconFor(cat: StoreCategory): ImageVector = when (cat) {
    StoreCategory.UTILITY -> Icons.Rounded.Handyman
    StoreCategory.MEDIA -> Icons.Rounded.PlayCircle
    StoreCategory.PRODUCTIVITY -> Icons.Rounded.WorkOutline
    StoreCategory.MUSIC -> Icons.Rounded.MusicNote
    StoreCategory.PRIVACY -> Icons.Rounded.Lock
    StoreCategory.SOCIAL -> Icons.Rounded.Groups
    StoreCategory.BROWSERS -> Icons.Rounded.Language
    StoreCategory.CUSTOMIZATION -> Icons.Rounded.Palette
    StoreCategory.DEVELOPMENT -> Icons.Rounded.Code
    StoreCategory.EDUCATION -> Icons.Rounded.School
    StoreCategory.HEALTH -> Icons.Rounded.FavoriteBorder
    StoreCategory.READING -> Icons.Rounded.ImportContacts
    StoreCategory.ANIME -> Icons.Rounded.LiveTv
    StoreCategory.MANGA -> Icons.Rounded.AutoStories
}

@Composable
private fun pillLabelFor(isInstalled: Boolean, progress: AppInstallProgress): String {
    val str = LocalStrings.current
    return when {
        progress is AppInstallProgress.Installing -> "..."
        progress is AppInstallProgress.Installed || isInstalled -> str.btnOpen
        progress is AppInstallProgress.Failed -> "RETRY"
        else -> str.btnGet
    }
}

/**
 * Single-line summary shown in list rows.
 */
fun humanPayoffSubtitle(app: HandsetAppItem): String {
    val raw = app.summary.replace(Regex("\\s+"), " ").trim()
    if (raw.isNotEmpty() && !raw.equals("Community Android release.", ignoreCase = true)) {
        return raw
    }
    return "${app.category.label} · Open Android release"
}

/**
 * Row action button rendering the capsule GET/OPEN pill and circular download ring.
 */
@Composable
fun StoreActionPill(
    isInstalled: Boolean,
    progress: AppInstallProgress,
    packageName: String = "",
    subtleGetPill: Boolean = false,
    @Suppress("UNUSED_PARAMETER") compact: Boolean = false,
    doneStyleWhenInstalled: Boolean = false,
    onOpen: (() -> Unit)? = null,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
) {
    val str = LocalStrings.current
    val launchApp = LocalLaunchApp.current
    val effectivelyInstalled = progress is AppInstallProgress.Installed || isInstalled
    val canOpen = onOpen != null || packageName.isNotBlank()
    val (label, variant, enabled) = when {
        progress is AppInstallProgress.Installing -> Triple("...", ActionPillVariant.MUTED, false)
        progress is AppInstallProgress.ReadyToInstall -> Triple(str.btnInstallCached, ActionPillVariant.GET, true)
        effectivelyInstalled -> Triple(
            if (doneStyleWhenInstalled) str.btnDone else str.btnOpen,
            if (doneStyleWhenInstalled) ActionPillVariant.DONE_GREEN else ActionPillVariant.SECONDARY_GRAY,
            canOpen,
        )
        progress is AppInstallProgress.Failed -> Triple(str.btnRetry, ActionPillVariant.GET, true)
        subtleGetPill -> Triple(str.btnGet, ActionPillVariant.GET_SOFT, true)
        else -> Triple(str.btnGet, ActionPillVariant.GET, true)
    }

    IosAppActionPill(
        label = label,
        variant = variant,
        progress = progress,
        enabled = enabled,
        onClick = {
            if (effectivelyInstalled && progress !is AppInstallProgress.ReadyToInstall) {
                if (onOpen != null) onOpen() else if (packageName.isNotBlank()) launchApp(packageName)
            } else {
                onInstall()
            }
        },
        onCancel = onCancel,
    )
}
