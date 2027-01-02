package app.handset.store.ui.components

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.Close
import android.content.SharedPreferences
import android.content.Context
import app.handset.store.ui.theme.LocalStrings
import app.handset.store.data.model.FeedbackPromptState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Alignment
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Button
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Poll
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import app.handset.store.data.remote.PromptButton
import coil3.compose.AsyncImage
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.handset.store.data.remote.Prompt
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

/** The round mark over a popup, so its kind is clear before reading it. */
@Composable
internal fun PromptBadge(icon: ImageVector, size: Dp = 56.dp, fill: Color? = null, ink: Color = HandsetColors.Accent) {
    Box(
        Modifier.size(size).clip(CircleShape).background(fill ?: HandsetColors.Accent.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (fill == null) HandsetColors.Accent else ink, modifier = Modifier.size(size / 2))
    }
}

@Composable
private fun PromptTitle(kind: String, title: String, kindColor: Color = HandsetColors.Accent) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(kind, style = HandsetType.TileLabel, color = kindColor)
        Text(title, style = HandsetType.PostTitle, color = HandsetColors.InkPrimary, textAlign = TextAlign.Center)
    }
}

/** One wide main button, with the way out under it. */
@Composable
private fun PromptButtons(primary: String, onPrimary: () -> Unit, secondary: String?, onSecondary: () -> Unit, enabled: Boolean = true) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Button(onClick = onPrimary, enabled = enabled, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(primary) }
        if (secondary != null) {
            TextButton(onClick = onSecondary, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text(secondary, color = HandsetColors.InkSecondary)
            }
        }
    }
}

@Composable
private fun PollChoice(text: String, chosen: Boolean, onChoose: () -> Unit) {
    val shape = RoundedCornerShape(HandsetDimens.WellRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (chosen) HandsetColors.Accent.copy(alpha = 0.14f) else HandsetColors.BgElevated)
            .border(1.5.dp, if (chosen) HandsetColors.Accent else HandsetColors.BorderHairline, shape)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onChoose)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            if (chosen) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (chosen) HandsetColors.Accent else HandsetColors.InkSecondary,
            modifier = Modifier.size(22.dp),
        )
        Text(text, style = HandsetType.Body, color = HandsetColors.InkPrimary)
    }
}

/** Its buttons, the first one filled, with the way out under them unless one of them already closes it. */
@Composable
private fun PromptActions(buttons: List<PromptButton>, close: String?, fill: Color, ink: Color, onGo: (String) -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val filled = ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink)
        val wide = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        buttons.forEachIndexed { i, button ->
            if (i == 0) {
                Button(onClick = { onGo(button.to) }, colors = filled, modifier = wide) { Text(button.label, textAlign = TextAlign.Center) }
            } else {
                FilledTonalButton(onClick = { onGo(button.to) }, modifier = wide) { Text(button.label, textAlign = TextAlign.Center) }
            }
        }
        when {
            close == null || buttons.any { it.to == "close" } -> Unit
            buttons.isEmpty() -> Button(onClick = onClose, colors = filled, modifier = wide) { Text(close) }
            else -> TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(close, color = HandsetColors.InkSecondary) }
        }
    }
}

@Composable
private fun PromptPicture(prompt: Prompt, tallest: Dp, onFail: () -> Unit, onTap: (() -> Unit)?) {
    AsyncImage(
        model = prompt.picture,
        contentDescription = prompt.title,
        contentScale = ContentScale.Fit,
        onError = { onFail() },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 96.dp, max = tallest)
            .clip(RoundedCornerShape(HandsetDimens.WellRadius))
            .then(if (onTap == null) Modifier else Modifier.clickable(onClick = onTap)),
    )
}

/** [onGo] gets where a button leads, or "close". */
@Composable
fun RemotePromptDialog(
    prompt: Prompt,
    onVote: (String) -> Unit,
    onGo: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val poll = prompt.type == "poll"
    var choice by rememberSaveable(prompt.id) { mutableStateOf<String?>(null) }
    // Without its picture a pop-up still has its words.
    var failed by remember(prompt.picture) { mutableStateOf(false) }
    val pictured = prompt.layout != "badge" && prompt.picture.startsWith("https://") && !failed
    val onlyPicture = pictured && prompt.layout == "picture"
    val buttons = prompt.actions
    val own = HandsetColors.cardNamed(prompt.color)
    val fill = own ?: HandsetColors.Accent
    val ink = own?.let(HandsetColors::cardInk) ?: HandsetColors.OnAccent
    val close = if (prompt.isBlocking) null else prompt.closeLabel.ifBlank { if (poll || buttons.isNotEmpty()) "Not now" else "Got it" }
    val screen = LocalConfiguration.current.screenHeightDp.dp
    HandsetAlertDialog(
        onDismissRequest = { if (!prompt.isBlocking) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !prompt.isBlocking,
            dismissOnClickOutside = !prompt.isBlocking,
        ),
        containerColor = HandsetColors.BgSurface,
        icon = {
            if (pictured) {
                PromptPicture(prompt, screen * if (onlyPicture) 0.5f else 0.28f, { failed = true }, buttons.firstOrNull()?.takeIf { onlyPicture }?.let { { onGo(it.to) } })
            } else {
                PromptBadge(if (poll) Icons.Rounded.Poll else Icons.Rounded.Campaign, fill = own, ink = ink)
            }
        },
        title = if (onlyPicture) null else ({
            PromptTitle(
                prompt.label.ifBlank { if (poll) "Poll" else "Announcement" },
                prompt.title,
                if (own == null) HandsetColors.Accent else HandsetColors.InkSecondary,
            )
        }),
        text = if (onlyPicture && !poll || prompt.body.isBlank() && !poll) null else ({
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (prompt.body.isNotBlank() && !onlyPicture) {
                    Text(
                        prompt.body,
                        style = HandsetType.Body,
                        color = HandsetColors.InkSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (poll) {
                    prompt.options.forEach { option -> PollChoice(option, choice == option) { choice = option } }
                    buttons.forEach { button ->
                        TextButton(onClick = { onGo(button.to) }, modifier = Modifier.fillMaxWidth()) { Text(button.label) }
                    }
                }
            }
        }),
        confirmButton = {
            // Picking and sending are two steps, so a stray tap is not a vote.
            if (poll) PromptButtons("Send vote", { choice?.let(onVote) }, close, onDismiss, enabled = choice != null)
            else PromptActions(buttons, close, fill, ink, onGo, onDismiss)
        },
    )
}

internal val FEEDBACK_TOPICS = listOf("New feature", "Design")

/** One line of text, as the dashboard lists it: the topic first, the name to credit last. */
internal fun feedbackMessage(topic: String, text: String, credit: String): String =
    "[$topic] ${text.trim()}" + credit.trim().let { if (it.isEmpty()) "" else "\nCredit: $it" }

@Composable
private fun TopicChip(name: String, chosen: Boolean, modifier: Modifier, onChoose: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(HandsetDimens.WellRadius))
            .background(if (chosen) HandsetColors.Accent else HandsetColors.BgElevated)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onChoose)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(name, style = HandsetType.TileLabel, color = if (chosen) HandsetColors.OnAccent else HandsetColors.InkPrimary, textAlign = TextAlign.Center)
    }
}

