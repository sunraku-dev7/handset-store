package app.handset.store.ui.screens

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import app.handset.store.ui.theme.SystemBarIcons
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Link
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import app.handset.store.data.repo.LinkPreview
import app.handset.store.ui.components.IosSegmentedControl
import kotlinx.coroutines.delay
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Delete
import app.handset.store.ui.components.ActionTileGrid
import app.handset.store.ui.components.TileAction
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.AppIconWell
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.handset.store.data.cards.CardItem
import app.handset.store.data.cards.ShareCard
import app.handset.store.data.cards.ShareCards
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.engine.AppInstallProgress
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

internal fun openWebLink(context: Context, url: String) {
    if (ShareCards.webHost(url) == null) return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.trim()))) }
}

@Composable
internal fun FullScreenDialog(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    Dialog(onDismissRequest = onClose, properties = properties) {
        (LocalView.current.parent as? DialogWindowProvider)?.let { SystemBarIcons(it.window) }
        Column(Modifier.fillMaxSize().background(HandsetColors.BgChassis).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Column(Modifier.weight(1f), content = content)
            // This window covers the guide's own card, so the card comes along.
            LocalGuideCard.current?.invoke(Modifier.padding(16.dp))
        }
    }
}

/** The guide's card while the guide runs, for pages that open over it. */
internal val LocalGuideCard = compositionLocalOf<(@Composable (Modifier) -> Unit)?> { null }

@Composable
internal fun DialogHeader(title: String, onClose: () -> Unit, onReload: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = HandsetDimens.ScreenPad, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = HandsetType.ScreenTitle, color = HandsetColors.InkPrimary, modifier = Modifier.weight(1f))
        if (onReload != null) {
            IconButton(onClick = onReload) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reload", tint = HandsetColors.InkPrimary)
            }
        }
        TextButton(onClick = onClose) { Text("Close") }
    }
}

@Composable
fun ShareCardViewer(
    card: ShareCard,
    state: HandsetUiState,
    onSave: () -> Unit,
    onInstall: (HandsetAppItem) -> Unit,
    onOpenDetail: (HandsetAppItem, String) -> Unit,
    onInstallAll: (List<HandsetAppItem>) -> Unit,
    onCancelDownload: (String) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    FullScreenDialog(onClose) {
        Row {
            TextButton(onClick = onClose) { Text("Close") }
            TextButton(onClick = onSave) { Text("Save to my cards") }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 48.dp)) {
            item("head") {
                Column(Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
                    Text(card.title, style = HandsetType.ScreenTitle, color = HandsetColors.InkPrimary)
                    if (card.handle.isNotBlank()) {
                        Text("by ${card.handle}", style = HandsetType.Body, color = HandsetColors.InkSecondary)
                    }
                    if (card.description.isNotBlank()) {
                        Text(card.description, style = HandsetType.Body, color = HandsetColors.InkPrimary)
                    }
                    if (card.link.isNotBlank()) {
                        TextButton(onClick = { openWebLink(context, card.link) }) {
                            Text("Creator: ${ShareCards.webHost(card.link)}")
                        }
                    }
                }
            }
            item("install_all") {
                val missing = card.items.mapNotNull { ShareCards.match(it, state.allApps) }
                    .distinctBy { it.id }
                    .filter { it !in state.onPhone }
                if (missing.isNotEmpty()) {
                    Box(Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp)) {
                        ActionTileGrid(
                            listOf(
                                if (state.isInstallingAll) {
                                    TileAction("Stop installing", Icons.Rounded.Close) { onInstallAll(missing) }
                                } else {
                                    TileAction("Install all ${missing.size}", Icons.Rounded.Download, active = true) {
                                        onInstallAll(missing)
                                        onClose()
                                    }
                                },
                            ),
                            perRow = 1,
                        )
                    }
                }
            }
            itemsIndexed(card.items) { index, item ->
                val app = ShareCards.match(item, state.allApps)
                PaddedCard {
                    Text("${index + 1}. ${item.title}", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                    if (item.note.isNotBlank()) {
                        Text(item.note, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                    }
                    // The domain is shown so people know where a link goes before they tap it.
                    Text(ShareCards.webHost(item.url).orEmpty(), style = HandsetType.Telemetry, color = HandsetColors.InkTelemetry)
                    if (app != null) {
                        CleanAppStoreRow(
                            app = app,
                            isInstalled = app in state.onPhone,
                            progress = state.downloadStates[app.id] ?: AppInstallProgress.Idle,
                            showDivider = false,
                            onClick = {
                                onClose()
                                onOpenDetail(app, "card")
                            },
                            onInstall = { onInstall(app) },
                            onCancel = { onCancelDownload(app.id) },
                        )
                    }
                    TextButton(onClick = { openWebLink(context, item.url) }) {
                        Text(if (app != null) "Creator's link" else "Open original source")
                    }
                }
            }
        }
    }
}

