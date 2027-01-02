package app.handset.store.ui.screens

import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.RoundedCornerShape
import app.handset.store.data.remote.nextLevel
import app.handset.store.data.remote.Profile
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import app.handset.store.ui.components.WideButton
import androidx.compose.material.icons.rounded.Campaign
import app.handset.store.engine.ShizukuBridge
import app.handset.store.engine.LinkSetup
import androidx.compose.material.icons.rounded.Wifi
import app.handset.store.HandsetApp
import app.handset.store.SwapActivity
import android.content.Context
import androidx.compose.material.icons.rounded.Link
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.handset.store.ui.components.IosLiquidSwitch
import app.handset.store.ui.theme.LocalStrings
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.rounded.ChevronRight
import app.handset.store.ui.components.IosGroupedNavigationRow
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.handset.store.data.cards.ShareCard
import app.handset.store.data.cards.ShareCards
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.remote.HandsetApi
import app.handset.store.ui.AccountUiState
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosSectionTitle
import app.handset.store.ui.components.LargeScreenHeader
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

internal fun shareText(context: android.content.Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Share"))
}

internal enum class ProfilePage { HOME, BLOGS, APPS, VOTES, CARDS, LINKS, ACCOUNT, EDIT, CREDITS, REWARDS, DEVELOPER, NO_WAIT, INSTALLS }

