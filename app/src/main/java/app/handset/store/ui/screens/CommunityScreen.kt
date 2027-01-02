package app.handset.store.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.HowToVote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.ThumbUp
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.remote.CommunityPost
import app.handset.store.data.remote.CommunityRequest
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.repo.PostMarkup
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.IosCategoryPillRow
import app.handset.store.ui.components.IosCategoryPillSpec
import app.handset.store.ui.components.IosSegmentedControl
import app.handset.store.ui.components.LargeScreenHeader
import app.handset.store.ui.components.RollingNumber
import app.handset.store.ui.components.StorePtrIndicator
import app.handset.store.ui.components.pop
import app.handset.store.ui.components.reveal
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import coil3.compose.AsyncImage
import kotlin.random.Random

/** Blogs people write, and the apps people are asking for. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityScreen(
    apps: List<HandsetAppItem>,
    onSuggestApp: () -> Unit,
    /** Set while the guide is pointing at blogs (0) or requests (1). */
    page: Int? = null,
    openPost: Long = 0,
    onPostOpened: () -> Unit = {},
    account: AccountViewModel = viewModel(),
) {
    val ui by account.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var reading by rememberSaveable { mutableStateOf(-1L) }
    var writing by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var talking by rememberSaveable { mutableStateOf(-1L) }
    var reporting by rememberSaveable { mutableStateOf(-1L) }
    var withdrawing by rememberSaveable { mutableStateOf(-1L) }
    var opened by rememberSaveable { mutableStateOf(-1L) }
    var order by rememberSaveable { mutableStateOf(RequestOrder.FAIR) }
    val seed = rememberSaveable { Random.nextLong() }
    // Worked out again only after a reload, so a row does not jump away when it is voted for.
    val places = remember(order, seed, ui.loading, ui.requests.map { it.id }.toSet()) { arranged(ui.requests, order, seed).map { it.id } }

    LaunchedEffect(Unit) {
        account.say("")
        account.visitCommunity()
    }
    LaunchedEffect(page) {
        if (page != null) tab = page
    }
    LaunchedEffect(openPost) {
        if (openPost > 0) {
            tab = 0
            reading = openPost
            onPostOpened()
        } else if (openPost < 0) {
            tab = 1
            onPostOpened()
        }
    }

    val pull = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = ui.loading,
        onRefresh = account::loadCommunity,
        state = pull,
        modifier = Modifier.fillMaxSize(),
        indicator = { StorePtrIndicator(pull, ui.loading, Modifier.align(Alignment.TopCenter)) },
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 128.dp)) {
            item("header") {
                LargeScreenHeader(
                    title = "Community",
                    actions = {
                        if (HandsetApi.configured) {
                            IconButton(onClick = account::loadCommunity, enabled = !ui.loading) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Reload", tint = HandsetColors.InkPrimary)
                            }
                        }
                        IosAppActionPill(
                            label = if (tab == 0) "Write" else "Suggest",
                            variant = ActionPillVariant.PRIMARY,
                            onClick = { if (tab != 0) onSuggestApp() else if (HandsetApi.configured) writing = true },
                        )
                    },
                )
            }
            item("tabs") {
                IosSegmentedControl(
                    options = listOf("Blogs", "Requests"),
                    selectedIndex = tab,
                    onSelect = { tab = it },
                    icons = listOf(Icons.Rounded.Article, Icons.Rounded.HowToVote),
                    modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad),
                )
            }
            if (!HandsetApi.configured) {
                item("off") { Note("Blogs and requests aren't switched on in this version yet.") }
            }
            if (ui.communityError.isNotBlank()) {
                item("error") {
                    Note(ui.communityError)
                    TextButton(onClick = account::loadCommunity, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Try again") }
                }
            }

            if (ui.message.isNotBlank()) {
                item("message") { Note(ui.message) }
            }

            if (tab == 0) {
                val wanted = query.trim()
                // shortcut: searches the latest 50 posts, which is all the server sends; search there once there are more.
                val shown = if (wanted.isEmpty()) {
                    ui.posts
                } else {
                    val names = apps.filter { it.name.contains(wanted, ignoreCase = true) }.map { it.id }.toSet()
                    ui.posts.filter { post ->
                        listOf(post.title, post.body, post.author, post.authorName).any { it.contains(wanted, ignoreCase = true) } ||
                            post.appIds.any { it in names }
                    }
                }
                item("search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(60) },
                        placeholder = { Text("Search blogs or apps") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear search") }
                            }
                        },
                        singleLine = true,
                        shape = CircleShape,
                        textStyle = HandsetType.Body,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp),
                    )
                }
                if (wanted.isNotEmpty() && shown.isEmpty()) {
                    item("no_match") { Note("No post matches.") }
                }
                if (HandsetApi.configured && ui.posts.isEmpty() && !ui.loading && ui.communityError.isBlank()) {
                    item("no_posts") { Note("No posts yet. Yours could be the first.") }
                }
                itemsIndexed(shown, key = { _, it -> "post:${it.id}" }) { at, post ->
                    PostRow(
                        title = post.title,
                        note = PostMarkup.summary(post.body),
                        cover = PostMarkup.cover(post.body),
                        author = post,
                        modifier = Modifier.reveal(),
                        onOpen = { reading = post.id },
                    )
                }
            } else {
                item("how") { Note("Vote for the apps you want in the store. Tap one to see more.") }
                if (ui.requests.size > 1) {
                    item("order") {
                        IosCategoryPillRow(
                            items = RequestOrder.entries.map { IosCategoryPillSpec(it, it.label, it.icon) },
                            selected = order,
                            onSelect = { order = it },
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    }
                }
                if (HandsetApi.configured && ui.requests.isEmpty() && !ui.loading && ui.communityError.isBlank()) {
                    item("no_requests") { Note("Nothing waiting right now. Suggest one.") }
                }
                items(places.mapNotNull { id -> ui.requests.firstOrNull { it.id == id } }, key = { "request:${it.id}" }) { request ->
                    RequestRow(
                        request,
                        open = opened == request.id,
                        onOpen = { opened = if (opened == request.id) -1L else request.id },
                        modifier = Modifier.animateItem(),
                        onVote = { account.voteRequest(request) },
                        onComments = { talking = request.id },
                        onReport = { reporting = request.id },
                        onTakeDown = { withdrawing = request.id },
                    )
                }
            }
        }

    }

    ui.posts.firstOrNull { it.id == reading }?.let { post -> PostReader(post) { reading = -1L } }
    ui.requests.firstOrNull { it.id == reporting }?.let { request ->
        HandsetAlertDialog(
            onDismissRequest = { reporting = -1L },
            containerColor = HandsetColors.BgSurface,
            title = { Text("Report ${request.name}?", style = HandsetType.CardTitle) },
            text = { Text("Use this for spam or anything harmful. It is hidden on this phone and gets checked.", style = HandsetType.Body) },
            confirmButton = {
                TextButton(onClick = {
                    reporting = -1L
                    account.reportRequest(request)
                }) { Text("Report", color = HandsetColors.DangerLocked) }
            },
            dismissButton = { TextButton(onClick = { reporting = -1L }) { Text("Cancel") } },
        )
    }
    ui.requests.firstOrNull { it.id == withdrawing }?.let { request ->
        TakeDownDialog(request.name, onClose = { withdrawing = -1L }) { account.withdraw(request.id) }
    }
    ui.requests.firstOrNull { it.id == talking }?.let { request ->
        CommentsDialog(request, ui, account) {
            talking = -1L
            account.loadCommunity()
        }
    }
    if (writing) {
        PostEditor(null, apps, ui, account) {
            writing = false
            account.loadCommunity()
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = HandsetType.BodySmall,
        color = HandsetColors.InkSecondary,
        modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp),
    )
}

