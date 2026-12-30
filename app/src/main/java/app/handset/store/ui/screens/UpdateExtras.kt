package app.handset.store.ui.screens

import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.Icons
import app.handset.store.ui.components.TileAction
import app.handset.store.ui.components.OverflowMenu
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.AppIconWell
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.engine.AppInstallProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.engine.InstalledAppMatch
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalStrings
import kotlinx.coroutines.CancellationException

/** One app with a newer version, and its button. What is done less often sits behind the dots. */
@Composable
fun UpdateRow(
    match: InstalledAppMatch,
    progress: AppInstallProgress,
    onOpen: () -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    menu: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconWell(app = match.app, sizeDp = 48, sharedKey = "upd_icon:${match.app.id}", progress = progress)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                match.app.name.removeSuffix("*"),
                style = HandsetType.CardTitle,
                color = HandsetColors.InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${match.installedVersion.removePrefix("v")} → ${match.latestVersion.removePrefix("v")}",
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
                maxLines = 2,
            )
            if (!match.fitsCopy) {
                Text(
                    "Made by ${match.updatedBy.ifEmpty { "someone else" }}" + if (match.otherKey) " · removes your copy first" else "",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        UpdateButton(match, progress, onInstall, onCancel)
        menu()
    }
}

/** Why an update asks more of the person than usual. */
fun replaceNote(match: InstalledAppMatch): String {
    val from = match.updatedBy.ifEmpty { "someone else" }
    return if (match.otherKey) {
        "This update is made by $from, and your copy is not. Android cannot put one over the other, so your copy and its data are removed first. We ask you before that."
    } else {
        "This update is made by $from. If your copy has to be removed first, we ask you before that."
    }
}

@Composable
fun UpdateButton(match: InstalledAppMatch, progress: AppInstallProgress, onInstall: () -> Unit, onCancel: () -> Unit) {
    val str = LocalStrings.current
    when {
        progress.isActiveDownload -> StoreActionPill(isInstalled = true, progress = progress, onInstall = onInstall, onCancel = onCancel)
        progress is AppInstallProgress.Installing ->
            IosAppActionPill(label = "...", variant = ActionPillVariant.MUTED, progress = progress, enabled = false, onClick = {})
        progress is AppInstallProgress.ReadyToInstall ->
            IosAppActionPill(label = str.btnInstallCached, variant = ActionPillVariant.GET, onClick = onInstall)
        progress is AppInstallProgress.Failed ->
            IosAppActionPill(label = str.btnRetry, variant = ActionPillVariant.GET, onClick = onInstall)
        else -> IosAppActionPill(label = str.btnUpdate, variant = ActionPillVariant.GET, onClick = onInstall)
    }
}

/** "What changed", where updates come from and "Skip", for an app that has an update. */
@Composable
fun UpdateMenu(
    match: InstalledAppMatch,
    loadNotes: suspend (HandsetAppItem) -> String,
    onSkip: (InstalledAppMatch, always: Boolean) -> Unit,
    onChangeSource: (HandsetAppItem) -> Unit,
) {
    val str = LocalStrings.current
    var showNotes by remember(match.app.id) { mutableStateOf(false) }
    var askSkip by remember(match.app.id) { mutableStateOf(false) }
    OverflowMenu(
        listOf(
            TileAction(str.whatChanged, Icons.Rounded.Article) { showNotes = true },
            TileAction("Update source", Icons.Rounded.SwapHoriz) { onChangeSource(match.app) },
            TileAction(str.skipLabel, Icons.Rounded.NotificationsOff) { askSkip = true },
        ),
    )
    if (showNotes) WhatChangedDialog(match.app.copy(version = match.latestVersion), match.latestVersion, loadNotes) { showNotes = false }
    if (askSkip) {
        val name = match.app.name.removeSuffix("*")
        HandsetAlertDialog(
            onDismissRequest = { askSkip = false },
            title = { Text("$name: ${str.skipTitle}", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary) },
            text = {
                Text(
                    str.skipBody,
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = { askSkip = false; onSkip(match, false) }) {
                    Text(str.skipThis, style = HandsetType.Body, color = HandsetColors.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { askSkip = false; onSkip(match, true) }) {
                    Text(str.skipAll, style = HandsetType.Body, color = HandsetColors.InkSecondary)
                }
            },
        )
    }
}

@Composable
fun WhatChangedDialog(
    app: HandsetAppItem,
    version: String,
    load: suspend (HandsetAppItem) -> String,
    onDismiss: () -> Unit,
) {
    var notes by remember(app.id) { mutableStateOf("Looking it up...") }
    LaunchedEffect(app.id) {
        notes = try {
            load(app).ifBlank { "No notes found for this version." }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "Could not load the notes. Check your connection, or try again later."
        }
    }
    HandsetAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${LocalStrings.current.whatChanged} · $version", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(notes, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(LocalStrings.current.closeLabel, style = HandsetType.Body, color = HandsetColors.Accent) } },
    )
}
