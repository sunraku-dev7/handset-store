package app.handset.store.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.engine.LinkServer
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.reveal
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetSoundEvent
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalHandsetSounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Written by `catalog-pipeline/platforms.py` from each project's own files. */
@Serializable
data class Platforms(
    /** Apps made to work with a TV remote. */
    val tv: Set<String> = emptySet(),
    /** Apps with a computer version, and for which systems: windows, mac, linux. */
    val pc: Map<String, List<String>> = emptyMap(),
)

@Volatile
private var loaded: Platforms? = null

/** With [apps] that were accepted after this version came out. */
@Composable
fun rememberPlatforms(apps: List<HandsetAppItem>): Platforms {
    val context = LocalContext.current
    val platforms by produceState(loaded ?: Platforms()) {
        value = loaded ?: withContext(Dispatchers.IO) {
            runCatching { Json.decodeFromString<Platforms>(context.assets.open("platforms.json").bufferedReader().use { it.readText() }) }.getOrDefault(Platforms())
        }.also { loaded = it }
    }
    return remember(platforms, apps) { platforms.with(apps) }
}

internal fun Platforms.with(apps: List<HandsetAppItem>) =
    Platforms(tv + apps.filter { it.onTv }.map { it.id }, pc + apps.filter { it.onPc.isNotEmpty() }.associate { it.id to it.onPc })

enum class Device(val label: String, val icon: ImageVector) {
    PHONE("Phone", Icons.Rounded.PhoneAndroid),
    TV("TV", Icons.Rounded.Tv),
    PC("PC", Icons.Rounded.Computer),
    ;

    fun shows(app: HandsetAppItem, platforms: Platforms) = when (this) {
        PHONE -> true
        TV -> app.id in platforms.tv
        PC -> app.id in platforms.pc
    }
}

private val TO_WATCH = setOf(StoreCategory.MEDIA, StoreCategory.MUSIC, StoreCategory.ANIME)

/** The list for a TV or a computer: things to watch and hear first, then the rest, most loved first. */
internal fun deviceGroups(apps: List<HandsetAppItem>): List<Pair<String, List<HandsetAppItem>>> {
    val (watch, rest) = apps.sortedByDescending { it.stars }.partition { it.category in TO_WATCH }
    return listOf("Watch and listen" to watch, "Tools and more" to rest).filter { it.second.isNotEmpty() }
}

private val SYSTEMS = mapOf("windows" to "Windows", "mac" to "Mac", "linux" to "Linux")

internal fun systemNames(systems: List<String>): String = SYSTEMS.filterKeys { it in systems }.values.joinToString(" · ")

/** Which other device the list on Home is for. */
@Composable
fun DeviceSwitch(selected: Device, onSelect: (Device) -> Unit, modifier: Modifier = Modifier) {
    val sounds = LocalHandsetSounds.current
    Row(modifier.fillMaxWidth().clip(CircleShape).background(HandsetColors.BgSurface).padding(3.dp)) {
        listOf(Device.TV, Device.PC).forEach { device ->
            val on = device == selected
            val fill by animateColorAsState(if (on) HandsetColors.Accent else HandsetColors.BgSurface, label = "device")
            val ink = if (on) HandsetColors.OnAccent else HandsetColors.InkPrimary
            Row(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(fill)
                    .selectable(selected = on, role = Role.Tab, onClick = {
                        if (!on) sounds?.play(HandsetSoundEvent.TAB_CHANGE)
                        onSelect(device)
                    }),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(device.icon, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text(device.label, style = HandsetType.CardTitle, color = ink, maxLines = 1)
            }
        }
    }
}

/** The wide card over the TV and the PC list: what it is, and how an app gets there. */
@Composable
fun DeviceBanner(device: Device, apps: List<HandsetAppItem>, total: Int, modifier: Modifier = Modifier) {
    val tv = device == Device.TV
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HandsetDimens.CardRadius))
            .background(HandsetColors.cardFill(HandsetColors.CardScreen))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (tv) "$total free TV apps" else "$total free PC apps",
                    style = HandsetType.ScreenTitle,
                    color = HandsetColors.OnTile,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    if (tv) "For Android TV, Google TV and Fire TV" else "For Windows, Mac and Linux, from the same makers",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.OnTile,
                )
            }
            DrawnScreen(tv, apps.take(4))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Pick an app", "Tap Send", if (tv) "Type the short address on the TV" else "Type the short address there").forEachIndexed { index, step ->
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(HandsetColors.OnTile), contentAlignment = Alignment.Center) {
                        Text("${index + 1}", style = HandsetType.CardTitle, color = HandsetColors.SpotlightBase)
                    }
                    Text(step, style = HandsetType.BodySmall, color = HandsetColors.OnTile)
                }
            }
        }
    }
}

/** A small TV or laptop with apps on it. */
@Composable
private fun DrawnScreen(tv: Boolean, apps: List<HandsetAppItem>) {
    Column(Modifier.width(128.dp).clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .width(if (tv) 128.dp else 112.dp)
                .height(78.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(HandsetColors.SpotlightBase)
                .border(2.dp, HandsetColors.OnTile, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                apps.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { pair.forEach { FastRemoteIcon(it.iconUrl, it.name, 28.dp) } }
                }
            }
        }
        if (tv) {
            Box(Modifier.width(8.dp).height(8.dp).background(HandsetColors.OnTile))
            Box(Modifier.width(56.dp).height(4.dp).clip(CircleShape).background(HandsetColors.OnTile))
        } else {
            Box(Modifier.width(128.dp).height(7.dp).clip(RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp)).background(HandsetColors.OnTile))
        }
    }
}

