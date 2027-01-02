package app.handset.store.ui.screens

import androidx.compose.material.icons.rounded.Storefront
import app.handset.store.ui.components.iconGlow
import app.handset.store.ui.components.InstallButton
import app.handset.store.ui.components.WideButton
import app.handset.store.ui.components.TileAction
import app.handset.store.ui.components.ActionTileGrid
import kotlinx.coroutines.delay
import app.handset.store.ui.components.IosLiquidSwitch
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.R
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.NonCancellable
import app.handset.store.engine.WifiQueue
import app.handset.store.engine.WaitingApp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.handset.store.HandsetApp
import app.handset.store.data.repo.LinkedRelease
import app.handset.store.data.repo.ReleaseLink
import app.handset.store.data.repo.sizeLabel
import app.handset.store.engine.AppInstallManager
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.DeviceScannerEngine
import app.handset.store.engine.InstallEvent
import app.handset.store.engine.InstallEvents
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.StoreShimmerBox
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One release, shown over whatever app its link was tapped in. */
@Composable
fun ReleaseCard(link: ReleaseLink, app: HandsetApp, onOpenPage: () -> Unit, onOpenInStore: (String) -> Unit, onClose: () -> Unit) {
    val str = LocalStrings.current
    var release by remember(link) { mutableStateOf<LinkedRelease?>(null) }
    var looking by remember(link) { mutableStateOf(true) }
    var failed by remember(link) { mutableStateOf(false) }
    var attempt by remember(link) { mutableIntStateOf(0) }
    var preReleases by remember(link) { mutableStateOf(false) }
    var fileHas by remember(link) { mutableStateOf("") }
    // What the store already knows goes up at once, while the site is still being asked.
    val listed by produceState<HandsetAppItem?>(null, link) { value = app.repo.listedBehind(link) }
    LaunchedEffect(link, attempt, preReleases, fileHas) {
        looking = true
        failed = false
        try {
            // Not for every letter typed.
            if (fileHas.isNotEmpty()) delay(500)
            app.applyInstallChoices()
            release = app.repo.linkedRelease(link, preReleases, fileHas.trim())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
        looking = false
    }
    val found = release
    val from = found?.entry?.repoUrl?.let(ReleaseLink::read) ?: link
    // Where else the link can go. The store's own page and the browser are always one tap away.
    val elsewhere = listOfNotNull(
        listed?.let { known -> TileAction("In the store", Icons.Rounded.Storefront) { onOpenInStore(known.id) } },
        leaveTile(str.leaveBrowser, onOpenPage),
    )
    FloatingCard(onClose, glow = found?.entry?.iconUrl ?: listed?.iconUrl.orEmpty()) {
        CardHeader(
            icon = found?.entry?.iconUrl ?: listed?.iconUrl ?: "".takeIf { !looking },
            name = (found?.entry?.name ?: listed?.name)?.removeSuffix("*") ?: link.name,
            about = if (from.host.byPackage) from.host.label else "${from.host.label} · ${from.project}",
            onClose = onClose,
        )
        listed?.summary?.takeIf { it.isNotEmpty() }?.let {
            Text(it, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 8.dp))
        }
        when {
            failed -> {
                Text(str.releaseFailed, style = HandsetType.Body, color = HandsetColors.InkSecondary, modifier = Modifier.padding(end = 8.dp))
                WideButton(str.tryAgain, { attempt++ }, Modifier.padding(end = 8.dp))
                CardTiles(elsewhere)
            }
            looking -> {
                CardLoading(str.releaseLooking)
                CardTiles(elsewhere)
            }
            found != null -> Release(found, if (from.host == link.host) link else from, app, elsewhere)
            else -> {
                Text(
                    if (fileHas.isBlank()) stringResource(R.string.release_no_apk) else "No file for this phone has “${fileHas.trim()}” in its name.",
                    style = HandsetType.Body,
                    color = HandsetColors.InkPrimary,
                    modifier = Modifier.padding(end = 8.dp),
                )
                CardTiles(listOf(followTile(app, link.id) { app.radar.addOrUpdateRepo(link.source, includePre = preReleases, assetFilter = fileHas) }) + elsewhere)
            }
        }
        // A link to one release or file has nothing left to choose.
        if (!failed && !link.host.byPackage && link.tag.isEmpty() && link.file.isEmpty()) {
            ReleaseOptions(preReleases, { preReleases = it }, fileHas, { fileHas = it })
        }
    }
}

