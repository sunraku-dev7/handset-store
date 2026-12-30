package app.handset.store.ui.screens

import androidx.compose.material3.OutlinedButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import android.net.Uri
import app.handset.store.ui.components.FastRemoteIcon
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.Alignment
import app.handset.store.data.repo.LinkInfo
import app.handset.store.ui.components.IosGroupedCard
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.repo.LinkPreview
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.IosCategoryPillRow
import app.handset.store.ui.components.IosCategoryPillSpec
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/** The clipboard's text, read only when the user taps Paste. */
internal fun clipboardText(context: Context): String =
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
        ?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()

/** Suggest an app: one link in, a filled-in preview out. */
@Composable
fun SubmitAppDialog(account: AccountViewModel, apps: List<HandsetAppItem>, onOpen: (HandsetAppItem) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val ui by account.state.collectAsStateWithLifecycle()
    var link by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    // Empty until the person picks one; until then it follows what the project says about itself.
    var picked by rememberSaveable(link) { mutableStateOf("") }
    var info by remember { mutableStateOf<LinkInfo?>(null) }
    var reading by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var pickedShots by rememberSaveable(link) { mutableStateOf(listOf<String>()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { uris ->
        if (uris.isNotEmpty()) pickedShots = uris.take(6).map { it.toString() }
    }
    var pickedIcon by rememberSaveable(link) { mutableStateOf("") }
    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pickedIcon = uri.toString()
    }
    var skippedShots by rememberSaveable(link) { mutableStateOf(false) }
    val target = remember(link) { LinkPreview.target(link) }
    // By its link at once, and by its package when the project was renamed.
    val listed = remember(link, info?.packageName, apps) { LinkPreview.listed(link, info?.packageName.orEmpty(), apps) }
    val category = picked.ifBlank { (info?.let(LinkPreview::category) ?: StoreCategory.UTILITY).id }

    LaunchedEffect(target) {
        info = null
        if (target == null || listed != null) return@LaunchedEffect
        delay(150) // wait for typing to stop
        reading = true
        try {
            fun show(found: LinkInfo?) {
                info = found
                name = found?.title?.take(80).orEmpty()
                description = found?.description?.take(1000).orEmpty()
            }
            val read = LinkPreview.fetch(link, ::show)
            // Screenshots and the APK arrive last and must not overwrite what was typed meanwhile.
            if (info == null) show(read) else info = read
            // Nothing to show means the person types it.
            editing = read == null
        } finally {
            reading = false
        }
    }
    // The preview shows as soon as there is a name; sending waits for the APK check.
    val ready = target != null && !reading
    val noneFound = ready && info?.screenshots.isNullOrEmpty() && info?.apk != ""
    val found = info?.screenshots.orEmpty()

    FullScreenDialog(onClose) {
        DialogHeader("Submit an app", onClose)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = HandsetDimens.ScreenPad),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = link,
                onValueChange = { link = it.take(500) },
                label = { Text("Paste the app's link") },
                singleLine = true,
                textStyle = HandsetType.Body,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    if (link.isBlank()) {
                        TextButton(onClick = { link = clipboardText(context).take(500) }) { Text("Paste") }
                    } else {
                        IconButton(onClick = { link = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear link") }
                    }
                },
                supportingText = {
                    Text(
                        if (link.isNotBlank() && target == null) "Use a GitHub, GitLab, Codeberg or F-Droid link."
                        else "GitHub, GitLab, Codeberg or F-Droid. No account needed.",
                        color = if (link.isNotBlank() && target == null) HandsetColors.TrustUnofficial else HandsetColors.InkSecondary,
                    )
                },
            )
            if (reading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (listed != null) {
                AlreadyListed(listed) { onOpen(listed) }
            } else if (ready || info != null) {
                info?.let {
                    AppPreview(it.copy(icon = pickedIcon.ifEmpty { it.icon }, screenshots = found.ifEmpty { pickedShots }), name, description, target?.first.orEmpty())
                } ?: Text("Couldn't read the details. Type them below.", style = HandsetType.BodySmall, color = HandsetColors.TrustUnofficial)
                if (ready) {
                    val hasIcon = pickedIcon.isNotEmpty() || !info?.icon.isNullOrEmpty()
                    if (!hasIcon) {
                        Text("No app icon found. Add one from your phone.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { iconPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Text(if (hasIcon) "Change icon" else "Add icon")
                        }
                        if (pickedIcon.isNotEmpty()) {
                            TextButton(onClick = { pickedIcon = "" }) { Text(if (info?.icon.isNullOrEmpty()) "Remove" else "Use the app's icon") }
                        }
                    }
                }
                if (noneFound && !skippedShots) {
                    Text(
                        if (pickedShots.isEmpty()) "No screenshots found. Add up to 6 from your phone, or skip."
                        else "${pickedShots.size} of 6 added",
                        style = HandsetType.BodySmall,
                        color = HandsetColors.InkSecondary,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Text(if (pickedShots.isEmpty()) "Add screenshots" else "Choose again")
                        }
                        TextButton(onClick = { skippedShots = true; pickedShots = emptyList() }) { Text("Skip screenshots") }
                    }
                }
                IosCategoryPillRow(
                    items = remember { StoreCategory.entries.map { IosCategoryPillSpec(it.id, it.label, categoryIconFor(it)) } },
                    selected = category,
                    onSelect = { picked = it },
                )
                TextButton(onClick = { editing = !editing }) { Text(if (editing) "Done editing" else "Edit details or add a note") }
                if (editing) {
                    FormField("Name", name, { name = it.take(80) })
                    FormField("Description", description, { description = it.take(1000) }, lines = 3)
                    FormField("Note for the reviewer (optional)", note, { note = it.take(500) }, lines = 2)
                }
            }
            if (!HandsetApi.configured) {
                Text(
                    "Sending isn't switched on in this version yet.",
                    style = HandsetType.Body,
                    color = HandsetColors.TrustUnofficial,
                )
            }
            if (ui.message.isNotBlank()) Text(ui.message, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
        }
        Button(
            // The store installs APKs, so a project that publishes none cannot be listed.
            enabled = HandsetApi.configured && listed == null && !ui.busy && ready && name.isNotBlank() && info?.apk != "",
            onClick = {
                account.submitApp(
                    name, link.trim(), info?.packageName.orEmpty(), category, note, description,
                    found, info?.icon.orEmpty(), pickedIcon.ifEmpty { null }?.let(Uri::parse), if (found.isEmpty()) pickedShots.map(Uri::parse) else emptyList(), onClose,
                )
            },
            modifier = Modifier.fillMaxWidth().padding(HandsetDimens.ScreenPad).height(52.dp),
        ) { Text(if (ui.busy) "Sending…" else "Send for review") }
    }
}