@Composable
fun FeedbackDialog(prompt: FeedbackPromptState, username: String, onSend: (String) -> Unit, onDismiss: () -> Unit) {
    val strings = LocalStrings.current
    var draft by rememberSaveable(prompt.config.id) { mutableStateOf("") }
    var topic by rememberSaveable(prompt.config.id) { mutableStateOf(FEEDBACK_TOPICS[0]) }
    var credit by rememberSaveable(prompt.config.id) { mutableStateOf(username) }
    HandsetAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HandsetColors.BgSurface,
        icon = { PromptBadge(Icons.Rounded.RateReview) },
        title = { if (prompt.join) PromptTitle("Hall of credits", "What would you add or change?") else PromptTitle("Feedback", "What should we add?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FEEDBACK_TOPICS.forEach { name -> TopicChip(name, topic == name, Modifier.weight(1f)) { topic = name } }
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(3500) },
                    label = {
                        Text(
                            when (topic) {
                                FEEDBACK_TOPICS[0] -> "Your idea"
                                else -> "What looks wrong, and where"
                            },
                        )
                    },
                    maxLines = 4,
                    enabled = !prompt.submitting,
                    shape = RoundedCornerShape(HandsetDimens.WellRadius),
                    textStyle = HandsetType.Body,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
                )
                OutlinedTextField(
                    value = credit,
                    onValueChange = { credit = it.take(40) },
                    label = { Text(if (prompt.join) "Your name for the credits" else "Username for credits (optional)") },
                    supportingText = if (prompt.join) ({ Text("Leave it empty and we show your phone model instead.", style = HandsetType.BodySmall) }) else null,
                    singleLine = true,
                    enabled = !prompt.submitting,
                    shape = RoundedCornerShape(HandsetDimens.WellRadius),
                    textStyle = HandsetType.Body,
                    modifier = Modifier.fillMaxWidth(),
                )
                prompt.error?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = HandsetType.BodySmall, color = HandsetColors.DangerLocked)
                }
            }
        },
        confirmButton = {
            PromptButtons(
                primary = if (prompt.submitting) strings.feedbackSending else strings.feedbackSend,
                onPrimary = { onSend(feedbackMessage(topic, draft, credit)) },
                secondary = if (prompt.isManual) strings.cancelLabel else strings.feedbackSkip,
                onSecondary = { if (!prompt.submitting) onDismiss() },
                enabled = !prompt.submitting && draft.isNotBlank(),
            )
        },
    )
}

/** Remembers what the person already said about notifications, so they are asked only once. */
internal fun notificationChoices(context: Context): SharedPreferences =
    context.getSharedPreferences("notifications", Context.MODE_PRIVATE)

/** Shown when a download is waiting and the "tap to install" notification cannot appear. */
@Composable
fun NotificationsOffBanner(waitingAppName: String?, onInstall: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var notificationsOn by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose {}
    }
    val choices = remember { notificationChoices(context) }
    // Closing it once is a no to notifications; later downloads are only announced, not nagged about.
    var declined by remember { mutableStateOf(choices.getBoolean("declined", false)) }
    var closedFor by rememberSaveable { mutableStateOf("") }
    if (notificationsOn || waitingAppName == null || waitingAppName == closedFor) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = HandsetDimens.ScreenPad, vertical = 6.dp)
            .clip(RoundedCornerShape(HandsetDimens.CardRadius))
            .background(HandsetColors.BgElevated)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$waitingAppName is ready to install",
                style = HandsetType.CardTitle,
                color = HandsetColors.InkPrimary,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = {
                closedFor = waitingAppName
                declined = true
                choices.edit().putBoolean("declined", true).apply()
            }) { Icon(Icons.Rounded.Close, contentDescription = "Close", tint = HandsetColors.InkSecondary) }
        }
        if (!declined) {
            Text(
                "Notifications are off, so there is no tap-to-install alert.",
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onInstall) { Text("Install now") }
            if (!declined) {
                TextButton(onClick = {
                    val settings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    runCatching { context.startActivity(settings) }
                }) { Text("Turn on notifications") }
            }
        }
    }
}
