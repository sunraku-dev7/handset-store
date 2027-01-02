package app.handset.store.ui.screens

import app.handset.store.ui.theme.LocalStrings
import app.handset.store.ui.components.PromptBadge
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material.icons.rounded.Poll
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.RoundedCornerShape
import coil3.compose.AsyncImage
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.handset.store.data.remote.Prompt
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Everything announced lately, newest first, with the ones not seen before on top. */
@Composable
fun AnnouncementsScreen(prompts: List<Prompt>, fresh: Set<String>, voted: Set<String>, onVote: (Prompt) -> Unit, onGo: (String) -> Unit, onClose: () -> Unit) {
    val (new, earlier) = prompts.asReversed().partition { it.id in fresh }
    FullScreenDialog(onClose) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = HandsetDimens.ScreenPad), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = HandsetColors.InkPrimary)
            }
            Text(LocalStrings.current.announcementsTitle, style = HandsetType.ScreenTitle, color = HandsetColors.InkPrimary, maxLines = 1)
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (prompts.isEmpty()) {
                item("empty") {
                    Column(
                        Modifier.fillParentMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    ) {
                        PromptBadge(Icons.Rounded.Notifications, 72.dp)
                        Text("You're all caught up", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                        Text(
                            "News from the people who make Handset shows up here.",
                            style = HandsetType.Body,
                            color = HandsetColors.InkSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            section("New", new, voted, onVote, onGo)
            section(if (new.isEmpty()) null else "Earlier", earlier, voted, onVote, onGo)
        }
    }
}

private fun LazyListScope.section(label: String?, prompts: List<Prompt>, voted: Set<String>, onVote: (Prompt) -> Unit, onGo: (String) -> Unit) {
    if (prompts.isEmpty()) return
    if (label != null) {
        item(label) {
            Text(
                label,
                style = HandsetType.TileLabel,
                color = HandsetColors.InkSecondary,
                modifier = Modifier.padding(start = HandsetDimens.ScreenPad, top = 16.dp, bottom = 4.dp),
            )
        }
    }
    items(prompts, key = { it.id }) { AnnouncementCard(it, it.id in voted, onVote, onGo) }
}

@Composable
private fun AnnouncementCard(prompt: Prompt, answered: Boolean, onVote: (Prompt) -> Unit, onGo: (String) -> Unit) {
    val poll = prompt.type == "poll"
    PaddedCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PromptBadge(if (poll) Icons.Rounded.Poll else Icons.Rounded.Campaign, 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    listOfNotNull(if (poll) "Poll" else "Message", day(prompt.createdAt)).joinToString(" · "),
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
                Text(prompt.title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                if (prompt.body.isNotBlank()) {
                    Text(prompt.body, style = HandsetType.Body, color = HandsetColors.InkSecondary)
                }
            }
        }
        if (prompt.picture.isNotBlank()) {
            AsyncImage(
                model = prompt.picture,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(max = 220.dp).clip(RoundedCornerShape(HandsetDimens.WellRadius)),
            )
        }
        if (poll && answered) {
            Text("You voted", style = HandsetType.Body, color = HandsetColors.InkSecondary, modifier = Modifier.padding(top = 12.dp))
        } else if (poll) {
            Button(onClick = { onVote(prompt) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp)) {
                Text("Vote")
            }
        }
        prompt.actions.filter { it.to != "close" }.forEach { button ->
            FilledTonalButton(
                onClick = { onGo(button.to) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp),
            ) { Text(button.label) }
        }
    }
}

private fun day(createdAt: String): String? =
    runCatching { LocalDate.parse(createdAt).format(DateTimeFormatter.ofPattern("d MMM")) }.getOrNull()
