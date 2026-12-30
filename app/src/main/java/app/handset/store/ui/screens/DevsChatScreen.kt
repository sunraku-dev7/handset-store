package app.handset.store.ui.screens

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.handset.store.data.remote.Prompt
import app.handset.store.data.repo.chatLines
import app.handset.store.ui.DevsChatState
import app.handset.store.ui.components.PromptBadge
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

internal const val DEVS_MESSAGES = "Devs messages"

private val webLink = Regex("""https://[^\s<>"]+[^\s<>".,;:!?)]""")

/** A private talk with the people who make Handset, with their news for everyone in between. */
@Composable
fun DevsChatScreen(
    chat: DevsChatState,
    onFollow: suspend () -> Unit,
    onSend: (words: String, about: Prompt?, onSent: () -> Unit) -> Unit,
    onClose: () -> Unit,
) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { onFollow() } }
    var words by rememberSaveable { mutableStateOf("") }
    var answering by remember { mutableStateOf<Prompt?>(null) }
    // Newest first, in a list that starts at the bottom, so the last message is always in view.
    val lines = remember(chat.messages, chat.news) { chatLines(chat.messages, chat.news).asReversed() }

    val list = rememberLazyListState()
    val newest = lines.firstOrNull()
    // Someone reading further up is left where they are, unless they just wrote something.
    LaunchedEffect(newest) { if (list.firstVisibleItemIndex <= 1 || newest?.message?.mine == true) list.animateScrollToItem(0) }

    FullScreenDialog(onClose) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = HandsetDimens.ScreenPad), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = HandsetColors.InkPrimary)
            }
            Text(DEVS_MESSAGES, style = HandsetType.ScreenTitle, color = HandsetColors.InkPrimary, maxLines = 1)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = list,
            reverseLayout = true,
            contentPadding = PaddingValues(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (lines.isEmpty()) item("empty") { Empty(Modifier.fillParentMaxSize()) }
            items(lines, key = { line -> line.message?.id ?: "news:${line.news?.id}" }) { line ->
                line.message?.let { Bubble(it.body, it.at, mine = it.mine, about = it.about) }
                line.news?.let { news -> News(news, line.at) { answering = news } }
            }
        }
        if (chat.error.isNotBlank()) {
            Text(
                chat.error,
                style = HandsetType.BodySmall,
                color = HandsetColors.DangerLocked,
                modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad),
            )
        }
        answering?.let { news ->
            Row(Modifier.fillMaxWidth().padding(start = HandsetDimens.ScreenPad, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Replying to ${news.title}",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { answering = null }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Don't reply to this", tint = HandsetColors.InkSecondary)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = HandsetDimens.ScreenPad, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = words,
                onValueChange = { words = it.take(2000) },
                placeholder = { Text("Write to the devs") },
                textStyle = HandsetType.Body,
                shape = RoundedCornerShape(HandsetDimens.CardRadius),
                maxLines = 5,
                modifier = Modifier.weight(1f),
            )
            val ready = words.isNotBlank() && !chat.sending
            IconButton(
                enabled = ready,
                onClick = {
                    onSend(words, answering) {
                        words = ""
                        answering = null
                    }
                },
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send",
                    tint = if (ready) HandsetColors.Accent else HandsetColors.InkTelemetry,
                )
            }
        }
    }
}

@Composable
private fun Empty(modifier: Modifier) {
    Column(
        modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        PromptBadge(Icons.Rounded.Campaign, 72.dp)
        Text("Say hello", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
        Text(
            "Ask, suggest or report anything. Only the people who make Handset can read it, and they answer here. " +
                "Your phone model and app version go with it.",
            style = HandsetType.Body,
            color = HandsetColors.InkSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Bubble(words: String, at: Long, mine: Boolean, about: String) {
    val ink = if (mine) HandsetColors.OnAccent else HandsetColors.InkPrimary
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(HandsetDimens.CardRadius))
                .background(if (mine) HandsetColors.Accent else HandsetColors.BgElevated)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            if (about.isNotBlank()) {
                Text("About: $about", style = HandsetType.BodySmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            SelectionContainer { Text(linked(words, ink), style = HandsetType.Body, color = ink) }
        }
        When(at)
    }
}

@Composable
private fun News(news: Prompt, at: Long, onReply: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(HandsetDimens.CardRadius))
                .background(HandsetColors.BgElevated)
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("To everyone", style = HandsetType.TileLabel, color = HandsetColors.Accent)
            Text(news.title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
            if (news.body.isNotBlank()) {
                Text(linked(news.body, HandsetColors.Accent), style = HandsetType.Body, color = HandsetColors.InkSecondary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(onClick = onReply, contentPadding = PaddingValues(0.dp)) { Text("Reply", color = HandsetColors.Accent) }
                if (news.hasCta) {
                    TextButton(
                        onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(news.ctaUrl))) } },
                        contentPadding = PaddingValues(0.dp),
                    ) { Text(news.ctaLabel.ifBlank { "Open" }, color = HandsetColors.Accent) }
                }
            }
        }
        // Older ones only know their day.
        When(at, withClock = news.sentAt > 0)
    }
}

@Composable
private fun When(at: Long, withClock: Boolean = true) {
    if (at <= 0) return
    Text(
        DateUtils.formatDateTime(
            LocalContext.current,
            at,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or if (withClock) DateUtils.FORMAT_SHOW_TIME else 0,
        ),
        style = HandsetType.BodySmall,
        color = HandsetColors.InkTelemetry,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

private fun linked(words: String, tint: Color): AnnotatedString = buildAnnotatedString {
    var done = 0
    val look = TextLinkStyles(SpanStyle(color = tint, textDecoration = TextDecoration.Underline))
    for (found in webLink.findAll(words)) {
        append(words, done, found.range.first)
        withLink(LinkAnnotation.Url(found.value, look)) { append(found.value) }
        done = found.range.last + 1
    }
    append(words, done, words.length)
}
