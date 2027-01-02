package app.handset.store.ui.screens

import app.handset.store.data.remote.HandsetApi
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.remote.AppReview
import app.handset.store.data.remote.DevApp
import app.handset.store.data.remote.DevPanel
import app.handset.store.data.remote.DevProject
import app.handset.store.data.remote.friendlyError
import app.handset.store.ui.AccountUiState
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.Stat
import app.handset.store.ui.components.StatGrid
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** All downloads of a project's files on GitHub. */
internal fun githubDownloads(releases: String): Long = Json.parseToJsonElement(releases).jsonArray.sumOf { release ->
    release.jsonObject["assets"]?.jsonArray.orEmpty().sumOf { it.jsonObject["download_count"]?.jsonPrimitive?.long ?: 0 }
}

/** How someone's own apps are doing here: stars, what people say and what goes wrong. */
@Composable
fun DevPanelPage(account: AccountViewModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var panel by remember { mutableStateOf<DevPanel?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var badge by remember { mutableStateOf("") }
    /** The app whose page is being changed. */
    var editing by remember { mutableStateOf<DevApp?>(null) }
    /** The project that was just confirmed. */
    var confirmed by remember { mutableStateOf("") }
    if (badge.isNotEmpty()) BadgeDialog(HandsetApi.appLink(badge), mine = true) { badge = "" }

    suspend fun load() {
        loading = true
        runCatching { account.devPanel() }
            .onSuccess { panel = it }
            .onFailure { message = friendlyError(it, "Couldn't load your panel") }
        loading = false
    }
    LaunchedEffect(Unit) { load() }
    editing?.let { app ->
        return EditAppPage(app, account, onClose = { editing = null }) { done ->
            message = done
            editing = null
            scope.launch { load() }
        }
    }
    fun change(done: String, block: suspend () -> Unit) {
        busy = true
        message = ""
        scope.launch {
            runCatching { block() }
                .onSuccess {
                    message = done
                    load()
                }
                .onFailure { message = friendlyError(it, "Something went wrong") }
            busy = false
        }
    }

    FullScreenDialog(onClose) {
        DialogHeader("Developer panel", onClose, onReload = { if (!loading) scope.launch { load() } })
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotEmpty()) {
            Text(message, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary, modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp))
        }
        if (confirmed.isNotEmpty()) {
            DeleteFileNote("Confirmed. $confirmed is yours. You can delete handset.txt now.", Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp))
        }
        LazyColumn(Modifier.weight(1f)) {
            val projects = panel?.projects.orEmpty()
            if (panel != null && projects.isEmpty()) {
                item("none") {
                    PaddedCard {
                        Text("No apps yet", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                        Text(
                            "Pick yours under Profile, My apps, Claim your app. Not in the store yet? Submit it and switch on \"I'm the developer\".",
                            style = HandsetType.BodySmall,
                            color = HandsetColors.InkSecondary,
                        )
                    }
                }
            }
            projects.forEach { project ->
                if (!project.verified) {
                    item("claim:${project.url}") {
                        ConfirmCard(
                            project,
                            busy,
                            onCheck = { change("") { account.checkClaim(project.url); confirmed = project.name } },
                            onRemove = { change("Removed") { account.dropClaim(project.url) } },
                        )
                    }
                } else {
                    item("head:${project.url}") { ProjectHead(project) }
                    project.apps.forEach { app -> appItems(app, project, busy, onEdit = { editing = app }, onBadge = { badge = app.id }) { id, words -> change(if (words.isBlank()) "Reply removed" else "Reply posted") { account.replyToReview(id, words) } } }
                }
            }
        }
    }
}

@Composable
private fun ProjectHead(project: DevProject) {
    val downloads by produceState<Long?>(null, project.url) {
        val path = project.url.removePrefix("https://github.com/").takeIf { it != project.url } ?: return@produceState
        value = runCatching { githubDownloads(HttpClientProvider.fetchPublicText("https://api.github.com/repos/$path/releases?per_page=100")) }.getOrNull()
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FastRemoteIcon(project.icon, project.name, 56.dp)
        Column(Modifier.weight(1f)) {
            Text(project.name, style = HandsetType.PostTitle, color = HandsetColors.InkPrimary, modifier = Modifier.semantics { heading() })
            Text(
                when {
                    project.status == "pending" -> "Waiting to be checked"
                    project.status == "rejected" -> "Not accepted"
                    project.apps.isEmpty() -> "Accepted. Its numbers start here once it's listed."
                    downloads != null -> "${shortCount(downloads!!.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())} downloads on GitHub, all versions"
                    else -> project.url.removePrefix("https://")
                },
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
            )
        }
    }
}