/** How the requests are sorted. */
internal enum class RequestOrder(val label: String, val icon: ImageVector) {
    FAIR("For you", Icons.Rounded.Shuffle),
    NEW("Newest", Icons.Rounded.Schedule),
    WANTED("Most votes", Icons.Rounded.ThumbUp),
}

/** Sorted by votes alone, the apps at the bottom are never seen and never get any, so [RequestOrder.FAIR] gives each a turn at the top. */
internal fun arranged(requests: List<CommunityRequest>, order: RequestOrder, seed: Long): List<CommunityRequest> = when (order) {
    RequestOrder.FAIR -> requests.sortedBy { it.id }.shuffled(Random(seed)).sortedBy { it.voted || it.mine }
    RequestOrder.NEW -> requests.sortedByDescending { it.id }
    RequestOrder.WANTED -> requests.sortedWith(compareByDescending<CommunityRequest> { it.votes }.thenByDescending { it.id })
}

/** One line per app, so many fit on a screen. The rest opens under it. */
@Composable
private fun RequestRow(
    request: CommunityRequest,
    open: Boolean,
    onOpen: () -> Unit,
    onVote: () -> Unit,
    onComments: () -> Unit,
    onReport: () -> Unit,
    onTakeDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    Column(modifier.fillMaxWidth().animateContentSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = if (open) "Show less" else "Show more", onClick = onOpen)
                .padding(horizontal = HandsetDimens.ScreenPad, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FastRemoteIcon(request.icon, request.name, 48.dp)
            Column(Modifier.weight(1f)) {
                Text(request.name, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    request.description.ifBlank { request.url.removePrefix("https://") },
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    maxLines = if (open) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            VotePill(request, onVote)
        }
        if (open) {
            if (request.screenshots.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = HandsetDimens.ScreenPad),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(request.screenshots) { url ->
                        AsyncImage(
                            model = url,
                            contentDescription = "Screenshot",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(108.dp).height(216.dp).clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.BgElevated),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onComments) {
                    Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(if (request.comments == 0) "  Comment" else "  Comments (${request.comments})")
                }
                TextButton(onClick = { runCatching { uriHandler.openUri(request.url) } }) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  Source")
                }
                Spacer(Modifier.weight(1f))
                if (request.mine) {
                    IconButton(onClick = onTakeDown) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Take down your request", tint = HandsetColors.InkSecondary)
                    }
                } else {
                    IconButton(onClick = onReport) {
                        Icon(Icons.Rounded.Flag, contentDescription = "Report", tint = HandsetColors.InkSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun VotePill(request: CommunityRequest, onVote: () -> Unit) {
    val ink = if (request.voted) HandsetColors.OnAccent else HandsetColors.InkPrimary
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 68.dp)
            .clip(CircleShape)
            .background(if (request.voted) HandsetColors.Accent else HandsetColors.BgElevated)
            .toggleable(value = request.voted, role = Role.Checkbox, onValueChange = { onVote() })
            .semantics { contentDescription = "Vote for ${request.name}" }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Icon(Icons.Rounded.ThumbUp, contentDescription = null, tint = ink, modifier = Modifier.pop(request.voted).size(18.dp))
        RollingNumber("${request.votes}", HandsetType.TileLabel, ink, fromZero = false)
    }
}
