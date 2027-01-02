package app.handset.store.ui.screens

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.data.local.RadarRepoEntity
import app.handset.store.data.repo.FileApp
import app.handset.store.data.repo.Lookup
import app.handset.store.data.repo.SideloadReport
import app.handset.store.data.repo.UpdateSource
import app.handset.store.engine.InstalledAppMatch
import app.handset.store.ui.components.WideButton
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType

private enum class Found { READY, CURRENT, LOOKING, KEPT, MISSING }

private class Entry(val app: FileApp, val found: Found, val detail: String, val source: UpdateSource? = null)

/** Every app that came from a browser, a chat or a friend, and where each gets its updates. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SideloadSheet(
    report: SideloadReport,
    /** What the store and Radar know about apps on the phone, by package. */
    kept: Map<String, InstalledAppMatch>,
    inRadar: Set<String>,
    onLookOnGithub: suspend (List<Pair<FileApp, String>>, (FileApp, Lookup) -> Unit) -> Unit,
    onLookUp: suspend (url: String, includePre: Boolean, assetFilter: String) -> RadarRepoEntity?,
    onAddRepo: (url: String, name: String, pkg: String, includePre: Boolean, assetFilter: String?) -> Unit,
    onFollow: (List<UpdateSource>) -> Unit,
    onClose: () -> Unit,
) {
    val answers = remember(report) { mutableStateMapOf<String, Lookup>() }
    var skipped by remember(report) { mutableStateOf(emptySet<String>()) }
    var attempt by remember(report) { mutableIntStateOf(if (report.online) 1 else 0) }
    var linking by remember(report) { mutableStateOf<FileApp?>(null) }
    LaunchedEffect(report, attempt) {
        if (attempt == 0) return@LaunchedEffect
        val open = report.unknown.filter { answers[it.first.packageName].let { said -> said == null || said == Lookup.Unreached } }
        open.forEach { answers -= it.first.packageName }
        onLookOnGithub(open) { app, answer -> answers[app.packageName] = answer }
    }

    // What is found goes into Radar by itself. Only an app that was taken out of Radar before can still be picked.
    fun followable(source: UpdateSource): Entry {
        val added = source.app.packageName in inRadar
        val place = if (added) "In your Radar" else source.place
        return Entry(
            source.app,
            if (source.hasUpdate) Found.READY else if (added) Found.KEPT else Found.CURRENT,
            if (source.hasUpdate) "${versionStep(source.app.version, source.latest)} · $place" else "Up to date · $place",
            source.takeIf { !added },
        )
    }
    val rows = (
        report.sources.map(::followable) + report.inStore.map { app ->
            val match = kept[app.packageName]
            val place = if (app.packageName in inRadar) "In your Radar" else "In the store"
            Entry(app, Found.KEPT, if (match?.hasUpdate == true) "${versionStep(app.version, match.latestVersion)} · $place" else place)
        } + report.unknown.map { (app, _) ->
            val answer = answers[app.packageName]
            if (answer !is Lookup.Found && app.packageName in inRadar) return@map Entry(app, Found.KEPT, "In your Radar")
            when (answer) {
                is Lookup.Found -> followable(answer.source)
                Lookup.None -> Entry(app, Found.MISSING, "No project found with the same key")
                Lookup.Unreached -> Entry(app, Found.MISSING, "GitHub did not answer")
                null -> Entry(app, Found.LOOKING, if (attempt == 0) "Version ${app.version}" else "Checking…")
            }
        }
        ).sortedWith(compareBy({ it.found }, { it.app.name.lowercase() }))
    val sources = rows.mapNotNull { it.source }
    val picked = sources.filter { it.app.packageName !in skipped }
    val waiting = rows.count { it.found == Found.LOOKING }
    val looking = attempt > 0 && waiting > 0

    // The list holds on to the row on top, which would leave the apps found later out of sight above it.
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var moved by remember(report) { mutableStateOf(false) }
    if (dragged) moved = true
    LaunchedEffect(rows.map { it.app.packageName }) { if (!moved) list.requestScrollToItem(0) }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = HandsetColors.BgSurface,
    ) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(
                "${rows.size} app${s(rows.size)} you installed yourself",
                style = HandsetType.PostTitle,
                color = HandsetColors.InkPrimary,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                listOfNotNull(
                    rows.count { it.found == Found.READY }.takeIf { it > 0 }?.let { "$it update${s(it)} ready" },
                    rows.count { it.found == Found.CURRENT }.takeIf { it > 0 }?.let { "$it up to date" },
                    rows.count { it.found == Found.KEPT }.takeIf { it > 0 }?.let { "$it already looked after" },
                    waiting.takeIf { it > 0 }?.let { if (looking) "checking $it" else "$it not checked" },
                    rows.count { it.found == Found.MISSING }.takeIf { it > 0 }?.let { "$it not found" },
                ).joinToString(" · "),
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
                modifier = Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            // Keeps its place when done, so the list below does not jump.
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(4.dp)) {
                if (looking) {
                    val done = report.unknown.size - waiting
                    LinearProgressIndicator(
                        progress = { done.toFloat() / report.unknown.size },
                        color = HandsetColors.Accent,
                        trackColor = HandsetColors.BgElevated,
                        drawStopIndicator = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 12.dp)) {
            items(rows, key = { it.app.packageName }) { row ->
                val pkg = row.app.packageName
                AppRow(
                    row = row,
                    on = row.source != null && pkg !in skipped,
                    spinning = looking && row.found == Found.LOOKING,
                    onToggle = { skipped = if (pkg in skipped) skipped - pkg else skipped + pkg },
                    onAddLink = { linking = row.app },
                    modifier = Modifier.animateItem(),
                )
            }
            if (report.unknown.isNotEmpty()) item("privacy") {
                Text(
                    "Radar adds every app it can update by itself. App names are looked up on GitHub. Only files signed with the same key as your copy count, because Android refuses any other.",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
            val unreached = answers.values.count { it == Lookup.Unreached }
            when {
                attempt == 0 && waiting > 0 && sources.isEmpty() -> WideButton("Find updates for $waiting app${s(waiting)}", onClick = { attempt++ })
                sources.isNotEmpty() -> WideButton(
                    if (picked.isEmpty()) "Pick an app to follow" else "Keep ${picked.size} app${s(picked.size)} up to date",
                    onClick = { onFollow(picked) },
                    enabled = picked.isNotEmpty(),
                )
            }
            if (attempt == 0 && waiting > 0 && sources.isNotEmpty()) SheetLink("Check the other $waiting") { attempt++ }
            if (unreached > 0 && !looking) SheetLink("Try the other $unreached again") { attempt++ }
            if (sources.isEmpty() && !(attempt == 0 && waiting > 0)) WideButton("Done", onClick = onClose) else SheetLink("Not now", onClose)
        }
    }
    linking?.let { app ->
        RadarDialog(entry = null, onLookUp = onLookUp, onSave = onAddRepo, onClose = { linking = null }, forApp = app)
    }
}

private fun s(count: Int) = if (count == 1) "" else "s"

@Composable
private fun SheetLink(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(label, style = HandsetType.Body, color = HandsetColors.InkSecondary)
    }
}