private fun LazyListScope.appItems(app: DevApp, project: DevProject, busy: Boolean, onEdit: () -> Unit, onBadge: () -> Unit, onReply: (Long, String) -> Unit) {
    item("stats:${app.id}") {
        Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (project.apps.size > 1) Text(app.name, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad))
            Row(Modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onEdit, modifier = Modifier.weight(1f).height(48.dp)) { Text("Edit page") }
                OutlinedButton(onClick = onBadge, modifier = Modifier.weight(1f).height(48.dp)) { Text("Get the badge") }
            }
            StatGrid(
                listOf(
                    Stat(
                        if (app.reviewCount == 0) "No reviews yet" else reviewCount(app.reviewCount),
                        if (app.reviewCount == 0) "–" else ratingText(app.starSum.toDouble() / app.reviewCount),
                        Icons.Rounded.Star,
                        HandsetColors.TrustUnofficial,
                    ),
                    Stat(if (app.votes == 1) "upvote" else "upvotes", "${app.votes}", Icons.Rounded.ThumbUp, HandsetColors.TrustVerified),
                ),
            )
        }
    }
    if (app.problems.isNotEmpty()) {
        item("problems:${app.id}") {
            PanelHeading("Problems people reported")
            PaddedCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    app.problems.take(8).forEach { problem ->
                        Column {
                            Text(problem.message, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
                            Text(
                                listOf(problem.phone, if (problem.sdk > 0) "Android API ${problem.sdk}" else "", DateUtils.getRelativeTimeSpanString(problem.at).toString())
                                    .filter { it.isNotBlank() }.joinToString(" · "),
                                style = HandsetType.BodySmall,
                                color = HandsetColors.InkSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
    if (app.reviews.isNotEmpty()) {
        item("reviews:${app.id}") { PanelHeading("Reviews") }
        items(app.reviews, key = { "review:${it.id}" }) { review -> PaddedCard { OwnReview(review, busy, onReply) } }
    }
}

@Composable
private fun PanelHeading(text: String) = Text(
    text,
    style = HandsetType.CardTitle,
    color = HandsetColors.InkPrimary,
    modifier = Modifier.padding(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 14.dp, bottom = 6.dp).semantics { heading() },
)

@Composable
private fun OwnReview(review: AppReview, busy: Boolean, onReply: (Long, String) -> Unit) {
    var writing by rememberSaveable(review.id) { mutableStateOf(false) }
    var words by rememberSaveable(review.id) { mutableStateOf(review.reply) }
    ReviewRow(if (writing) review.copy(reply = "") else review)
    if (writing) {
        OutlinedTextField(
            value = words,
            onValueChange = { words = it.take(500) },
            label = { Text("Your reply") },
            textStyle = HandsetType.Body,
            minLines = 2,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && words.trim() != review.reply, onClick = { onReply(review.id, words.trim()); writing = false }) { Text("Post") }
            TextButton(onClick = { writing = false; words = review.reply }) { Text("Cancel") }
        }
    } else {
        TextButton(onClick = { writing = true }) { Text(if (review.reply.isBlank()) "Reply" else "Change reply") }
    }
}

/** People worry about leaving a strange file in their project, so this stands out. */
@Composable
internal fun DeleteFileNote(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HandsetDimens.WellRadius))
            .background(HandsetColors.TrustVerified.copy(alpha = 0.16f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = HandsetColors.TrustVerified, modifier = Modifier.size(22.dp))
        Text(text, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
    }
}

/** How to show that a project is yours: put a short code in it. */
@Composable
private fun ConfirmCard(project: DevProject, busy: Boolean, onCheck: () -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    PaddedCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Confirm ${project.name} is yours", style = HandsetType.PostTitle, color = HandsetColors.InkPrimary)
            Text("1. Copy this code.\n2. In your project, add a file named handset.txt with the code in it.\n3. Come back and tap Check.", style = HandsetType.Body, color = HandsetColors.InkPrimary)
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.BgElevated).padding(14.dp)) {
                Text(project.code, style = HandsetType.MonoData, color = HandsetColors.InkPrimary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(enabled = !busy, onClick = onCheck) { Text(if (busy) "Checking…" else "Check") }
                TextButton(onClick = {
                    copyText(context, "Code", project.code)
                }) { Text("Copy code") }
                TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(project.url))) } }) { Text("Open project") }
            }
            DeleteFileNote("You can delete handset.txt as soon as it's confirmed.")
            TextButton(enabled = !busy, onClick = onRemove) { Text("Not mine, remove", color = HandsetColors.DangerLocked) }
        }
    }
}

/** "I made this app" on an app page. */
@Composable
fun ClaimDialog(app: HandsetAppItem, ui: AccountUiState, account: AccountViewModel, onClose: () -> Unit) {
    if (!ui.signedIn) return SignInDialog(ui, account, onClose = { if (!account.state.value.signedIn) onClose() })
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf(false) }
    if (panel) return DevPanelPage(account, onClose)
    HandsetAlertDialog(
        onDismissRequest = onClose,
        containerColor = HandsetColors.BgSurface,
        title = { Text("Did you make ${app.name.removeSuffix("*")}?", style = HandsetType.CardTitle) },
        text = {
            Text(
                error.ifEmpty { "You get a panel with its reviews, GitHub downloads and reported problems, and you can answer reviews. To confirm it's yours, you put a short code in the project." },
                style = HandsetType.Body,
            )
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    runCatching { account.claimApp(app.id) }
                        .onSuccess { panel = true }
                        .onFailure { error = friendlyError(it, "Something went wrong. Try again.") }
                    busy = false
                }
            }) { Text(if (busy) "Adding…" else "Yes, it's mine") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
