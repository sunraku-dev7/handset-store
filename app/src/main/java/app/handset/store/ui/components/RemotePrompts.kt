package app.handset.store.ui.components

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
internal fun PromptBadge(icon: ImageVector, size: Dp = 56.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(HandsetColors.AccentBlue.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = HandsetColors.AccentBlue, modifier = Modifier.size(size / 2))
    }
}

@Composable
private fun PromptTitle(kind: String, title: String) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(kind, style = HandsetType.TileLabel, color = HandsetColors.AccentBlue)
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
            .background(if (chosen) HandsetColors.AccentBlue.copy(alpha = 0.14f) else HandsetColors.BgElevated)
            .border(1.5.dp, if (chosen) HandsetColors.AccentBlue else HandsetColors.BorderHairline, shape)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onChoose)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            if (chosen) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (chosen) HandsetColors.AccentBlue else HandsetColors.InkSecondary,
            modifier = Modifier.size(22.dp),
        )
        Text(text, style = HandsetType.Body, color = HandsetColors.InkPrimary)
    }
}

@Composable
fun RemotePromptDialog(
    prompt: Prompt,
    onVote: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val poll = prompt.type == "poll"
    var choice by rememberSaveable(prompt.id) { mutableStateOf<String?>(null) }
    val openLink = {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(prompt.ctaUrl))) }
        if (!prompt.isBlocking) onDismiss()
    }
    HandsetAlertDialog(
        onDismissRequest = { if (!prompt.isBlocking) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !prompt.isBlocking,
            dismissOnClickOutside = !prompt.isBlocking,
        ),
        containerColor = HandsetColors.BgSurface,
        icon = { PromptBadge(if (poll) Icons.Rounded.Poll else Icons.Rounded.Campaign) },
        title = { PromptTitle(if (poll) "Poll" else "Announcement", prompt.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (prompt.body.isNotBlank()) {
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
                    if (prompt.hasCta) {
                        TextButton(onClick = openLink, modifier = Modifier.fillMaxWidth()) { Text(prompt.ctaLabel.ifBlank { "Open" }) }
                    }
                }
            }
        },
        confirmButton = {
            val close = if (prompt.isBlocking) null else "Not now"
            when {
                // Picking and sending are two steps, so a stray tap is not a vote.
                poll -> PromptButtons("Send vote", { choice?.let(onVote) }, close, onDismiss, enabled = choice != null)
                prompt.hasCta -> PromptButtons(prompt.ctaLabel.ifBlank { "Open" }, openLink, close, onDismiss)
                else -> PromptButtons("Got it", onDismiss, null, onDismiss)
            }
        },
    )
}

@Composable
fun FeedbackDialog(prompt: FeedbackPromptState, onSend: (String) -> Unit, onDismiss: () -> Unit) {
    val strings = LocalStrings.current
    var draft by rememberSaveable(prompt.config.id) { mutableStateOf("") }
    HandsetAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HandsetColors.BgSurface,
        icon = { PromptBadge(Icons.Rounded.RateReview) },
        title = { PromptTitle("Feedback", if (prompt.isManual) strings.sendFeedback else prompt.config.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    prompt.config.question,
                    style = HandsetType.Body,
                    color = HandsetColors.InkSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text(strings.feedbackHint, color = HandsetColors.InkTelemetry) },
                    maxLines = 4,
                    enabled = !prompt.submitting,
                    shape = RoundedCornerShape(HandsetDimens.WellRadius),
                    textStyle = HandsetType.Body,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
                )
                prompt.error?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = HandsetType.BodySmall, color = HandsetColors.DangerLocked)
                }
            }
        },
        confirmButton = {
            PromptButtons(
                primary = if (prompt.submitting) strings.feedbackSending else strings.feedbackSend,
                onPrimary = { onSend(draft) },
                secondary = if (prompt.isManual) strings.cancelLabel else strings.feedbackSkip,
                onSecondary = { if (!prompt.submitting) onDismiss() },
                enabled = !prompt.submitting && draft.isNotBlank(),
            )
        },
    )
}

/** Shown when a download is waiting and the "tap to install" notification cannot appear. */
@Composable
fun NotificationsOffBanner(waitingAppName: String?, onInstall: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var notificationsOn by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose {}
    }
    if (notificationsOn || waitingAppName == null) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = HandsetDimens.ScreenPad, vertical = 6.dp)
            .clip(RoundedCornerShape(HandsetDimens.CardRadius))
            .background(HandsetColors.BgElevated)
            .padding(14.dp),
    ) {
        Text("$waitingAppName is ready to install", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
        Text(
            "Notifications are off, so there is no tap-to-install alert.",
            style = HandsetType.BodySmall,
            color = HandsetColors.InkSecondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onInstall) { Text("Install now") }
            TextButton(onClick = {
                val settings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                runCatching { context.startActivity(settings) }
            }) { Text("Turn on notifications") }
        }
    }
}