@Composable
private fun AppRow(row: Entry, on: Boolean, spinning: Boolean, onToggle: () -> Unit, onAddLink: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (row.source != null) Modifier.toggleable(on, role = Role.Checkbox) { onToggle() } else Modifier)
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InstalledAppIcon(row.app.packageName)
        Column(Modifier.weight(1f)) {
            Text(row.app.name, style = HandsetType.Body, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                row.detail,
                style = HandsetType.BodySmall,
                color = if (row.found == Found.READY) HandsetColors.InkPrimary else HandsetColors.InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            row.source == null && row.found in setOf(Found.READY, Found.KEPT) -> Icon(
                Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = HandsetColors.TrustVerified,
                modifier = Modifier.size(24.dp),
            )
            row.source != null -> Icon(
                if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (on) HandsetColors.Accent else HandsetColors.InkSecondary,
                modifier = Modifier.size(24.dp),
            )
            spinning -> CircularProgressIndicator(Modifier.size(20.dp), color = HandsetColors.InkSecondary, strokeWidth = 2.dp)
            row.found == Found.MISSING -> TextButton(onClick = onAddLink) {
                Text("Add link", style = HandsetType.BodySmall, color = HandsetColors.Accent)
            }
        }
    }
}

/** "1.2 → 1.4" */
internal fun versionStep(from: String, to: String): String = "${from.removePrefix("v")} → ${to.removePrefix("v")}"
