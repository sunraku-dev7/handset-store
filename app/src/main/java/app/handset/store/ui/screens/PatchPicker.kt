package app.handset.store.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.PatchChoice
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalStrings

/** Every maker's build of one app. Only people who switched on choosing patches get to see it. */
@Composable
fun PatchPicker(app: HandsetAppItem, onPick: (PatchChoice) -> Unit, onDismiss: () -> Unit) {
    val str = LocalStrings.current
    val name = app.name.removeSuffix("*").removeSuffix(" Morphe")
    HandsetAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$name: ${str.patchChoose}", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary) },
        text = {
            Column(
                Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                app.patchChoices.forEachIndexed { index, choice ->
                    ChoiceRow(choice, ourPick = index == 0, onClick = { onPick(choice) })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(str.cancelLabel, style = HandsetType.Body, color = HandsetColors.InkSecondary) }
        },
    )
}

/** Asks to install the small app this one signs in through, in words that do not need explaining. */
@Composable
fun HelperDialog(app: HandsetAppItem, helper: HandsetAppItem, onAnswer: (withHelper: Boolean) -> Unit, onDismiss: () -> Unit) {
    val str = LocalStrings.current
    HandsetAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("${app.name.removeSuffix("*")} + ${helper.name}", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
        },
        text = { Text(str.helperBody.format(helper.name), style = HandsetType.BodySmall, color = HandsetColors.InkSecondary) },
        confirmButton = {
            TextButton(onClick = { onAnswer(true) }) { Text(str.helperBoth, style = HandsetType.Body, color = HandsetColors.Accent) }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(false) }) { Text(str.helperOnlyApp, style = HandsetType.Body, color = HandsetColors.InkSecondary) }
        },
    )
}

@Composable
internal fun ChoiceRow(choice: PatchChoice, ourPick: Boolean, onClick: (() -> Unit)?) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(HandsetColors.BgElevated)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(choice.by, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.weight(1f))
            if (ourPick) Text(LocalStrings.current.usualLabel, style = HandsetType.BodySmall, color = HandsetColors.Accent)
        }
        Text(whatItChanges(choice), style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        Text(
            listOfNotNull(choice.version.ifBlank { null }, choice.bytes.takeIf { it > 0 }?.let { "${it / (1024 * 1024)} MB" }).joinToString(" · "),
            style = HandsetType.BodySmall,
            color = HandsetColors.InkSecondary,
        )
    }
}

/** The first patches by name, and how many others there are. */
internal fun whatItChanges(choice: PatchChoice): String {
    val named = choice.patches.take(4)
    val rest = choice.patches.size - named.size + choice.more
    return named.joinToString(", ") + if (rest > 0) " and $rest more" else ""
}
