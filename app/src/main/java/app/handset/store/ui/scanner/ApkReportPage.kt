package app.handset.store.ui.scanner

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.remote.friendlyError
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.data.repo.sizeLabel
import app.handset.store.engine.ApkDownloadManager
import app.handset.store.engine.ApkReader
import app.handset.store.engine.ApkReport
import app.handset.store.engine.SplitArchiveEngine
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosSectionTitle
import app.handset.store.ui.components.WideButton
import app.handset.store.ui.screens.DialogHeader
import app.handset.store.ui.screens.PaddedCard
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What is inside an app's file, read on the phone. */
@Composable
fun ApkReportPage(app: HandsetAppItem, repo: CatalogRepository, downloader: ApkDownloadManager, onClose: () -> Unit) {
    val context = LocalContext.current
    var report by remember(app.id) { mutableStateOf<ApkReport?>(null) }
    var trouble by remember(app.id) { mutableStateOf("") }
    var downloaded by remember(app.id) { mutableFloatStateOf(0f) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(app.id, attempt) {
        trouble = ""
        try {
            val file = fileOf(context, app, repo, downloader) { downloaded = it }
            report = withContext(Dispatchers.IO) {
                SplitArchiveEngine.withApks(context, file) { ApkReader.read(context, it.first()) }
            } ?: error("This file could not be read. It may be damaged.")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            trouble = friendlyError(failed, "This app could not be read.")
        }
    }

    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(HandsetColors.BgChassis).safeDrawingPadding()) {
        DialogHeader("Inside ${app.name.removeSuffix("*")}", onClose)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            val found = report
            when {
                found != null -> Findings(context, found)
                trouble.isNotEmpty() -> PaddedCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(trouble, style = HandsetType.Body, color = HandsetColors.InkPrimary)
                        WideButton("Try again", { attempt++ })
                    }
                }
                else -> PaddedCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val waiting = downloaded > 0f && downloaded < 1f
                        Text(if (waiting) "Downloading the app to look inside" else "Looking inside", style = HandsetType.Body, color = HandsetColors.InkPrimary)
                        val line = Modifier.fillMaxWidth()
                        if (waiting) {
                            LinearProgressIndicator({ downloaded }, line, color = HandsetColors.Accent, trackColor = HandsetColors.BgElevated)
                        } else {
                            LinearProgressIndicator(line, color = HandsetColors.Accent, trackColor = HandsetColors.BgElevated)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Findings(context: Context, report: ApkReport) {
    val problems = listOfNotNull(
        "It has no version for this phone's processor.".takeIf { !report.fitsThisPhone },
        "It may not open on newer phones that use 16 KB memory pages.".takeIf { report.largePages == false },
        "This is a test build. Other apps can look into it.".takeIf { report.testBuild },
    )
    if (problems.isNotEmpty()) {
        PaddedCard { problems.forEach { Text(it, style = HandsetType.Body, color = HandsetColors.TrustUnofficial) } }
    }

    Rows(
        "Companies inside",
        report.trackers.map { it.name to it.purpose },
        empty = "We found no ads or tracking kits we know.",
    )
    val (new, old) = report.asks.partition { it.new }
    if (new.isNotEmpty()) Rows("New: it will also ask for", new.map { it.words to "" })
    val (personal, ordinary) = old.partition { it.personal }
    Rows("Can ask for", personal.map { it.words to "" }, empty = "Nothing personal.")
    if (ordinary.isNotEmpty()) Rows("Gets without asking", ordinary.map { it.words to "" })
    Rows("What takes the space", report.weight.map { (what, bytes) -> what to sizeLabel(bytes) })
    Rows(
        "About the file",
        listOf(
            "Package" to report.packageName.ifBlank { context.packageName },
            "Version" to report.version,
            "Works on" to "Android ${ApkReader.androidVersion(report.needsAndroid)} and newer",
            "Made for" to "Android ${ApkReader.androidVersion(report.madeForAndroid)}",
            "Processors" to report.processors.joinToString().ifEmpty { "All" },
            "Built with" to report.builtWith.joinToString(),
        ).filter { it.second.isNotBlank() },
    )
    report.signer?.let {
        IosSectionTitle("Signed with")
        PaddedCard { Text(it, style = HandsetType.MonoData, color = HandsetColors.InkSecondary) }
    }
}

@Composable
private fun Rows(title: String, rows: List<Pair<String, String>>, empty: String = "") {
    IosSectionTitle(title, Modifier.padding(top = 14.dp))
    if (rows.isEmpty()) {
        PaddedCard { Text(empty, style = HandsetType.Body, color = HandsetColors.TrustVerified) }
        return
    }
    IosGroupedCard(Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
        rows.forEachIndexed { index, (name, value) ->
            if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp), color = HandsetColors.BorderHairline)
            Fact(name, value)
        }
    }
}

/** A name with what is known about it below. Both may take several lines. */
@Composable
internal fun Fact(name: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(name, style = HandsetType.Body, color = HandsetColors.InkPrimary)
        if (value.isNotEmpty()) Text(value, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
    }
}
