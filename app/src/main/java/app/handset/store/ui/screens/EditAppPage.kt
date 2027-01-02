package app.handset.store.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.remote.DevApp
import app.handset.store.data.remote.PageDetails
import app.handset.store.data.remote.friendlyError
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.IosCategoryPillRow
import app.handset.store.ui.components.IosCategoryPillSpec
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

private const val MOST_SHOTS = 6
private const val SHORTEST_ABOUT = 20

/** What still has to be fixed before a page can be saved, or null when nothing has. */
internal fun pageProblem(page: PageDetails): String? = when {
    page.name.isBlank() -> "Add a name"
    page.description.trim().length < SHORTEST_ABOUT -> "Write a little more about the app"
    page.icon.isBlank() -> "Add an icon"
    page.website.isNotBlank() && !Regex("https://[^\\s/]+\\.[^\\s]+").matches(page.website.trim()) -> "The website must start with https://"
    else -> null
}

/** A confirmed developer changes how their own app's page looks. What gets installed can't be changed here. */
@Composable
fun EditAppPage(app: DevApp, account: AccountViewModel, onClose: () -> Unit, onSaved: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val start = remember(app.id) { app.details.copy(category = StoreCategory.mapCategory(app.details.category).id) }
    var name by rememberSaveable(app.id) { mutableStateOf(start.name) }
    var about by rememberSaveable(app.id) { mutableStateOf(start.description) }
    var category by rememberSaveable(app.id) { mutableStateOf(start.category) }
    var website by rememberSaveable(app.id) { mutableStateOf(start.website) }
    // Links that are there already, and pictures on this phone that go up when it is saved.
    var icon by rememberSaveable(app.id) { mutableStateOf(start.icon) }
    var shots by rememberSaveable(app.id) { mutableStateOf(start.screenshots) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var leaving by remember { mutableStateOf(false) }
    var undoing by remember { mutableStateOf(false) }
    val page = PageDetails(name.trim(), about.trim(), category, website.trim(), icon, shots)
    val changed = page != start.copy(name = start.name.trim(), description = start.description.trim(), website = start.website.trim())
    val problem = pageProblem(page)

    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) icon = uri.toString() }
    val shotPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MOST_SHOTS)) { uris: List<Uri> ->
        shots = (shots + uris.map { it.toString() }).distinct().take(MOST_SHOTS)
    }
    val pictures = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    fun send(done: String, block: suspend () -> Unit) {
        busy = true
        error = ""
        scope.launch {
            runCatching { block() }
                .onSuccess { onSaved(done) }
                .onFailure { error = friendlyError(it, "Couldn't save. Try again.") }
            busy = false
        }
    }
    fun leave() {
        if (changed && !busy) leaving = true else if (!busy) onClose()
    }

    FullScreenDialog(::leave) {
        DialogHeader("Edit your page", ::leave)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                FastRemoteIcon(icon, name, 72.dp)
                OutlinedButton(enabled = !busy, onClick = { iconPicker.launch(pictures) }) { Text("Change icon") }
            }
            FormField("Name", name, { name = it.take(80) })
            FormField("What it does", about, { about = it.take(2000) }, lines = 5)
            FormField("Website (optional)", website, { website = it.take(300) })
            FieldHeading("Screenshots", "${shots.size} of $MOST_SHOTS")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(shots, key = { _, shot -> shot }) { at, shot ->
                    Shot(shot, at + 1, enabled = !busy) { shots = shots - shot }
                }
                if (shots.size < MOST_SHOTS) {
                    item("add") {
                        Surface(
                            onClick = { shotPicker.launch(pictures) },
                            enabled = !busy,
                            shape = RoundedCornerShape(HandsetDimens.WellRadius),
                            color = HandsetColors.BgElevated,
                            modifier = Modifier.width(108.dp).height(216.dp),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, tint = HandsetColors.Accent, modifier = Modifier.size(28.dp))
                                Text("Add", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }
            FieldHeading("Category")
            IosCategoryPillRow(
                items = remember { StoreCategory.entries.map { IosCategoryPillSpec(it.id, it.label, categoryIconFor(it)) } },
                selected = category,
                onSelect = { category = it },
            )
            Text("Versions, downloads and permissions come from your project by themselves.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
            if (app.edited) {
                TextButton(enabled = !busy, onClick = { undoing = true }) { Text("Remove all my changes", color = HandsetColors.DangerLocked) }
            }
        }
        Column(Modifier.padding(HandsetDimens.ScreenPad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val note = error.ifEmpty { if (changed) problem.orEmpty() else "" }
            if (note.isNotEmpty()) Text(note, style = HandsetType.BodySmall, color = HandsetColors.TrustUnofficial)
            Button(
                enabled = !busy && changed && problem == null,
                onClick = { send("Saved. Phones show it within a few minutes.") { account.savePage(app.id, page) } },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(if (busy) "Saving…" else "Save") }
        }
    }
    if (leaving) {
        Sure("Leave without saving?", "Your changes to this page will be lost.", "Leave", onNo = { leaving = false }) { leaving = false; onClose() }
    }
    if (undoing) {
        Sure("Remove all your changes?", "The page goes back to what the store found in your project.", "Remove", onNo = { undoing = false }) {
            undoing = false
            send("Your changes are removed") { account.undoPage(app.id) }
        }
    }
}

@Composable
private fun FieldHeading(text: String, end: String = "") = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(text, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.semantics { heading() })
    Text(end, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
}

@Composable
private fun Shot(model: String, number: Int, enabled: Boolean, onRemove: () -> Unit) = Box {
    AsyncImage(
        model = model,
        contentDescription = "Screenshot $number",
        contentScale = ContentScale.Crop,
        modifier = Modifier.width(108.dp).height(216.dp).clip(RoundedCornerShape(HandsetDimens.WellRadius)),
    )
    // The circle is small, the place to tap is not.
    IconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.align(Alignment.TopEnd)) {
        Surface(shape = CircleShape, color = HandsetColors.BgSurface, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Remove screenshot $number", tint = HandsetColors.InkPrimary, modifier = Modifier.padding(5.dp))
        }
    }
}

@Composable
private fun Sure(title: String, text: String, yes: String, onNo: () -> Unit, onYes: () -> Unit) = HandsetAlertDialog(
    onDismissRequest = onNo,
    containerColor = HandsetColors.BgSurface,
    title = { Text(title, style = HandsetType.CardTitle) },
    text = { Text(text, style = HandsetType.Body) },
    confirmButton = { TextButton(onClick = onYes) { Text(yes, color = HandsetColors.DangerLocked) } },
    dismissButton = { TextButton(onClick = onNo) { Text("Cancel") } },
)
