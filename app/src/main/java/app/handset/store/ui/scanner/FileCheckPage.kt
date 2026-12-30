package app.handset.store.ui.scanner

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.remote.friendlyError
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.data.repo.sizeLabel
import app.handset.store.engine.ApkDownloadManager
import app.handset.store.engine.FileCheck
import app.handset.store.engine.FileVerdict
import app.handset.store.engine.sha256
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.components.IosSectionTitle
import app.handset.store.ui.components.WideButton
import app.handset.store.ui.screens.DialogHeader
import app.handset.store.ui.screens.FormField
import app.handset.store.ui.screens.PaddedCard
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val KEY_PAGE = "https://www.virustotal.com/gui/my-apikey"

private sealed interface Check {
    data object NotYet : Check
    data class Running(val what: String, val share: Float? = null) : Check

    /** VirusTotal has never seen the file, so only sending it gives an answer. */
    data class NeverSeen(val file: File, val sha256: String) : Check
    data class Answered(val verdict: FileVerdict) : Check
    data class Stopped(val why: String) : Check
}

/** What security companies say about an app's file. Nothing but its SHA-256 is sent until the user agrees to more. */
@Composable
fun FileCheckPage(
    app: HandsetAppItem,
    savedKey: String,
    repo: CatalogRepository,
    downloader: ApkDownloadManager,
    onSaveKey: (String) -> Unit,
    onClose: () -> Unit,
    onToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var check by remember(app.id) { mutableStateOf<Check>(Check.NotYet) }

    fun run(work: suspend () -> Check) {
        scope.launch {
            check = try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                Check.Stopped(friendlyError(failed, "The check did not work. Try again."))
            }
        }
    }

    fun start() = run {
        check = Check.Running("Getting the file ready")
        val file = fileOf(context, app, repo, downloader) { check = Check.Running("Downloading the app to check it", it) }
        check = Check.Running("Asking VirusTotal")
        val sha256 = withContext(Dispatchers.IO) { file.sha256() }
        FileCheck(savedKey).known(sha256)?.let(Check::Answered) ?: Check.NeverSeen(file, sha256)
    }

    fun send(unseen: Check.NeverSeen) = run {
        check = Check.Running("Sending the file. The answer can take a few minutes, so keep this page open.")
        Check.Answered(FileCheck(savedKey).send(unseen.file, unseen.sha256))
    }

    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(HandsetColors.BgChassis).safeDrawingPadding()) {
        DialogHeader("Virus check", onClose)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (savedKey.isBlank()) {
                KeyCard(onSaveKey) { links.openUri(KEY_PAGE) }
                return@Column
            }
            when (val now = check) {
                Check.NotYet -> Said("Is ${app.name.removeSuffix("*")} safe?", "VirusTotal asks about 70 security companies. We send it the file's fingerprint, not the file.") {
                    WideButton("Check now", ::start)
                }
                is Check.Running -> Said(now.what) {
                    val line = Modifier.fillMaxWidth()
                    val share = now.share
                    if (share == null) {
                        LinearProgressIndicator(line, color = HandsetColors.Accent, trackColor = HandsetColors.BgElevated)
                    } else {
                        LinearProgressIndicator({ share }, line, color = HandsetColors.Accent, trackColor = HandsetColors.BgElevated)
                    }
                }
                is Check.NeverSeen -> Said(
                    "Nobody has checked this file yet",
                    "Send it to VirusTotal and the companies will look at it. They keep a copy. The upload is ${sizeLabel(now.file.length())}.",
                ) { WideButton("Send the file", { send(now) }) }
                is Check.Answered -> Answer(
                    now.verdict,
                    onOpen = { links.openUri(now.verdict.page) },
                    onCopy = {
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SHA-256", now.verdict.sha256))
                        onToast("Fingerprint copied")
                    },
                )
                is Check.Stopped -> Said("No answer", now.why) { WideButton("Try again", ::start) }
            }
            if (check !is Check.Running) {
                TextButton({ check = Check.NotYet; onSaveKey("") }, Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
                    Text("Use another key", color = HandsetColors.InkSecondary)
                }
            }
        }
    }
}

@Composable
private fun KeyCard(onSave: (String) -> Unit, onGetKey: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    Said("You need a free VirusTotal key", "Make an account on their site and copy the key from your profile. It stays on this phone.") {
        FormField("VirusTotal key", typed, { typed = it }, password = true)
        WideButton("Save key", { onSave(typed.trim()) }, enabled = typed.isNotBlank())
        TextButton(onGetKey, Modifier.fillMaxWidth()) { Text("Get a key", color = HandsetColors.Accent) }
    }
}

@Composable
private fun Answer(verdict: FileVerdict, onOpen: () -> Unit, onCopy: () -> Unit) {
    val sure = verdict.alarms.count { it.sure }
    val (title, meaning, color) = when {
        verdict.asked == 0 -> Triple("No answer yet", "The companies are still looking at this file. Check again later.", HandsetColors.InkPrimary)
        verdict.alarms.isEmpty() -> Triple("Nothing found", "None of ${verdict.asked} security companies found a problem.", HandsetColors.TrustVerified)
        // A patched app often trips one or two scanners, because it was changed after its maker signed it.
        sure < 4 -> Triple(
            "${verdict.alarms.size} of ${verdict.asked} warn about it",
            "A few warnings are common for patched apps and are often wrong. Read what they say before you install it.",
            HandsetColors.TrustUnofficial,
        )
        else -> Triple("$sure of ${verdict.asked} call it harmful", "We would not install this file.", HandsetColors.DangerLocked)
    }
    Said(title, meaning, color)
    if (verdict.alarms.isNotEmpty()) {
        IosSectionTitle("Who warns")
        IosGroupedCard(Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
            verdict.alarms.forEachIndexed { index, alarm ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp), color = HandsetColors.BorderHairline)
                Fact(alarm.company, alarm.found.ifBlank { if (alarm.sure) "Harmful" else "Suspicious" })
            }
        }
    }
    IosGroupedCard(Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
        IosGroupedNavigationRow(title = "Full report on VirusTotal", onClick = onOpen)
        IosGroupedNavigationRow(title = "Copy the file's fingerprint", showChevron = false, showDivider = false, onClick = onCopy)
    }
}

@Composable
private fun Said(title: String, text: String = "", color: Color = HandsetColors.InkPrimary, more: @Composable ColumnScope.() -> Unit = {}) {
    PaddedCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Line(title, HandsetType.CardTitle, color)
            if (text.isNotEmpty()) Line(text, HandsetType.Body, HandsetColors.InkSecondary)
            more()
        }
    }
}

@Composable
private fun Line(text: String, style: TextStyle, color: Color) = Text(text, style = style, color = color)