@Composable
private fun ReleaseOptions(preReleases: Boolean, onPreReleases: (Boolean) -> Unit, fileHas: String, onFileHas: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(end = 8.dp).heightIn(min = 48.dp).clickable(role = Role.Button) { open = !open },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Wrong file or version?", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, modifier = Modifier.weight(1f))
        Icon(
            if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = if (open) "Hide options" else "Show options",
            tint = HandsetColors.InkSecondary,
            modifier = Modifier.size(22.dp),
        )
    }
    if (open) {
        Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(preReleases, role = Role.Switch, onValueChange = onPreReleases),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(LocalStrings.current.radarTrackPreReleases, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary, modifier = Modifier.weight(1f))
                IosLiquidSwitch(checked = preReleases, onCheckedChange = onPreReleases)
            }
            RadarField(fileHas, onFileHas, FILE_HINT)
        }
    }
}

/** Follows a project in Radar, and says so once it does. */
@Composable
internal fun followTile(app: HandsetApp, id: String, onTrack: suspend () -> Unit): TileAction {
    val str = LocalStrings.current
    val scope = rememberCoroutineScope()
    val radar by remember { app.radar.observeRadarEntries() }.collectAsStateWithLifecycle(emptyList())
    val tracked = radar.any { it.id == id }
    var adding by remember(id) { mutableStateOf(false) }
    return TileAction(
        if (tracked) str.releaseTracked else str.releaseTrack,
        if (tracked) Icons.Rounded.Check else Icons.Rounded.Radar,
        enabled = !adding,
    ) {
        if (!tracked) {
            adding = true
            scope.launch {
                onTrack()
                adding = false
            }
        }
    }
}

/** Where the link goes without Handset. */
internal fun leaveTile(label: String, onLeave: () -> Unit) = TileAction(label, Icons.AutoMirrored.Rounded.OpenInNew, onClick = onLeave)

/** What else can be done from a card, under its main button. */
@Composable
internal fun CardTiles(actions: List<TileAction>) {
    ActionTileGrid(actions, Modifier.padding(end = 8.dp), perRow = actions.size.coerceIn(1, 4), fill = HandsetColors.BgElevated)
}