/** Build a card by ticking apps from the catalog, or by pasting links. */
@Composable
fun ShareCardEditor(state: HandsetUiState, onSave: (ShareCard) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("My apps") }
    var handle by remember { mutableStateOf("") }
    var channel by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var details by remember { mutableStateOf(false) }
    var mode by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(emptyList<String>()) }
    var links by remember { mutableStateOf(emptyList<CardItem>()) }
    var linkUrl by remember { mutableStateOf("") }
    var linkName by remember { mutableStateOf("") }
    var reading by remember { mutableStateOf(false) }

    val installed = state.onPhone
    // Your own apps first: installed, then saved, then the rest of the catalog.
    val ordered = remember(state.allApps, installed, state.bookmarks) {
        state.allApps.sortedWith(
            compareBy<HandsetAppItem> { it !in installed }.thenBy { it.id !in state.bookmarks }.thenBy { it.name.lowercase() },
        )
    }
    val shown = remember(ordered, query) {
        (if (query.isBlank()) ordered else ordered.filter { it.name.contains(query.trim(), ignoreCase = true) }).take(80)
    }
    val count = picked.size + links.size
    val full = count >= ShareCards.MAX_ITEMS
    fun addAll(ids: List<String>) {
        picked = (picked + ids).distinct().take(ShareCards.MAX_ITEMS - links.size)
    }

    LaunchedEffect(linkUrl) {
        if (LinkPreview.target(linkUrl) == null) return@LaunchedEffect
        delay(500)
        reading = true
        try {
            LinkPreview.fetch(linkUrl)?.let { linkName = it.title.take(120) }
        } finally {
            reading = false
        }
    }

    FullScreenDialog(onClose) {
        DialogHeader("New card", onClose)
        Column(Modifier.padding(horizontal = HandsetDimens.ScreenPad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FormField("Card title", title, { title = it.take(120) })
            IosSegmentedControl(
                options = listOf("Pick apps", "Paste link"),
                selectedIndex = mode,
                onSelect = { mode = it },
                icons = listOf(Icons.Rounded.Checklist, Icons.Rounded.Link),
            )
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp)) {
            if (mode == 0) {
                item("search") {
                    FormField("Search the catalog", query, { query = it.take(80) })
                    val mine = state.allApps.filter { it in installed }.map { it.id }
                    val saved = state.allApps.filter { it.id in state.bookmarks }.map { it.id }
                    Row {
                        if (mine.isNotEmpty()) TextButton(onClick = { addAll(mine) }) { Text("Add installed (${mine.size})") }
                        if (saved.isNotEmpty()) TextButton(onClick = { addAll(saved) }) { Text("Add saved (${saved.size})") }
                    }
                }
                if (shown.isEmpty()) {
                    item("none") {
                        Text("No app by that name. Use Paste link instead.", style = HandsetType.Body, color = HandsetColors.InkSecondary)
                    }
                }
                items(shown, key = { it.id }) { app ->
                    val checked = app.id in picked
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(value = checked, enabled = checked || !full, role = Role.Checkbox) {
                                picked = if (it) picked + app.id else picked - app.id
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppIconWell(app, sizeDp = 40)
                        Column(Modifier.weight(1f)) {
                            Text(app.name.removeSuffix("*"), style = HandsetType.Body, color = HandsetColors.InkPrimary, maxLines = 1)
                            val mark = when {
                                app in installed -> "Installed"
                                app.id in state.bookmarks -> "Saved"
                                else -> null
                            }
                            if (mark != null) Text(mark, style = HandsetType.TileLabel, color = HandsetColors.InkSecondary)
                        }
                        Checkbox(checked = checked, onCheckedChange = null)
                    }
                }
            } else {
                item("link") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FormField("Link (https://…)", linkUrl, { linkUrl = it.take(500) })
                        TextButton(onClick = { linkUrl = clipboardText(context).take(500) }) { Text("Paste from clipboard") }
                        if (reading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        FormField("Name", linkName, { linkName = it.take(120) })
                        OutlinedButton(
                            enabled = !full && linkName.isNotBlank() && ShareCards.webHost(linkUrl) != null,
                            onClick = {
                                links = links + CardItem(linkName.trim(), linkUrl.trim())
                                linkUrl = ""
                                linkName = ""
                            },
                        ) { Text("Add to card") }
                    }
                }
                items(links.size) { index ->
                    val item = links[index]
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = HandsetType.Body, color = HandsetColors.InkPrimary, maxLines = 1)
                            Text(ShareCards.webHost(item.url).orEmpty(), style = HandsetType.TileLabel, color = HandsetColors.InkSecondary)
                        }
                        TextButton(onClick = { links = links.filterIndexed { i, _ -> i != index } }) { Text("Remove") }
                    }
                }
            }
            item("details") {
                TextButton(onClick = { details = !details }) {
                    Text(if (details) "Hide your details" else "Add your name and channel")
                }
                if (details) {
                    FormField("Your name or channel", handle, { handle = it.take(60) })
                    FormField("Channel link (https://…)", channel, { channel = it.take(500) })
                    FormField("Short description", description, { description = it.take(500) }, lines = 2)
                }
            }
        }
        Button(
            enabled = count > 0 && title.isNotBlank() && (channel.isBlank() || ShareCards.webHost(channel) != null),
            onClick = {
                val byId = state.allApps.associateBy { it.id }
                val items = picked.mapNotNull { byId[it] }.map(::cardItemFor) + links
                onSave(ShareCard(title.trim(), handle.trim(), channel.trim(), description.trim(), items))
            },
            modifier = Modifier.fillMaxWidth().padding(HandsetDimens.ScreenPad).height(52.dp),
        ) { Text(if (count == 1) "Save card · 1 app" else "Save card · $count apps") }
    }
}