/** Who you are, then a short list. Blogs, apps and votes each open on their own page. */
@Composable
internal fun ProfileScreen(
    state: HandsetUiState,
    onOpenUpdates: () -> Unit,
    onOpenSettings: () -> Unit,
    unreadMessages: Int,
    onOpenMessages: () -> Unit,
    onOpenDetail: (HandsetAppItem, String) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onInstallAll: (List<HandsetAppItem>) -> Unit,
    onCancelDownload: (String) -> Unit,
    onChooseInstallWay: (String) -> Unit,
    onTogglePatches: () -> Unit,
    onJoinCredits: () -> Unit,
    /** The page the guide is talking about, open for as long as it does. */
    guidePage: ProfilePage? = null,
    /** A page to open once, which then stays until it is closed. */
    openPage: ProfilePage? = null,
    onPageOpened: () -> Unit = {},
    onCardLinkHandled: () -> Unit = {},
    recap: SavedSoFar? = null,
    account: AccountViewModel = viewModel(),
) {
    val str = LocalStrings.current
    val context = LocalContext.current
    // Read again after a visit to the phone's own settings.
    val visit by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val linksOpenHere = remember(visit) { LinkSetup.sites(context)?.first()?.on }
    val waiting by remember { (context.applicationContext as HandsetApp).wifi.waiting }.collectAsStateWithLifecycle(emptyList())
    val ui by account.state.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(ProfilePage.HOME) }
    var editing by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { account.visitCommunity() }
    var openedByGuide by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(guidePage) {
        if (guidePage != null) page = guidePage else if (openedByGuide) page = ProfilePage.HOME
        openedByGuide = guidePage != null
    }

    LaunchedEffect(openPage) {
        if (openPage != null) {
            page = openPage
            onPageOpened()
        }
    }

    LaunchedEffect(state.pendingCardId) {
        if (state.pendingCardId.isNotBlank()) {
            account.openCardById(state.pendingCardId)
            onCardLinkHandled()
        }
    }

    val profile = ui.profile.takeIf { ui.signedIn }
    val mine = profile?.posts.orEmpty()
    val saved = state.allApps.filter { it.id in state.bookmarks }
    val suggested = ui.mine.submitted
    val voted = state.allApps.filter { it.id in ui.votes }
    val votedRequests = ui.mine.voted
    val updates = state.installedMatches.count { it.hasUpdate && !it.isPendingBuild }
    // A zero says nothing, so only real counts show.
    fun count(number: Int) = if (number > 0) "$number" else null

    fun open(next: ProfilePage) {
        account.say("")
        page = next
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 128.dp)) {
        item("header") { LargeScreenHeader(title = "Profile") }
        // The apps come after the settings, so this does not flash up for someone who has it on.
        if (!state.useShizuku && !state.useRoot && state.allApps.isNotEmpty()) {
            item("no_wait") { SkipWaitCard { open(ProfilePage.NO_WAIT) } }
        }
        item("who") {
            val ink = HandsetColors.cardInk(HandsetColors.CardScreen)
            IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(HandsetColors.cardFill(HandsetColors.CardScreen))
                        .clickable(enabled = HandsetApi.configured, onClickLabel = "Account") { open(ProfilePage.ACCOUNT) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Avatar(profile?.avatar.orEmpty(), 60.dp, profile?.level.orEmpty())
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            when {
                                ui.signedIn -> profile?.displayName.orEmpty().ifBlank { ui.username }
                                HandsetApi.configured -> "Sign in"
                                else -> "Your Handset"
                            },
                            style = HandsetType.CardTitle,
                            color = ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            when {
                                ui.signedIn -> "@${ui.username}"
                                HandsetApi.configured -> "Write blogs, comment and collect points"
                                else -> "Everything stays on this phone"
                            },
                            style = HandsetType.BodySmall,
                            color = ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (HandsetApi.configured) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = ink)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (HandsetApi.configured) {
            item("rewards") {
                RewardsCard(profile.takeIf { ui.signedIn }, onClick = { open(ProfilePage.REWARDS) })
                Spacer(Modifier.height(16.dp))
            }
        }
        item("credits") {
            IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
                if ((profile?.projects ?: 0) > 0) {
                    IosGroupedNavigationRow(
                        title = "Developer panel",
                        icon = Icons.Rounded.Code,
                        iconBg = HandsetColors.TileTeal,
                        onClick = { open(ProfilePage.DEVELOPER) },
                    )
                }
                IosGroupedNavigationRow(
                    title = HALL_OF_CREDITS,
                    icon = Icons.Rounded.EmojiEvents,
                    iconBg = HandsetColors.TileOrange,
                    showDivider = false,
                    onClick = { open(ProfilePage.CREDITS) },
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        item("messages") {
            IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
                IosGroupedNavigationRow(
                    title = DEVS_MESSAGES,
                    valueText = count(unreadMessages)?.let { "$it new" },
                    valueColor = HandsetColors.Accent,
                    icon = Icons.Rounded.Campaign,
                    iconBg = HandsetColors.TileRed,
                    showDivider = false,
                    onClick = onOpenMessages,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        item("yours") {
            IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
                if (ui.signedIn) {
                    IosGroupedNavigationRow(
                        title = "My blogs",
                        valueText = count(mine.size),
                        icon = Icons.Rounded.Article,
                        iconBg = HandsetColors.TileTeal,
                        onClick = { open(ProfilePage.BLOGS) },
                    )
                }
                IosGroupedNavigationRow(
                    title = "My apps",
                    valueText = count(saved.size + suggested.size),
                    icon = Icons.Rounded.Apps,
                    iconBg = HandsetColors.TileBlue,
                    onClick = { open(ProfilePage.APPS) },
                )
                IosGroupedNavigationRow(
                    title = "My votes",
                    valueText = count(voted.size + votedRequests.size),
                    icon = Icons.Rounded.ThumbUp,
                    iconBg = HandsetColors.TileGreen,
                    onClick = { open(ProfilePage.VOTES) },
                )
                IosGroupedNavigationRow(
                    title = "Share cards",
                    valueText = count(ui.localCards.size),
                    icon = Icons.Rounded.Style,
                    iconBg = HandsetColors.TileNavy,
                    showDivider = false,
                    onClick = { open(ProfilePage.CARDS) },
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        item("app") {
            IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
                IosGroupedNavigationRow(
                    title = "Updates",
                    valueText = count(updates),
                    icon = Icons.Rounded.SystemUpdate,
                    iconBg = HandsetColors.TileGreen,
                    onClick = onOpenUpdates,
                )
                if (waiting.isNotEmpty()) {
                    IosGroupedNavigationRow(
                        title = str.wifiTitle,
                        valueText = "${waiting.size}",
                        icon = Icons.Rounded.Wifi,
                        iconBg = HandsetColors.TileTeal,
                        onClick = { context.startActivity(SwapActivity.waiting(context)) },
                    )
                }
                IosGroupedNavigationRow(
                    title = HOW_APPS_INSTALL,
                    valueText = installWayLabel(state),
                    icon = Icons.Rounded.InstallMobile,
                    iconBg = HandsetColors.TileOrange,
                    onClick = { open(ProfilePage.INSTALLS) },
                )
                IosGroupedNavigationRow(
                    title = str.linksAndSharing,
                    valueText = str.setUpLabel.takeIf { linksOpenHere == false },
                    valueColor = HandsetColors.Accent,
                    icon = Icons.Rounded.Link,
                    iconBg = HandsetColors.TileBlue,
                    onClick = { open(ProfilePage.LINKS) },
                )
                IosGroupedNavigationRow(
                    title = "Settings and backup",
                    icon = Icons.Rounded.Settings,
                    iconBg = HandsetColors.TileGrey,
                    showDivider = false,
                    onClick = onOpenSettings,
                )
            }
        }
    }

    // An app page draws under dialogs, so these step aside while one is open and come back after.
    if (state.detailApp != null) return
    val openApp = { app: HandsetAppItem -> onOpenDetail(app, "profile") }
    val back = { page = ProfilePage.HOME }

    when (page) {
        ProfilePage.CARDS -> CardsPage(state, ui, account, onNew = { editing = true }, onClose = back)
        ProfilePage.LINKS -> LinksPage(state, onTogglePatches, back)
        ProfilePage.ACCOUNT -> AccountPage(ui, account, onEdit = { page = ProfilePage.EDIT }, onClose = back)
        ProfilePage.EDIT -> EditProfilePage(ui, account, onClose = { page = ProfilePage.ACCOUNT })
        ProfilePage.BLOGS -> MyBlogsPage(state.allApps, ui, account, onClose = back)
        ProfilePage.APPS -> MyAppsPage(saved, suggested, state.allApps, ui, account, openApp, account::withdraw, back)
        ProfilePage.VOTES -> MyVotesPage(voted, votedRequests, ui.requests, state.allApps, openApp, back)
        ProfilePage.CREDITS -> HallOfCreditsPage(
            onJoin = {
                back()
                onJoinCredits()
            },
            onClose = back,
        )
        ProfilePage.REWARDS -> RewardsPage(ui, account, recap, onClose = back)
        ProfilePage.DEVELOPER -> DevPanelPage(account, onClose = back)
        ProfilePage.NO_WAIT -> SkipWaitPage(state, onInstall, onChooseInstallWay, onClose = back)
        ProfilePage.INSTALLS -> InstallWayPage(state, onInstall, openApp, onChooseInstallWay, back)
        ProfilePage.HOME -> Unit
    }
    if (editing) {
        ShareCardEditor(
            state = state,
            onSave = {
                account.saveCard(it)
                editing = false
            },
            onClose = { editing = false },
        )
    }
    ui.openCard?.let { card ->
        ShareCardViewer(
            card = card,
            state = state,
            onSave = { account.saveCard(card) },
            onInstall = onInstall,
            onOpenDetail = onOpenDetail,
            onInstallAll = onInstallAll,
            onCancelDownload = onCancelDownload,
            onClose = { account.showCard(null) },
        )
    }
}

/** The way to points and what they bring, with how far the next level is. */
@Composable
private fun RewardsCard(profile: Profile?, onClick: () -> Unit) {
    val ink = HandsetColors.cardInk(HandsetColors.CardFresh)
    IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(HandsetColors.cardFill(HandsetColors.CardFresh))
                .clickable(onClick = onClick)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(HandsetColors.cardWell(ink)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MilitaryTech, contentDescription = null, tint = ink, modifier = Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Rewards", style = HandsetType.CardTitle, color = ink)
                val next = profile?.let { nextLevel(it.points) }
                Text(
                    when {
                        profile == null -> "Review and suggest apps to unlock a gold icon and more"
                        next == null -> "${profile.level} · ${profile.points} points"
                        else -> "${profile.level.ifBlank { "Member" }} · ${next.first - profile.points} points to ${next.second}"
                    },
                    style = HandsetType.BodySmall,
                    color = ink,
                )
                if (next != null) Meter(profile.points.toFloat() / next.first, Modifier.padding(top = 6.dp), ink, HandsetColors.cardWell(ink))
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = ink)
        }
    }
}

/** The choices that change how Handset works outside its own pages. */
@Composable
private fun LinksPage(
    state: HandsetUiState,
    onTogglePatches: () -> Unit,
    onClose: () -> Unit,
) {
    val str = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val visit by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var changes by remember { mutableIntStateOf(0) }
    var showHow by rememberSaveable { mutableStateOf(false) }
    if (showHow) ShareHowPage { showHow = false }
    val sites = remember(visit, changes) { LinkSetup.sites(context) }
    val canDoAll = sites != null && sites.any { !it.on } && (state.useRoot || remember(visit) { ShizukuBridge.isAvailable() })
    FullScreenDialog(onClose) {
        DialogHeader(str.linksAndSharing, onClose)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 8.dp, bottom = 24.dp),
        ) {
            item("share") {
                PageSection("Share to Handset", "Tap Share, then pick Handset from the list of apps.")
                IosGroupedCard {
                    ShareWay(Icons.Rounded.Language, HandsetColors.TileBlue, "From a blog or website", "You get a list of every app on the page. Tick the ones you want.")
                    ShareWay(Icons.Rounded.ShoppingBag, HandsetColors.TileGreen, "From the Play Store", "You see free apps to use instead, or get that app right here.")
                }
                WideButton("Show me how", onClick = { showHow = true }, modifier = Modifier.padding(top = 10.dp, bottom = 24.dp))
            }
            if (sites != null) {
                item("links") {
                    PageSection("Open app links here", "Tap a link to an app anywhere and install it from a small card.")
                    IosGroupedCard {
                        sites.forEachIndexed { at, site ->
                            IosGroupedNavigationRow(
                                title = listOf("GitHub, GitLab, Codeberg", "F-Droid", str.leavePlay)[at],
                                valueText = if (site.on) str.onLabel else if (site.owner != null) str.linksOwned.format(site.ownerName) else str.setUpLabel,
                                valueColor = if (site.on) HandsetColors.TrustVerified else if (site.owner != null) HandsetColors.InkSecondary else HandsetColors.Accent,
                                showDivider = at < sites.lastIndex,
                                onClick = { LinkSetup.openSettings(context, site) },
                            )
                        }
                    }
                    if (canDoAll) {
                        WideButton(
                            str.linksAll,
                            onClick = {
                                scope.launch {
                                    // Without a yes there, the rows above still lead to the switches.
                                    LinkSetup.turnOnAll(context, state.useRoot)
                                    changes++
                                }
                            },
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                    Caption(
                        when {
                            canDoAll -> str.linksAllHint
                            sites.all { it.on } -> "All set. Sharing a page to Handset works too."
                            sites.first().on && sites.any { it.owner != null } -> str.linksTaken
                            else -> "Tap a row, then Add link, and pick them all."
                        },
                    )
                }
            }
            item("patches") {
                PageSection("Patched apps", "Several people make their own version of the same app.")
                IosGroupedCard { SwitchRow("Let me pick the version", state.choosePatches, onTogglePatches, last = true) }
                val example = remember(state.allApps) {
                    val several = state.allApps.filter { it.patchChoices.size > 1 }
                    several.firstOrNull { it.packageName == "com.google.android.youtube" } ?: several.firstOrNull()
                }
                val name = example?.name?.removeSuffix("*")?.removeSuffix(" Morphe")
                Caption(
                    when {
                        example == null -> if (state.choosePatches) "You choose before each install." else "Handset picks the usual one for you."
                        state.choosePatches -> "Get on $name first shows you ${example.patchChoices.size} versions and what each one changes."
                        else -> "Get on $name installs the one by ${example.patchChoices.first().by} right away."
                    },
                )
            }
        }
    }
}

/** One place to share from, and what comes back. */
@Composable
private fun ShareWay(icon: ImageVector, tile: Color, title: String, detail: String) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(tile), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = HandsetColors.OnTile, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
            Text(detail, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        }
    }
}

/** What a group of switches is for, over its card. */
@Composable
internal fun PageSection(title: String, note: String) {
    Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp)) {
        Text(title, style = HandsetType.PostTitle, color = HandsetColors.InkPrimary, modifier = Modifier.semantics { heading() })
        Text(note, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onToggle: () -> Unit, last: Boolean = false) = IosGroupedNavigationRow(
    title = title,
    showChevron = false,
    showDivider = !last,
    trailing = { IosLiquidSwitch(checked = checked, onCheckedChange = { onToggle() }) },
)

@Composable
internal fun Caption(text: String) = Text(
    text,
    style = HandsetType.BodySmall,
    color = HandsetColors.InkSecondary,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
)

@Composable
private fun CardsPage(
    state: HandsetUiState,
    ui: AccountUiState,
    account: AccountViewModel,
    onNew: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var cardId by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf<ShareCard?>(null) }
    val importCard = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                // Cards are small; anything larger is the wrong file.
                val bytes = ByteArray(256 * 1024)
                var size = 0
                while (size < bytes.size) {
                    val read = input.read(bytes, size, bytes.size - size)
                    if (read < 0) break
                    size += read
                }
                String(bytes, 0, size)
            }
        }.getOrNull()
        account.importCard(text.orEmpty())
    }

    sending?.let { card ->
        val ids = remember(card, state.allApps) { card.items.mapNotNull { ShareCards.match(it, state.allApps)?.id } }
        val link = HandsetApi.friendLink(ids)
        val sendList = { shareText(context, ShareCards.asText(card)) }
        if (link == null) {
            LaunchedEffect(card) {
                sendList()
                sending = null
            }
        } else {
            FriendPhoneDialog(link, onShareList = sendList, onShareLink = { shareText(context, link) }, onClose = { sending = null })
        }
    }

    FullScreenDialog(onClose) {
        DialogHeader("Share cards", onClose)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("intro") {
                Text(
                    if (ui.localCards.isEmpty()) {
                        "A card is a list of apps you can send to a friend. They install it all in one tap."
                    } else {
                        "Send a card and your friend installs it all in one tap."
                    },
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp),
                )
            }
            items(ui.localCards) { card ->
                ShareCardTile(
                    card = card,
                    apps = state.allApps,
                    onOpen = { account.showCard(card) },
                    onSend = { sending = card },
                    onExport = { shareText(context, ShareCards.encode(card)) },
                    onPublish = if (ui.signedIn) ({ account.publishCard(card) { shareText(context, it) } }) else null,
                    onDelete = { account.deleteCard(card) },
                )
            }
            val published = ui.profile?.cards.orEmpty()
            if (published.isNotEmpty()) {
                item("published_title") { IosSectionTitle("Published cards") }
                items(published, key = { it.id }) { card ->
                    PaddedCard {
                        Text(card.title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                        Row {
                            TextButton(onClick = { account.openCardById(card.id) }) { Text("Open") }
                            TextButton(onClick = { shareText(context, HandsetApi.cardLink(card.id)) }) { Text("Share link") }
                        }
                    }
                }
            }
            if (HandsetApi.configured) {
                item("by_id") {
                    Column(Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp)) {
                        FormField("Card link or ID", cardId, { cardId = it.take(200) })
                        TextButton(enabled = cardId.isNotBlank(), onClick = { account.openCardById(cardId) }) { Text("Open card") }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(HandsetDimens.ScreenPad),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = { importCard.launch(arrayOf("application/*", "text/*")) },
                modifier = Modifier.height(52.dp),
            ) { Text("Import") }
            Button(onClick = onNew, modifier = Modifier.weight(1f).height(52.dp)) { Text("New card") }
        }
    }
}