/** Which computer someone has. Empty is any of them. */
@Composable
fun SystemPicker(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val sounds = LocalHandsetSounds.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf("" to "All") + SYSTEMS.toList()).forEach { (id, label) ->
            val on = id == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(if (on) HandsetColors.InkPrimary else HandsetColors.BgSurface)
                    .selectable(on, role = Role.RadioButton, onClick = {
                        sounds?.tap()
                        onSelect(id)
                    }),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = HandsetType.BodySmall, color = if (on) HandsetColors.BgChassis else HandsetColors.InkPrimary, maxLines = 1)
            }
        }
    }
}

/** The best known apps as large cards to swipe through. */
@Composable
fun DevicePicks(apps: List<HandsetAppItem>, onOpen: (HandsetAppItem) -> Unit, onSend: (HandsetAppItem) -> Unit) {
    // Another list starts at its beginning.
    LazyRow(state = remember(apps) { LazyListState() }, contentPadding = PaddingValues(horizontal = HandsetDimens.ScreenPad), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(apps, key = { _, it -> it.id }) { at, app ->
            Column(
                Modifier
                    .reveal()
                    .width(148.dp)
                    .clip(RoundedCornerShape(HandsetDimens.CardRadius))
                    .background(HandsetColors.BgSurface)
                    .clickable { onOpen(app) }
                    .padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FastRemoteIcon(app.iconUrl, app.name, 68.dp)
                Text(app.name.removeSuffix("*"), style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    humanPayoffSubtitle(app),
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    textAlign = TextAlign.Center,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IosAppActionPill(label = "Send", variant = ActionPillVariant.GET_SOFT, onClick = { onSend(app) })
            }
        }
    }
}

@Composable
fun DeviceRow(app: HandsetAppItem, device: Device, platforms: Platforms, onOpen: () -> Unit, onSend: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 72.dp).padding(horizontal = HandsetDimens.ScreenPad, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FastRemoteIcon(app.iconUrl, app.name, 54.dp)
        Column(Modifier.weight(1f)) {
            Text(app.name.removeSuffix("*"), style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(humanPayoffSubtitle(app), style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (device == Device.PC) {
                Text(systemNames(platforms.pc[app.id].orEmpty()), style = HandsetType.TileLabel, color = HandsetColors.InkPrimary, maxLines = 1)
            }
        }
        IosAppActionPill(label = "Send", variant = ActionPillVariant.GET_SOFT, onClick = onSend)
    }
}

/** On an app page: the same app on another screen. */
@Composable
fun OtherDevicesCard(app: HandsetAppItem, onSend: (Device) -> Unit, modifier: Modifier = Modifier) {
    val platforms = rememberPlatforms(remember(app) { listOf(app) })
    val devices = listOf(Device.TV, Device.PC).filter { it.shows(app, platforms) }
    if (devices.isEmpty()) return
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(HandsetDimens.CardRadius)).background(HandsetColors.BgSurface).padding(vertical = 4.dp)) {
        devices.forEach { device ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(device.icon, contentDescription = null, tint = HandsetColors.Accent, modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (device == Device.TV) "Works on your TV" else "Also for your computer", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                    if (device == Device.PC) Text(systemNames(platforms.pc[app.id].orEmpty()), style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                }
                IosAppActionPill(label = "Send", variant = ActionPillVariant.GET_SOFT, onClick = { onSend(device) })
            }
        }
    }
}

private fun shareLink(context: Context, link: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
    context.startActivity(Intent.createChooser(send, "Share"))
}

/** A short address to type on the other screen. It works while this is open. */
@Composable
fun SendToDeviceDialog(app: HandsetAppItem, device: Device, repo: CatalogRepository, onClose: () -> Unit) {
    val context = LocalContext.current
    val name = app.name.removeSuffix("*")
    // Null while looking, empty when there is nothing to send.
    val link by produceState<String?>(null, app.id, device) {
        value = if (device == Device.PC) {
            HandsetApi.computerPage(app.id)
        } else {
            repo.tvApk(app).orEmpty()
        }
    }
    val server by produceState<LinkServer?>(null, link) {
        value = link?.takeIf { it.isNotEmpty() }?.let { withContext(Dispatchers.IO) { LinkServer.open(it) } }
    }
    val open = server
    DisposableEffect(open) { onDispose { open?.close() } }
    HandsetAlertDialog(
        onDismissRequest = onClose,
        containerColor = HandsetColors.BgSurface,
        title = { Text(if (device == Device.TV) "Send $name to your TV" else "Send $name to your computer", style = HandsetType.CardTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    link == null -> {
                        Text("Getting it ready…", style = HandsetType.Body)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    link!!.isEmpty() -> Text("Couldn't find the file right now. Check your connection and try again.", style = HandsetType.Body)
                    open == null -> Text("Connect your phone to the same Wi-Fi, then open this again. Or share the link below.", style = HandsetType.Body)
                    else -> {
                        Text(
                            if (device == Device.TV) "On your TV, open a web browser or the free Downloader app and type:" else "On your computer, open a web browser and type:",
                            style = HandsetType.Body,
                        )
                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.BgElevated).padding(vertical = 16.dp, horizontal = 8.dp)) {
                            Text(open.address, style = HandsetType.PostTitle, color = HandsetColors.InkPrimary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        }
                        Text(
                            if (device == Device.TV) "The download starts there. Both need the same Wi-Fi. Keep this open until it does." else "A page with one download button opens there. Both need the same Wi-Fi. Keep this open until it does.",
                            style = HandsetType.BodySmall,
                            color = HandsetColors.InkSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
        dismissButton = { if (!link.isNullOrEmpty()) TextButton(onClick = { shareLink(context, link!!) }) { Text("Share link") } },
    )
}
