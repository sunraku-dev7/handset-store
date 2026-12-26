package app.handset.store.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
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
import app.handset.store.data.model.ResolvedReleaseAsset
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.CancellationException

/** "Older versions" on an app page, for when the newest release does not work. */
@Composable
fun OlderVersionsRow(
    appId: String,
    installed: Boolean,
    load: suspend () -> List<ResolvedReleaseAsset>,
    onInstall: (ResolvedReleaseAsset) -> Unit,
    onUninstall: () -> Unit,
) {
    var open by remember(appId) { mutableStateOf(false) }
    IosGroupedNavigationRow(title = "Older versions", onClick = { open = true })
    if (!open) return

    var releases by remember(appId) { mutableStateOf<List<ResolvedReleaseAsset>?>(null) }
    var failed by remember(appId) { mutableStateOf(false) }
    // Android refuses to install over a newer version, so nothing is fetched while one is installed.
    if (!installed) {
        LaunchedEffect(appId) {
            failed = false
            try {
                releases = load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
        }
    }

    HandsetAlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Older versions", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary) },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                val found = releases
                val note = when {
                    installed -> "Android will not install an older version over a newer one. " +
                        "Uninstall the app first. Uninstalling deletes its data."
                    failed -> "Could not load the list. GitHub allows 60 requests an hour, so try again later."
                    found == null -> "Looking for releases..."
                    found.isEmpty() -> "No older release has a file for this phone."
                    else -> null
                }
                if (note != null) {
                    Text(note, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                } else {
                    found.orEmpty().forEach { release ->
                        TextButton(onClick = { open = false; onInstall(release) }) {
                            Text(
                                "${release.versionTag} · ${release.sizeBytes / (1024 * 1024)} MB",
                                style = HandsetType.Body,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (installed) {
                TextButton(onClick = { open = false; onUninstall() }) {
                    Text("Uninstall", style = HandsetType.Body, color = HandsetColors.SignalOrange)
                }
            }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Close", style = HandsetType.Body) } },
    )
}
