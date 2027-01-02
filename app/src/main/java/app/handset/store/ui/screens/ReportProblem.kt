package app.handset.store.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import app.handset.store.ui.AccountViewModel
import app.handset.store.engine.AppInstallProgress
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.remote.HandsetApi
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** "Report a problem" on an app page: the download or the install failed. */
@Composable
fun ReportProblemRow(app: HandsetAppItem, progress: AppInstallProgress, onToast: (String) -> Unit, account: AccountViewModel = viewModel()) {
    if (!HandsetApi.configured) return
    var open by remember(app.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    IosGroupedNavigationRow(title = "Report a problem", onClick = { open = true })
    if (!open) return

    fun send(problem: String) {
        open = false
        // The error on screen, if there is one, says more than the button does.
        val error = (progress as? AppInstallProgress.Failed)?.reason.orEmpty()
        val text = listOf("${app.name.removeSuffix("*")} ${app.version}", problem, error)
            .filter { it.isNotBlank() }.joinToString(" · ")
        scope.launch {
            try {
                account.reportBroken(app.id, text)
                onToast("Report sent. Thank you.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onToast("Could not send the report. Try again later.")
            }
        }
    }

    HandsetAlertDialog(
        onDismissRequest = { open = false },
        title = { Text("What went wrong?", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary) },
        text = {
            Column {
                val ui by account.state.collectAsStateWithLifecycle()
                EarnLine(FIX_POINTS, "once it's fixed", ui, account)
                TextButton(onClick = { send("Won't download") }) { Text("It won't download", style = HandsetType.Body) }
                TextButton(onClick = { send("Won't install") }) { Text("It won't install", style = HandsetType.Body) }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel", style = HandsetType.Body) } },
    )
}