@Composable
private fun Avatar(url: String, size: Dp, level: String = "") {
    val ring = levelColor(level)
    Box(
        Modifier.size(size).then(if (ring != null) Modifier.border(2.5.dp, ring, CircleShape).padding(4.dp) else Modifier).clip(CircleShape).background(HandsetColors.Accent.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Person, contentDescription = null, tint = HandsetColors.Accent, modifier = Modifier.size(size / 2))
        if (url.isNotBlank()) {
            AsyncImage(model = url, contentDescription = "Your picture", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun AccountPage(ui: AccountUiState, account: AccountViewModel, onEdit: () -> Unit, onClose: () -> Unit) {
    val profile = ui.profile.takeIf { ui.signedIn }
    var leaving by rememberSaveable { mutableStateOf(false) }
    if (leaving) SignOutDialog(account) { leaving = false }
    FullScreenDialog(onClose) {
        DialogHeader("Account", onClose)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("who") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Avatar(profile?.avatar.orEmpty(), 96.dp, profile?.level.orEmpty())
                    Text(
                        if (ui.signedIn) profile?.displayName.orEmpty().ifBlank { ui.username } else "Your account",
                        style = HandsetType.PostTitle,
                        color = HandsetColors.InkPrimary,
                        textAlign = TextAlign.Center,
                    )
                    val line = when {
                        !HandsetApi.configured -> "Accounts are not set up in this build. Everything else works."
                        ui.signedIn -> "@${ui.username}"
                        else -> "Needed to write blogs, comment, collect points and publish share cards. Your apps and settings stay on this phone."
                    }
                    Text(line, style = HandsetType.Body, color = HandsetColors.InkSecondary, textAlign = TextAlign.Center)
                    profile?.bio?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = HandsetType.Body, color = HandsetColors.InkPrimary, textAlign = TextAlign.Center)
                    }
                }
            }
            if (ui.signedIn) {
                item("actions") {
                    Column(Modifier.padding(horizontal = HandsetDimens.ScreenPad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onEdit, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Edit profile") }
                        TextButton(onClick = { if (ui.savedLogin?.username == ui.username) leaving = true else account.logout() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Text("Sign out", color = HandsetColors.DangerLocked)
                        }
                    }
                }
                ui.savedLogin?.takeIf { it.username == ui.username }?.let { item("login") { SavedLoginCard(it) } }
            } else if (HandsetApi.configured) {
                item("sign_in") { PaddedCard { SignInForm(ui, account) } }
            }
            if (ui.message.isNotBlank()) {
                item("message") {
                    Text(
                        ui.message,
                        style = HandsetType.BodySmall,
                        color = HandsetColors.InkPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(HandsetDimens.ScreenPad),
                    )
                }
            }
        }
    }
}

/** How this person appears on their posts. */
@Composable
private fun EditProfilePage(ui: AccountUiState, account: AccountViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val profile = ui.profile
    FullScreenDialog(onClose) {
        DialogHeader("Edit profile", onClose)
        if (profile == null) {
            Column(Modifier.padding(HandsetDimens.ScreenPad)) {
                Text("Your profile hasn't loaded yet.", style = HandsetType.Body, color = HandsetColors.InkPrimary)
                TextButton(onClick = account::loadCommunity) { Text("Try again") }
            }
            return@FullScreenDialog
        }
        var name by rememberSaveable { mutableStateOf(profile.displayName) }
        var bio by rememberSaveable { mutableStateOf(profile.bio) }
        var link by rememberSaveable { mutableStateOf(profile.link) }
        var picked by rememberSaveable { mutableStateOf("") }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) picked = uri.toString()
        }
        val choose = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(HandsetDimens.ScreenPad),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(112.dp).clip(CircleShape).background(HandsetColors.BgElevated).clickable { choose() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Person, contentDescription = null, tint = HandsetColors.InkSecondary, modifier = Modifier.size(56.dp))
                AsyncImage(
                    model = picked.ifBlank { profile.avatar },
                    contentDescription = "Change picture",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            TextButton(onClick = { choose() }) { Text("Change picture") }
            FormField("Name", name, { name = it.take(40) })
            FormField("About you", bio, { bio = it.take(200) }, lines = 3)
            FormField("Link, https:// (optional)", link, { link = it.take(300) })
            if (ui.message.isNotBlank()) {
                Text(ui.message, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
            }
        }
        Button(
            enabled = !ui.busy,
            onClick = {
                scope.launch {
                    val bytes = withContext(Dispatchers.IO) {
                        picked.takeIf { it.isNotBlank() }?.let { shrinkPicture(context, Uri.parse(it), 400) }
                    }
                    account.saveProfile(name, bio, link, bytes)
                }
            },
            modifier = Modifier.fillMaxWidth().padding(HandsetDimens.ScreenPad).height(52.dp),
        ) { Text(if (ui.busy) "Saving…" else "Save") }
    }
}
