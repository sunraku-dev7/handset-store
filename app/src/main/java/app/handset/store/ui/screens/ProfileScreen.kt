package app.handset.store.ui.screens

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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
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
import app.handset.store.data.cards.ShareCards
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.remote.HandsetApi
import app.handset.store.ui.AccountUiState
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosSectionTitle
import app.handset.store.ui.components.IosSegmentedControl
import app.handset.store.ui.components.LargeScreenHeader
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

private fun shareText(context: android.content.Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Share"))
}

private enum class ProfilePage { HOME, BLOGS, APPS, VOTES, CARDS, ACCOUNT, EDIT }

/** Who you are, then a short list. Blogs, apps and votes each open on their own page. */
@Composable
fun ProfileScreen(
    state: HandsetUiState,
    onOpenUpdates: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDetail: (HandsetAppItem, String) -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onInstallAll: (List<HandsetAppItem>) -> Unit,
    onCardLinkHandled: () -> Unit = {},
    account: AccountViewModel = viewModel(),
) {
    val context = LocalContext.current
    val ui by account.state.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(ProfilePage.HOME) }
    var editing by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { account.loadCommunity() }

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
        item("who") {
            IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = HandsetApi.configured, onClickLabel = "Account") { open(ProfilePage.ACCOUNT) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Avatar(profile?.avatar.orEmpty(), 60.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            when {
                                ui.signedIn -> profile?.displayName.orEmpty().ifBlank { ui.username }
                                HandsetApi.configured -> "Sign in"
                                else -> "Your Handset"
                            },
                            style = HandsetType.CardTitle,
                            color = HandsetColors.InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            when {
                                ui.signedIn -> "@${ui.username}"
                                HandsetApi.configured -> "Write blogs and publish share cards"
                                else -> "Everything stays on this phone"
                            },
                            style = HandsetType.BodySmall,
                            color = HandsetColors.InkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (HandsetApi.configured) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = HandsetColors.InkSecondary)
                    }
                }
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
                        onClick = { open(ProfilePage.BLOGS) },
                    )
                }
                IosGroupedNavigationRow(
                    title = "My apps",
                    valueText = count(saved.size + suggested.size),
                    icon = Icons.Rounded.Apps,
                    iconBg = HandsetColors.CatCustom,
                    onClick = { open(ProfilePage.APPS) },
                )
                IosGroupedNavigationRow(
                    title = "My votes",
                    valueText = count(voted.size + votedRequests.size),
                    icon = Icons.Rounded.ThumbUp,
                    iconBg = HandsetColors.TrustUnofficial,
                    onClick = { open(ProfilePage.VOTES) },
                )
                IosGroupedNavigationRow(
                    title = "Share cards",
                    valueText = count(ui.localCards.size),
                    icon = Icons.Rounded.Style,
                    iconBg = HandsetColors.TrustVerified,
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
                    onClick = onOpenUpdates,
                )
                IosGroupedNavigationRow(
                    title = "Settings and backup",
                    icon = Icons.Rounded.Settings,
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
        ProfilePage.ACCOUNT -> AccountPage(ui, account, onEdit = { page = ProfilePage.EDIT }, onClose = back)
        ProfilePage.EDIT -> EditProfilePage(ui, account, onClose = { page = ProfilePage.ACCOUNT })
        ProfilePage.BLOGS -> MyBlogsPage(state.allApps, ui, account, onClose = back)
        ProfilePage.APPS -> MyAppsPage(saved, suggested, state.allApps, openApp, account::withdraw, back)
        ProfilePage.VOTES -> MyVotesPage(voted, votedRequests, ui.requests, state.allApps, openApp, back)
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
            onClose = { account.showCard(null) },
        )
    }
}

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
                    onSend = { shareText(context, ShareCards.asText(card)) },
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
                onClick = { importCard.launch(arrayOf("application/json", "text/*")) },
                modifier = Modifier.height(52.dp),
            ) { Text("Import") }
            Button(onClick = onNew, modifier = Modifier.weight(1f).height(52.dp)) { Text("New card") }
        }
    }
}