internal fun cardItemFor(app: HandsetAppItem): CardItem {
    val url = app.projectUrl.ifEmpty { app.downloadUrl }
    return CardItem(app.name.removeSuffix("*"), url, appId = app.id)
}

/** A saved card: its apps as icons, with what you can do with it underneath. */
@Composable
internal fun ShareCardTile(
    card: ShareCard,
    apps: List<HandsetAppItem>,
    onOpen: () -> Unit,
    onSend: () -> Unit,
    onExport: () -> Unit,
    onPublish: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val matched = remember(card, apps) { card.items.mapNotNull { ShareCards.match(it, apps) }.distinctBy { it.id } }
    IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 5.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(card.title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                Text(
                    if (card.items.size == 1) "1 app" else "${card.items.size} apps",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
            }
            if (matched.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    matched.take(5).forEach { AppIconWell(it, sizeDp = 42) }
                    if (matched.size > 5) {
                        Text("+${matched.size - 5}", style = HandsetType.Body, color = HandsetColors.InkSecondary)
                    }
                }
            }
            ActionTileGrid(
                listOfNotNull(
                    TileAction("Open", Icons.Rounded.Visibility, onClick = onOpen),
                    TileAction("Send", Icons.Rounded.Share, active = true, onClick = onSend),
                    TileAction("Export", Icons.Rounded.UploadFile, onClick = onExport),
                    onPublish?.let { TileAction("Publish", Icons.Rounded.Public, onClick = it) },
                    TileAction("Delete", Icons.Rounded.Delete, onClick = onDelete),
                ),
                perRow = 5,
            )
        }
    }
}