@Composable
private fun AlreadyListed(app: HandsetAppItem, onOpen: () -> Unit) {
    PaddedCardBody {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FastRemoteIcon(app.iconUrl, app.name, 52.dp)
            Column(Modifier.weight(1f)) {
                Text(app.name, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 2)
                Text("Already in the store", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
            }
            Button(onClick = onOpen) { Text("Open") }
        }
    }
}

/** How the app will look to the reviewer. */
@Composable
private fun AppPreview(info: LinkInfo, name: String, description: String, host: String) {
    PaddedCardBody {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FastRemoteIcon(info.icon, name, 52.dp)
            Column(Modifier.weight(1f)) {
                Text(name, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 2)
                Text(
                    listOf(info.author, host).filter { it.isNotBlank() }.joinToString(" · "),
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    maxLines = 1,
                )
            }
        }
        info.apk?.let { apk ->
            Text(
                if (apk.isBlank()) "No APK in its releases, so it can't be added" else "APK found: $apk",
                style = HandsetType.BodySmall,
                color = if (apk.isBlank()) HandsetColors.TrustUnofficial else HandsetColors.TrustVerified,
                maxLines = 1,
            )
        }
        if (description.isNotBlank()) {
            Text(description, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary, maxLines = 4)
        }
        if (info.screenshots.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(info.screenshots) { url ->
                    AsyncImage(
                        model = url,
                        contentDescription = "Screenshot",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(96.dp).height(192.dp).clip(RoundedCornerShape(HandsetDimens.WellRadius)),
                    )
                }
            }
        }
    }
}

@Composable
private fun PaddedCardBody(content: @Composable ColumnScope.() -> Unit) {
    IosGroupedCard { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content) }
}
