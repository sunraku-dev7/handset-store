package app.handset.store.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.repo.sourceLabel
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.knownSize
import app.handset.store.ui.components.knownVersion
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalStrings

/** One build an installed app could get its updates from. [fits] is null when its key is not known. */
data class SourceOption(val app: HandsetAppItem, val fits: Boolean?, val current: Boolean)

data class SourcePrompt(val app: HandsetAppItem, val options: List<SourceOption>)

/** Where the updates of one installed app come from. */
@Composable
fun SourcePicker(prompt: SourcePrompt, onPick: (SourceOption) -> Unit, onDismiss: () -> Unit) {
    var replacing by remember(prompt) { mutableStateOf<SourceOption?>(null) }
    val name = prompt.app.name.removeSuffix("*")
    val asked = replacing
    if (asked != null) {
        HandsetAlertDialog(
            onDismissRequest = { replacing = null },
            title = { Text("Switch to ${sourceLabel(asked.app)}?", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary) },
            text = {
                Text(
                    "It is signed with another key, so Android will not install it over your copy. " +
                        "Your copy has to be uninstalled first, and what it saved on this phone goes with it. Then tap Install on the page that opens.",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = { onPick(asked) }) { Text("Uninstall my copy", style = HandsetType.Body, color = HandsetColors.DangerLocked) }
            },
            dismissButton = {
                TextButton(onClick = { replacing = null }) { Text("Keep it", style = HandsetType.Body, color = HandsetColors.InkPrimary) }
            },
        )
        return
    }
    HandsetAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update $name from", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                prompt.options.forEach { option ->
                    OptionRow(option) { if (option.fits == false) replacing = option else onPick(option) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(LocalStrings.current.cancelLabel, style = HandsetType.Body, color = HandsetColors.InkSecondary) }
        },
    )
}

@Composable
private fun OptionRow(option: SourceOption, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(HandsetColors.BgElevated)
            .then(if (option.current) Modifier.border(1.5.dp, HandsetColors.InkPrimary, shape) else Modifier)
            .selectable(selected = option.current, role = Role.RadioButton, onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(sourceLabel(option.app), style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.weight(1f))
            if (option.current) Text("Used now", style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
        }
        val facts = listOf(knownVersion(option.app), knownSize(option.app)).filter { it.isNotEmpty() }
        if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        val (icon, tint, words) = when (option.fits) {
            true -> Triple(Icons.Rounded.CheckCircle, HandsetColors.TrustVerified, "Updates your copy")
            false -> Triple(Icons.Rounded.SwapHoriz, HandsetColors.TrustUnofficial, "Needs your copy uninstalled first")
            null -> Triple(Icons.Rounded.HelpOutline, HandsetColors.InkSecondary, "Key not known, checked before installing")
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Text(words, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
        }
    }
}
