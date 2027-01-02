package app.handset.store.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.remote.CommunityRequest
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.remote.MyRequest
import app.handset.store.data.repo.PostMarkup
import app.handset.store.data.repo.listedAs
import app.handset.store.ui.AccountUiState
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.AppIconWell
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosSectionTitle
import app.handset.store.ui.components.IosSegmentedControl
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

/** What you wrote, published or still waiting. */
@Composable
fun MyBlogsPage(apps: List<HandsetAppItem>, ui: AccountUiState, account: AccountViewModel, onClose: () -> Unit) {
    // -1 is closed, 0 is a new post, anything else is the post being changed.
    var writing by rememberSaveable { mutableStateOf(-1L) }
    var reading by rememberSaveable { mutableStateOf(-1L) }
    var deleting by rememberSaveable { mutableStateOf(-1L) }
    val mine = ui.profile?.posts.orEmpty()

    FullScreenDialog(onClose) {
        DialogHeader("My blogs", onClose)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (mine.isEmpty()) {
                item("empty") { Empty(Icons.Rounded.Article, "No blogs yet", "Write about an app you like. It shows up here.") }
            } else {
                items(mine, key = { it.id }) { post ->
                    val published = ui.posts.firstOrNull { it.id == post.id }
                    val likes = published?.likes ?: 0
                    val word = if (likes == 1) "like" else "likes"
                    val (note, color) = status(post.status, approved = if (likes > 0) "Published · $likes $word" else "Published")
                    PostRow(
                        title = post.title,
                        note = note,
                        noteColor = color,
                        cover = published?.let { PostMarkup.cover(it.body) },
                        onOpen = { if (published != null) reading = post.id else writing = post.id },
                        onEdit = { writing = post.id },
                        onDelete = { deleting = post.id },
                    )
                }
            }
        }
        EarnLine(BLOG_POINTS, "when a blog is published", ui, account, Modifier.padding(horizontal = HandsetDimens.ScreenPad))
        Button(
            onClick = { writing = 0L },
            modifier = Modifier.fillMaxWidth().padding(HandsetDimens.ScreenPad).height(52.dp),
        ) { Text("Write a post") }
    }

    if (writing >= 0L) {
        PostEditor(writing.takeIf { it > 0L }, apps, ui, account) {
            writing = -1L
            account.loadCommunity()
        }
    }
    ui.posts.firstOrNull { it.id == reading }?.let { post -> PostReader(post) { reading = -1L } }
    if (deleting >= 0L) {
        HandsetAlertDialog(
            onDismissRequest = { deleting = -1L },
            containerColor = HandsetColors.BgSurface,
            title = { Text("Delete this post?", style = HandsetType.CardTitle) },
            text = { Text("It can't be brought back.", style = HandsetType.Body) },
            confirmButton = {
                TextButton(onClick = {
                    account.deletePost(deleting)
                    deleting = -1L
                }) { Text("Delete", color = HandsetColors.DangerLocked) }
            },
            dismissButton = { TextButton(onClick = { deleting = -1L }) { Text("Keep it") } },
        )
    }
}

