package app.handset.store.ui.screens

import app.handset.store.data.remote.friendlyError
import androidx.compose.material3.Button
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.handset.store.data.remote.CommunityPost
import app.handset.store.data.remote.CommunityRequest
import app.handset.store.data.remote.RequestComment
import app.handset.store.ui.AccountUiState
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** What people say about an app somebody asked for. Reading is open; writing needs an account. */
@Composable
fun CommentsDialog(request: CommunityRequest, ui: AccountUiState, account: AccountViewModel, onClose: () -> Unit) = CommentsDialog(
    title = request.name,
    empty = "No comments yet. Say why it should be in the store.",
    seen = account.seenComments(request.id),
    read = { account.comments(request.id) },
    write = { account.addComment(request.id, it) },
    delete = account::deleteComment,
    ui = ui,
    account = account,
    onClose = onClose,
)

@Composable
fun PostCommentsDialog(post: CommunityPost, ui: AccountUiState, account: AccountViewModel, onClose: () -> Unit) = CommentsDialog(
    title = "Comments",
    empty = "No comments yet. Yours can be the first.",
    seen = null,
    read = { account.postComments(post.id) },
    write = { account.addPostComment(post.id, it) },
    delete = account::deletePostComment,
    ui = ui,
    account = account,
    onClose = onClose,
)

@Composable
private fun CommentsDialog(
    title: String,
    empty: String,
    seen: List<RequestComment>?,
    read: suspend () -> List<RequestComment>,
    write: suspend (String) -> Unit,
    delete: suspend (Long) -> Unit,
    ui: AccountUiState,
    account: AccountViewModel,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var comments by remember { mutableStateOf(seen) }
    var loading by remember { mutableStateOf(true) }
    var words by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var signingIn by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    suspend fun load() {
        loading = true
        error = ""
        runCatching { read() }
            .onSuccess { comments = it }
            .onFailure { error = friendlyError(it, "Couldn't load the comments") }
        loading = false
    }
    LaunchedEffect(Unit) { load() }

    fun change(block: suspend () -> Unit) {
        sending = true
        error = ""
        scope.launch {
            runCatching {
                block()
                load()
            }.onFailure { error = friendlyError(it, "Something went wrong") }
            sending = false
        }
    }

    FullScreenDialog(onClose) {
        DialogHeader(title, onClose, onReload = { if (!loading) scope.launch { load() } })
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f)) {
            if (comments?.isEmpty() == true) {
                item {
                    Text(
                        empty,
                        style = HandsetType.Body,
                        color = HandsetColors.InkSecondary,
                        modifier = Modifier.padding(HandsetDimens.ScreenPad),
                    )
                }
            }
            items(comments.orEmpty(), key = { it.id }) { comment ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AsyncImage(
                        model = comment.authorAvatar,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(36.dp).clip(CircleShape).background(HandsetColors.BgElevated),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(comment.authorName, style = HandsetType.TileLabel, color = HandsetColors.InkSecondary)
                        Text(comment.body, style = HandsetType.Body, color = HandsetColors.InkPrimary)
                    }
                    if (comment.author == ui.username) {
                        IconButton(enabled = !sending, onClick = { change { delete(comment.id) } }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete your comment", tint = HandsetColors.InkSecondary)
                        }
                    }
                }
            }
        }
        if (error.isNotBlank()) {
            Text(
                error,
                style = HandsetType.BodySmall,
                color = HandsetColors.TrustUnofficial,
                modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad),
            )
        }
        if (ui.signedIn) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = words,
                    onValueChange = { words = it.take(500) },
                    placeholder = { Text("Add a comment") },
                    textStyle = HandsetType.Body,
                    maxLines = 4,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    enabled = !sending && words.isNotBlank(),
                    onClick = {
                        change {
                            write(words.trim())
                            words = ""
                        }
                    },
                ) { Icon(Icons.Rounded.Send, contentDescription = "Send", tint = HandsetColors.Accent) }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().background(HandsetColors.BgSurface).padding(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Comment with a free account", style = HandsetType.Body, color = HandsetColors.InkPrimary, modifier = Modifier.weight(1f))
                Button(onClick = { signingIn = true }) { Text("Continue") }
            }
        }
    }
    if (signingIn) SignInDialog(ui, account) { signingIn = false }
}
