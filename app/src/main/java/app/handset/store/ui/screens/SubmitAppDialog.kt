package app.handset.store.ui.screens

import androidx.compose.material.icons.rounded.CheckCircle
import app.handset.store.ui.AccountUiState
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.repo.ApkIcon
import app.handset.store.data.repo.LinkInfo
import app.handset.store.data.repo.LinkPreview
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.IosCategoryPillRow
import app.handset.store.ui.components.IosCategoryPillSpec
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosLiquidSwitch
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
    var developer by rememberSaveable { mutableStateOf(false) }
    var signingIn by rememberSaveable { mutableStateOf(false) }
    if (signingIn) SignInDialog(ui, account) { signingIn = false }
    var sent by rememberSaveable { mutableStateOf<Long?>(null) }
    // As it was when sent. An account made afterwards did not claim the app.
    var claimed by rememberSaveable { mutableStateOf(false) }
    sent?.let { id -> return SentPage(name, id, claimed, ui, account, onClose) }
    var pickedShots by rememberSaveable(link) { mutableStateOf(listOf<String>()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { uris ->
        if (uris.isNotEmpty()) pickedShots = uris.take(6).map { it.toString() }
    }
    var pickedIcon by rememberSaveable(link) { mutableStateOf("") }
    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pickedIcon = uri.toString()
    }
    // Taken out of the APK when the project has no picture of its icon.
    var apkIcon by remember(link) { mutableStateOf("") }
    var openingApk by remember(link) { mutableStateOf(false) }
    LaunchedEffect(link, info?.apkUrl) {
        val address = info?.takeIf { it.icon.isEmpty() }?.apkUrl.orEmpty()
        if (address.isEmpty()) return@LaunchedEffect
        openingApk = true
        apkIcon = ApkIcon.read(context.applicationContext, address)?.toString().orEmpty()
        openingApk = false
    }
    val ownIcon = info?.icon.orEmpty().ifEmpty { apkIcon }
    var skippedShots by rememberSaveable(link) { mutableStateOf(false) }
    val target = remember(link) { LinkPreview.target(link) }
    // By its link at once, and by its package when the project was renamed.
    val listed = remember(link, info?.packageName, apps) { LinkPreview.listed(link, info?.packageName.orEmpty(), apps) }
    var inLink by remember { mutableStateOf(false) }
    // The keyboard covers half the form, so it goes as soon as the link is in.
    var putAway by remember { mutableIntStateOf(0) }
    fun putAwayKeyboard() {
        putAway++
    }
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
            // A typed link is complete once its app is found. Someone already in another field keeps the keyboard.
            if (inLink && !read?.apk.isNullOrEmpty()) putAwayKeyboard()
        } finally {
            reading = false
        }
    }
    // The preview shows as soon as there is a name; sending waits for the APK check.
    val ready = target != null && !reading
    val noneFound = ready && info?.screenshots.isNullOrEmpty() && info?.apk != ""
    val found = info?.screenshots.orEmpty()

    FullScreenDialog(onClose) {
        // Read in here, because the form is a window of its own and the page behind it has no say over its keyboard.
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = LocalFocusManager.current
        LaunchedEffect(putAway) {
            if (putAway > 0) {
                keyboard?.hide()
                focus.clearFocus()
            }
        }
        DialogHeader("Submit an app", onClose)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = HandsetDimens.ScreenPad),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = link,
                onValueChange = {
                    val pasted = it.length > link.length + 5
                    link = it.take(500)
                    if (pasted && LinkPreview.target(link) != null) putAwayKeyboard()
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { putAwayKeyboard() }),
                label = { Text("Paste the app's link") },
                singleLine = true,
                textStyle = HandsetType.Body,
                modifier = Modifier.fillMaxWidth().onFocusChanged { inLink = it.isFocused },
                trailingIcon = {
                    if (link.isBlank()) {
                        TextButton(onClick = {
                            link = clipboardText(context).take(500)
                            putAwayKeyboard()
                        }) { Text("Paste") }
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
            if (link.isBlank()) EarnLine(APP_POINTS, "if it gets in", ui, account)
            if (reading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (listed != null) {
                AlreadyListed(listed) { onOpen(listed) }
            } else if (ready || info != null) {
                info?.let {
                    AppPreview(it.copy(icon = pickedIcon.ifEmpty { ownIcon }, screenshots = found.ifEmpty { pickedShots }), name, description, target?.first.orEmpty())
                } ?: Text("Couldn't read the details. Type them below.", style = HandsetType.BodySmall, color = HandsetColors.TrustUnofficial)
                DeveloperCard(developer, ui.signedIn, onChange = { developer = it }, onSignIn = { signingIn = true })
                if (ready) {
                    val hasIcon = pickedIcon.isNotEmpty() || ownIcon.isNotEmpty()
                    if (!hasIcon) {
                        Text(if (openingApk) "Looking for the icon inside the app…" else "No app icon found. Add one from your phone.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { iconPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Text(if (hasIcon) "Change icon" else "Add icon")
                        }
                        if (pickedIcon.isNotEmpty()) {
                            TextButton(onClick = { pickedIcon = "" }) { Text(if (ownIcon.isEmpty()) "Remove" else "Use the app's icon") }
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
                    found, info?.icon.orEmpty(), pickedIcon.ifEmpty { apkIcon }.ifEmpty { null }?.let(Uri::parse), if (found.isEmpty()) pickedShots.map(Uri::parse) else emptyList(), developer && ui.signedIn, { sent = it },
                )
                claimed = developer && ui.signedIn
            },
            modifier = Modifier.fillMaxWidth().padding(HandsetDimens.ScreenPad).height(52.dp),
        ) { Text(if (ui.busy) "Sending…" else "Send for review") }
    }
}

/** After sending: what happens next, what it earns, and the badge. */
@Composable
private fun SentPage(name: String, id: Long, mine: Boolean, ui: AccountUiState, account: AccountViewModel, onClose: () -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    if (confirming) return DevPanelPage(account) { confirming = false }
    FullScreenDialog(onClose) {
        DialogHeader("Sent", onClose)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(HandsetDimens.ScreenPad),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = HandsetColors.TrustVerified, modifier = Modifier.size(36.dp))
                Column(Modifier.weight(1f)) {
                    Text("Thank you for $name", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                    Text("We check it before it goes in. See how it's doing in Profile, under My apps.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                }
            }
            if (mine) {
                Button(onClick = { confirming = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Confirm it's yours") }
                DeleteFileNote("You only need handset.txt for this check. Delete it once the app is confirmed.")
            }
            EarnLine(APP_POINTS, "if it gets in", ui, account)
            // 0 when the server did not give it a number.
            if (id > 0) BadgeCard(HandsetApi.requestLink(id), mine)
        }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth().padding(HandsetDimens.ScreenPad).height(48.dp)) { Text("Done") }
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
/** Asked right under the preview, where nobody has to scroll for it. */
@Composable
private fun DeveloperCard(on: Boolean, signedIn: Boolean, onChange: (Boolean) -> Unit, onSignIn: () -> Unit) {
    val shape = RoundedCornerShape(HandsetDimens.CardRadius)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(HandsetColors.BgSurface)
            .background(HandsetColors.Accent.copy(alpha = if (on) 0.2f else 0.1f))
            .border(1.dp, HandsetColors.Accent.copy(alpha = if (on) 0.9f else 0.4f), shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(on, role = Role.Switch, onValueChange = onChange)
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.Code, contentDescription = null, tint = HandsetColors.Accent, modifier = Modifier.size(26.dp))
            Column(Modifier.weight(1f)) {
                Text("Did you make this app?", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                Text("Turn this on to see and answer reviews", style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
            }
            IosLiquidSwitch(checked = on, onCheckedChange = onChange)
        }
        if (on) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (signedIn) "After you send it, you get a short code. Put it in your project, in a file named handset.txt, to show the app is yours."
                    else "Make a free account first, so we know whose app it is.",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkPrimary,
                    modifier = Modifier.weight(1f),
                )
                if (!signedIn) Button(onClick = onSignIn) { Text("Create account") }
            }
            DeleteFileNote("You can delete handset.txt as soon as it's confirmed.", Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp))
        }
    }
}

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