/** Apps saved on this phone, then apps you asked for. The second tab is for people who made one. */
@Composable
fun MyAppsPage(
    saved: List<HandsetAppItem>,
    suggested: List<MyRequest>,
    store: List<HandsetAppItem>,
    ui: AccountUiState,
    account: AccountViewModel,
    onOpen: (HandsetAppItem) -> Unit,
    onTakeDown: (Long) -> Unit,
    onClose: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    var takingDown by rememberSaveable { mutableStateOf(-1L) }
    var badge by rememberSaveable { mutableStateOf(-1L) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs: @Composable () -> Unit = {
        if (HandsetApi.configured) {
            IosSegmentedControl(
                options = listOf("My apps", "Claim your app"),
                icons = listOf(Icons.Rounded.Apps, Icons.Rounded.Code),
                selectedIndex = tab,
                onSelect = { tab = it },
                modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp),
            )
        }
    }
    if (tab == 1) return ClaimAppsPage(store, ui, account, tabs, onClose)
    ListPage("My apps", onClose, tabs) {
        if (saved.isEmpty() && suggested.isEmpty()) {
            item("empty") { Empty(Icons.Rounded.Apps, "No apps yet", "Save an app from its page, or suggest one in Community.") }
        }
        if (saved.isNotEmpty()) appRows("Saved", saved, onOpen)
        if (suggested.isNotEmpty()) {
            item("suggested") {
                IosSectionTitle("Suggested by you")
                Card {
                    suggested.forEachIndexed { index, mine ->
                        val listed = listedAs(mine.url, store)
                        val (note, color) = status(if (listed != null) "approved" else mine.status, approved = if (listed != null) "In the store" else "Accepted")
                        var menu by remember(mine.id) { mutableStateOf(false) }
                        ListRow(
                            title = mine.name,
                            note = note,
                            noteColor = color,
                            divider = index < suggested.lastIndex,
                            onClick = { if (listed != null) onOpen(listed) else runCatching { uriHandler.openUri(mine.url) } },
                            leading = { if (listed != null) AppIconWell(listed, sizeDp = 44) else FastRemoteIcon(mine.icon, mine.name, 44.dp) },
                            trailing = {
                                when {
                                    listed != null -> Trailing(Icons.AutoMirrored.Rounded.KeyboardArrowRight)
                                    mine.status == "pending" -> Box {
                                        IconButton(onClick = { menu = true }) {
                                            Icon(Icons.Rounded.MoreVert, contentDescription = "Request options", tint = HandsetColors.InkSecondary)
                                        }
                                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                            DropdownMenuItem(
                                                text = { Text("Badge code") },
                                                onClick = { menu = false; badge = mine.id },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Take down", color = HandsetColors.DangerLocked) },
                                                onClick = { menu = false; takingDown = mine.id },
                                            )
                                        }
                                    }
                                    else -> Trailing(Icons.Rounded.OpenInNew)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
    if (badge > 0) BadgeDialog(HandsetApi.requestLink(badge), mine = false) { badge = -1L }
    suggested.firstOrNull { it.id == takingDown }?.let { mine ->
        TakeDownDialog(mine.name, onClose = { takingDown = -1L }) { onTakeDown(mine.id) }
    }
}

@Composable
internal fun TakeDownDialog(name: String, onClose: () -> Unit, onTakeDown: () -> Unit) {
    HandsetAlertDialog(
        onDismissRequest = onClose,
        containerColor = HandsetColors.BgSurface,
        title = { Text("Take down $name?", style = HandsetType.CardTitle) },
        text = { Text("Its votes and comments go too. You can send it again later.", style = HandsetType.Body) },
        confirmButton = {
            TextButton(onClick = {
                onClose()
                onTakeDown()
            }) { Text("Take down", color = HandsetColors.DangerLocked) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Keep it") } },
    )
}

/** Everything you voted for. Whatever has reached the store opens its page there. */
@Composable
fun MyVotesPage(
    voted: List<HandsetAppItem>,
    wanted: List<MyRequest>,
    requests: List<CommunityRequest>,
    store: List<HandsetAppItem>,
    onOpen: (HandsetAppItem) -> Unit,
    onClose: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val arrived = wanted.mapNotNull { listedAs(it.url, store) }
    val inStore = (voted + arrived).distinctBy { it.id }
    val waiting = wanted.filter { listedAs(it.url, store) == null }
    ListPage("My votes", onClose) {
        if (inStore.isEmpty() && waiting.isEmpty()) {
            item("empty") { Empty(Icons.Rounded.ThumbUp, "No votes yet", "Vote on an app's page, or on a request in Community.") }
        }
        if (inStore.isNotEmpty()) appRows("In the store", inStore, onOpen)
        if (waiting.isNotEmpty()) {
            item("wanted") {
                IosSectionTitle("Not in the store yet")
                Card {
                    waiting.forEachIndexed { index, request ->
                        val votes = requests.firstOrNull { it.id == request.id }?.votes
                        val (note, color) = when {
                            request.status != "pending" -> status(request.status, approved = "Accepted")
                            votes == 1 -> "1 vote" to HandsetColors.InkSecondary
                            votes != null -> "$votes votes" to HandsetColors.InkSecondary
                            else -> status(request.status, approved = "Accepted")
                        }
                        ListRow(
                            title = request.name,
                            note = note,
                            noteColor = color,
                            divider = index < waiting.lastIndex,
                            onClick = { runCatching { uriHandler.openUri(request.url) } },
                            leading = { FastRemoteIcon(request.icon, request.name, 44.dp) },
                            trailing = { Trailing(Icons.Rounded.OpenInNew) },
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.appRows(title: String, apps: List<HandsetAppItem>, onOpen: (HandsetAppItem) -> Unit) {
    item(title) {
        IosSectionTitle(title)
        Card {
            apps.forEachIndexed { index, app ->
                ListRow(
                    title = app.name.removeSuffix("*"),
                    note = app.summary.ifBlank { app.category.label },
                    divider = index < apps.lastIndex,
                    onClick = { onOpen(app) },
                    leading = { AppIconWell(app, sizeDp = 44) },
                    trailing = { Trailing(Icons.AutoMirrored.Rounded.KeyboardArrowRight) },
                )
            }
        }
    }
}

@Composable
private fun ListPage(title: String, onClose: () -> Unit, tabs: @Composable () -> Unit = {}, content: LazyListScope.() -> Unit) {
    FullScreenDialog(onClose) {
        DialogHeader(title, onClose)
        tabs()
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp), content = content)
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad).padding(bottom = 16.dp)) { content() }
}

/** A picture, a name with one line under it, and what a tap leads to. */
@Composable
private fun ListRow(
    title: String,
    note: String,
    divider: Boolean,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    noteColor: Color = HandsetColors.InkSecondary,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 72.dp).padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading()
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(note, style = HandsetType.BodySmall, color = noteColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
    if (divider) HorizontalDivider(Modifier.padding(start = 72.dp), color = HandsetColors.BorderHairline)
}

@Composable
private fun Trailing(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = HandsetColors.InkSecondary, modifier = Modifier.padding(end = 10.dp).size(20.dp))
}

@Composable
private fun LazyItemScope.Empty(icon: ImageVector, title: String, text: String) {
    Column(
        Modifier.fillParentMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = HandsetColors.InkSecondary, modifier = Modifier.size(48.dp))
        Text(title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.padding(top = 16.dp))
        Text(
            text,
            style = HandsetType.BodySmall,
            color = HandsetColors.InkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Where something sent for review stands, and the color that says so. */
@Composable
private fun status(status: String, approved: String): Pair<String, Color> = when (status) {
    "approved" -> approved to HandsetColors.TrustVerified
    "rejected", "blocked" -> "Not accepted" to HandsetColors.DangerLocked
    else -> "Waiting to be checked" to HandsetColors.TrustUnofficial
}