/** A card at the bottom of the screen, with the app it was opened from still in view behind it. */
@Composable
internal fun FloatingCard(onClose: () -> Unit, glow: String = "", content: @Composable ColumnScope.() -> Unit) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    Box(
        // Android dims the app behind. A tap there closes the card, as it does for a dialog.
        Modifier.fillMaxSize()
            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = LocalStrings.current.closeLabel, onClick = onClose)
            .systemBarsPadding().padding(12.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(shown, enter = fadeIn() + slideInVertically { it / 3 }) {
            Column(
                Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(HandsetDimens.CardRadius))
                    .background(HandsetColors.BgSurface)
                    .iconGlow(glow)
                    // Taps on the card itself stay on it.
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .animateContentSize()
                    .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
internal fun CardLoading(label: String) {
    Column(Modifier.padding(end = 8.dp).semantics { contentDescription = label }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StoreShimmerBox(Modifier.fillMaxWidth().height(40.dp), RoundedCornerShape(HandsetDimens.WellRadius))
        StoreShimmerBox(Modifier.fillMaxWidth().height(110.dp), RoundedCornerShape(HandsetDimens.WellRadius))
    }
}

/** A null [icon] is still being looked up. */
@Composable
internal fun CardHeader(icon: String?, name: String, about: String, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            FastRemoteIcon(url = icon, name = name, iconSize = 48.dp)
        } else {
            StoreShimmerBox(Modifier.size(48.dp), RoundedCornerShape(12.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                name,
                style = HandsetType.CardTitle,
                color = HandsetColors.InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                about,
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onClose) {
            Icon(Icons.Rounded.Close, contentDescription = LocalStrings.current.closeLabel, tint = HandsetColors.InkSecondary)
        }
    }
}

@Composable
private fun Release(found: LinkedRelease, link: ReleaseLink, app: HandsetApp, elsewhere: List<TileAction>) {
    val str = LocalStrings.current
    val context = LocalContext.current
    val entry = found.entry
    var file by remember(found) { mutableStateOf(found.files.first()) }
    var choosing by remember(found) { mutableStateOf(false) }
    // GitHub does not say which package a file holds, so that is known once it is installed.
    var packageName by remember(found) { mutableStateOf(entry.packageName) }
    val states by app.downloader.states.collectAsStateWithLifecycle()
    val progress = states[entry.id] ?: AppInstallProgress.Idle
    val installed by produceState("", progress, packageName) {
        value = withContext(Dispatchers.IO) { DeviceScannerEngine.getInstalledPackagesMap(context)[packageName].orEmpty() }
    }
    // The file can come from the project's F-Droid page, and that is then what Radar follows.
    val radarId = ReleaseLink.read(entry.repoUrl)?.id ?: entry.id

    LaunchedEffect(found) {
        InstallEvents.events.collect { event ->
            if (event is InstallEvent.Success && event.appId == entry.id) {
                packageName = event.packageName
                app.radar.fillPackageNameIfBlank(radarId, event.packageName)
            }
        }
    }

    Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text(
                listOf(entry.latestVersion, if (file == found.files.first()) entry.sizeLabel else sizeLabel(file.sizeBytes))
                    .filter { it.isNotEmpty() }.joinToString(" · "),
                style = HandsetType.Body,
                color = HandsetColors.InkPrimary,
            )
            if (installed.isNotEmpty()) {
                Text(str.releaseInstalled.format(installed), style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = HandsetColors.TrustVerified, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text((if (file == found.files.first()) str.releaseFits else str.releaseRuns).format(file.abiMatch), style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
                Text(file.assetName, style = HandsetType.TileLabel, color = HandsetColors.InkSecondary, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
            if (found.files.size > 1) {
                TextButton(onClick = { choosing = !choosing }) {
                    Text(str.releaseOthers, style = HandsetType.BodySmall, color = HandsetColors.Accent)
                }
            }
        }
        if (choosing) {
            Column(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
                found.files.forEach { other ->
                    Text(
                        listOf(other.assetName, sizeLabel(other.sizeBytes)).filter { it.isNotEmpty() }.joinToString(" · "),
                        style = HandsetType.BodySmall,
                        color = if (other == file) HandsetColors.Accent else HandsetColors.InkPrimary,
                        modifier = Modifier.fillMaxWidth()
                            .clickable(role = Role.Button) { file = other; choosing = false }
                            .heightIn(min = 48.dp).padding(vertical = 14.dp),
                    )
                }
            }
        } else if (entry.notes.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.BgElevated).padding(12.dp),
            ) {
                Text(str.whatChanged, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
                Column(Modifier.padding(top = 4.dp).heightIn(max = 130.dp).verticalScroll(rememberScrollState())) {
                    Text(entry.notes, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                }
            }
        }
        if (progress is AppInstallProgress.Failed) {
            Text(progress.reason, style = HandsetType.BodySmall, color = HandsetColors.DangerLocked)
        }
    }
    val current = installed.isNotEmpty() && !DeviceScannerEngine.computeUpdateState(entry.latestVersion, installed).first
    val open = progress is AppInstallProgress.Installed && packageName.isNotEmpty() || current && progress !is AppInstallProgress.Failed
    InstallButton(
        label = when {
            open -> str.btnOpen
            progress is AppInstallProgress.Failed -> str.btnRetry
            installed.isNotEmpty() -> "Update to ${entry.latestVersion}"
            else -> str.installLabel
        },
        progress = progress,
        onClick = {
            if (open) {
                AppInstallManager.openApp(context, packageName)
            } else {
                app.downloader.startDownloadAndInstall(app.radar.toAppItem(entry.copy(packageName = packageName)), preResolved = file)
            }
        },
        onCancel = { app.downloader.cancelDownload(entry.id) },
        modifier = Modifier.padding(end = 8.dp),
        open = open,
    )
    val wait = if (current || progress !is AppInstallProgress.Idle && progress !is AppInstallProgress.Failed) null else wifiTile(app, entry.id) {
        app.wifi.add(
            listOf(
                WaitingApp(entry.id, entry.name.removeSuffix("*"), entry.iconUrl, packageName, link = if (link.host.byPackage) link else link.copy(file = file.assetName)),
            ),
        )
    }
    val follow = followTile(app, radarId) {
        app.radar.addOrUpdateRepo(entry.repoUrl, entry.name, packageName, entry.includePreReleases, entry.assetFilter.takeIf { it.isNotEmpty() })
    }
    CardTiles(listOfNotNull(follow, wait) + elsewhere)
}

/** Only on mobile data, where waiting saves something. A second tap takes it back. */
@Composable
internal fun wifiTile(app: HandsetApp, id: String, onWait: suspend () -> Unit): TileAction? {
    val str = LocalStrings.current
    val context = LocalContext.current
    val waits by remember { app.wifi.waiting }.collectAsStateWithLifecycle(emptyList())
    val waiting = waits.any { it.id == id }
    val scope = rememberCoroutineScope()
    if (!waiting && !remember { WifiQueue.onMobileData(context) }) return null
    return TileAction(if (waiting) str.wifiWaiting else str.wifiWait, if (waiting) Icons.Rounded.Check else Icons.Rounded.Wifi) {
        // Finishes even when the card is closed right after.
        scope.launch { withContext(NonCancellable) { if (waiting) app.wifi.remove { it.id == id } else onWait() } }
    }
}