@Composable
private fun Avatar(url: String, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(HandsetColors.AccentBlue.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Person, contentDescription = null, tint = HandsetColors.AccentBlue, modifier = Modifier.size(size / 2))
        if (url.isNotBlank()) {
            AsyncImage(model = url, contentDescription = "Your picture", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun AccountPage(ui: AccountUiState, account: AccountViewModel, onEdit: () -> Unit, onClose: () -> Unit) {
    val profile = ui.profile.takeIf { ui.signedIn }
    FullScreenDialog(onClose) {
        DialogHeader("Account", onClose)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("who") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Avatar(profile?.avatar.orEmpty(), 96.dp)
                    Text(
                        if (ui.signedIn) profile?.displayName.orEmpty().ifBlank { ui.username } else "Your account",
                        style = HandsetType.PostTitle,
                        color = HandsetColors.InkPrimary,
                        textAlign = TextAlign.Center,
                    )
                    val line = when {
                        !HandsetApi.configured -> "Accounts are not set up in this build. Everything else works."
                        ui.signedIn -> "@${ui.username}"
                        else -> "Needed only to write blogs and publish share cards. Your apps and settings stay on this phone."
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
                        TextButton(onClick = account::logout, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Text("Sign out", color = HandsetColors.DangerLocked)
                        }
                    }
                }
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

@Composable
internal fun SignInForm(ui: AccountUiState, account: AccountViewModel) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var username by rememberSaveable { mutableStateOf("") }
    // Passwords and keys are kept out of saved instance state.
    var password by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    LaunchedEffect(mode) { account.clearAuthError() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IosSegmentedControl(
            options = listOf("Sign in", "Create", "Recover"),
            selectedIndex = mode,
            onSelect = { mode = it },
            icons = listOf(Icons.Rounded.Login, Icons.Rounded.PersonAdd, Icons.Rounded.Key),
        )
        FormField("Username", username, { username = it.take(24) })
        if (mode == 2) FormField("Recovery key", key, { key = it.take(40) })
        FormField(if (mode == 2) "New password" else "Password", password, { password = it.take(128) }, password = true)
        if (ui.authError.isNotBlank()) {
            Text(ui.authError, style = HandsetType.BodySmall, color = HandsetColors.DangerLocked)
        } else {
            Text("No email or phone number. Passwords need 8 characters or more.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        }
        Button(
            enabled = !ui.busy && username.length >= 3 && password.length >= 8 && (mode != 2 || key.isNotBlank()),
            onClick = {
                when (mode) {
                    0 -> account.login(username, password)
                    1 -> account.register(username, password)
                    else -> account.recover(username, key, password)
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(if (ui.busy) "Please wait" else listOf("Sign in", "Create account", "Reset password")[mode]) }
    }
}

/** Signing in on its own page, for screens that only ask once something needs an account. */
@Composable
internal fun SignInDialog(ui: AccountUiState, account: AccountViewModel, onClose: () -> Unit) {
    LaunchedEffect(ui.signedIn) { if (ui.signedIn) onClose() }
    FullScreenDialog(onClose) {
        DialogHeader("Sign in", onClose)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(HandsetDimens.ScreenPad)) {
            SignInForm(ui, account)
        }
    }
}

/** Shown from the root of the app, so it appears wherever the account was made. */
@Composable
fun RecoveryKeyDialog(ui: AccountUiState, account: AccountViewModel) {
    if (ui.recoveryKey.isBlank()) return
    val context = LocalContext.current
    HandsetAlertDialog(
        // Only the button closes this, because the key is shown once.
        onDismissRequest = {},
        containerColor = HandsetColors.BgSurface,
        title = { Text("Save your recovery key", style = HandsetType.CardTitle) },
        text = {
            SelectionContainer {
                Text(
                    "${ui.recoveryKey}\n\nForgot your password? Open Sign in, choose Recover and enter this key " +
                        "to set a new one.\n\nThere is no email on this account, so the key is the only way back in. " +
                        "It is not shown again.",
                    style = HandsetType.Body,
                )
            }
        },
        confirmButton = { TextButton(onClick = account::recoveryKeySaved) { Text("I saved it") } },
        dismissButton = { TextButton(onClick = { shareText(context, ui.recoveryKey) }) { Text("Share to save") } },
    )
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
