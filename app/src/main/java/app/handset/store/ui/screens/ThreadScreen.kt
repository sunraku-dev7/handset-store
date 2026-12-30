package app.handset.store.ui.screens

import java.io.File
import app.handset.store.data.repo.SharedApp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import app.handset.store.data.repo.PlayRefusal
import androidx.compose.material.icons.rounded.Radar
import app.handset.store.data.repo.LinkHost
import app.handset.store.engine.WebPages
import app.handset.store.engine.AppInstallManager
import app.handset.store.data.repo.SwapFinder
import app.handset.store.data.repo.PlayApp
import androidx.compose.runtime.mutableStateListOf
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Surface
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.repo.WebPageContent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wifi
import app.handset.store.data.cards.CardItem
import app.handset.store.data.cards.ShareCard
import app.handset.store.data.cards.ShareCards
import app.handset.store.data.model.HandsetStrings
import app.handset.store.data.model.TrustTier
import app.handset.store.data.remote.HandsetApi
import app.handset.store.engine.WaitingApp
import app.handset.store.engine.WifiQueue
import app.handset.store.engine.missingHelper
import app.handset.store.ui.components.ActionTileGrid
import app.handset.store.ui.components.TileAction
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.handset.store.HandsetApp
import app.handset.store.data.repo.FoundApp
import app.handset.store.data.repo.LinkedRelease
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.DeviceScannerEngine
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every app a shared comment, post or web page recommends, to install, plan or pass on together. [saved] shows the ones kept for Wi-Fi. */
@Composable
fun ThreadScreen(
    shared: List<FoundApp>,
    app: HandsetApp,
    saved: Boolean = false,
    source: WebPageContent? = null,
    onOpenApp: ((HandsetAppItem) -> Unit)? = null,
    onClose: () -> Unit,
) {
    val str = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var found by remember(shared) { mutableStateOf(shared) }
    // A few apps from a comment are all wanted. From an article people choose.
    val pickAll = saved || source == null && shared.size <= 10
    val picked = remember(shared) { mutableStateMapOf<String, Boolean>().apply { found.forEach { put(it.id, pickAll) } } }
    var installed by remember { mutableStateOf(emptySet<String>()) }
    var listed by remember { mutableStateOf(emptyList<HandsetAppItem>()) }
    // Helpers somebody unticked, or that are on the phone by now.
    val refused = remember(shared) { mutableStateListOf<String>() }
    val waits by remember { app.wifi.waiting }.collectAsStateWithLifecycle(emptyList())
    val radar by remember { app.radar.observeRadarEntries() }.collectAsStateWithLifecycle(emptyList())
    val problems = remember(shared) { mutableStateMapOf<String, String>() }
    var queue by remember { mutableStateOf<Job?>(null) }
    var planned by remember(shared) { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val madeLinks = remember(shared) { mutableMapOf<List<String>, String>() }
    val onMobileData = remember { WifiQueue.onMobileData(context) }
    val states by app.downloader.states.collectAsStateWithLifecycle()

    LaunchedEffect(shared) {
        installed = withContext(Dispatchers.IO) { DeviceScannerEngine.getInstalledPackagesMap(context).keys }
        // Someone saved these on purpose, and one already here is an update.
        if (!saved) shared.forEach { if (it.packageName in installed) picked[it.id] = false }
        listed = app.repo.observeAllApps().first { it.isNotEmpty() }
    }
    // Until Play answers, or when it does not, these rows only lead to the Play Store.
    LaunchedEffect(shared) {
        val names = shared.mapNotNull { one -> one.play?.takeIf { !it.canInstall }?.packageName }
        val offers = try {
            app.play.offers(names).associateBy { it.packageName }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyMap()
        }
        found = found.map { one ->
            val offer = one.play?.let { offers[it.packageName] } ?: return@map one
            val name = SwapFinder.shortName(offer.name).ifBlank { one.name }
            one.describedBy(PlayApp(offer.packageName, name, offer.icon, offer.about, offer.canInstall, offer.refusal, offer.price, offer.caution))
                // Nobody should get one of these without having chosen it.
                .also { if (offer.caution != null) picked[one.id] = false }
        }
        val shelves = coroutineScope {
            names.filter { name -> offers[name]?.let { !it.canInstall || it.caution != null } == true }.map { async { it to app.repo.onOpenShelf(it) } }.awaitAll().toMap()
        }
        found = found.map { one ->
            val shelf = one.play?.let { shelves[it.packageName] } ?: return@map one
            one.from(shelf).also { picked[it.id] = picked[one.id] == true }
        }.distinctBy { it.id }
        // For a paid app nobody shares openly, the best free one for the same job that is not in the list yet.
        val all = app.repo.observeAllApps().first { it.isNotEmpty() }
        val free = withContext(Dispatchers.Default) {
            val taken = found.map { it.id }.toMutableSet()
            found.mapNotNull { it.play?.takeIf { play -> play.refusal == PlayRefusal.PAID } }.mapNotNull { play ->
                val known = app.repo.swaps.knownName(play.packageName) ?: return@mapNotNull null
                app.repo.swaps.find(SharedApp(play.packageName, known), all).others.firstOrNull { taken.add(it.id) }?.let { play.packageName to it }
            }.toMap()
        }
        found = found.map { one ->
            val swap = one.play?.let { free[it.packageName] } ?: return@map one
            FoundApp(swap, null, via = "Instead of ${one.name}").also { picked[it.id] = false }
        }
    }
    // MicroG and the like join, ticked and first, once a chosen app needs them. Without them it opens to an error.
    val pickable = found.filter { it.play?.canInstall != false }
    val wanted = pickable.filter { picked[it.id] == true }
    val helpers = remember(wanted, listed, installed) {
        wanted.mapNotNull { one -> one.app?.let { missingHelper(it, listed, installed) } }.distinctBy { it.id }
            .map { helper -> found.firstOrNull { it.id == helper.id } ?: FoundApp(helper, null) }
    }
    val rows = (helpers + found).distinctBy { it.id }
    val chosen = (helpers.filter { it.id !in refused } + wanted).distinctBy { it.id }

    /** The app to install for [item], once its file is on the phone. */
    suspend fun fetch(item: FoundApp): Pair<HandsetAppItem, AppInstallProgress.ReadyToInstall>? {
        problems.remove(item.id)
        val kept = waits.firstOrNull { it.id == item.id }
        val keptFile = kept?.ready()
        val keptItem = if (keptFile != null) app.wifi.itemOf(kept) else null
        if (keptFile != null && keptItem != null) return keptItem to AppInstallProgress.ReadyToInstall(kept.version, keptFile.path)
        var release: LinkedRelease? = null
        if (item.app == null) {
            app.downloader.setResolving(item.id)
            release = try {
                item.link?.let { app.repo.linkedRelease(it) }
            } catch (cancelled: CancellationException) {
                app.downloader.clearResolving(item.id)
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (release == null) {
                app.downloader.clearResolving(item.id)
                problems[item.id] = str.threadNoFile
                return null
            }
        }
        val target = item.app ?: app.radar.toAppItem(release!!.entry)
        val done = app.downloader.fetch(target, preResolved = release?.files?.first())
        return (done as? AppInstallProgress.ReadyToInstall)?.let { target to it }
    }

    suspend fun install(item: FoundApp, file: Pair<HandsetAppItem, AppInstallProgress.ReadyToInstall>?) {
        val (target, ready) = file ?: return
        app.downloader.startDownloadAndInstall(target, expectedVersion = ready.versionTag, downloaded = File(ready.filePath))
        // Android asks about one app at a time.
        if (app.downloader.settled(item.id) is AppInstallProgress.Installed) {
            // Like the apps from Play itself, it is in no list of ours, so Radar has to keep it.
            item.link?.takeIf { item.play != null && it.host != LinkHost.PLAY }?.let { withContext(NonCancellable) { app.radar.addOrUpdateRepo(it.source, item.name) } }
            picked[item.id] = false
            refused += item.id
        }
    }

    Column(Modifier.fillMaxSize().background(HandsetColors.BgChassis).systemBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = HandsetDimens.TopBarHeight).padding(start = HandsetDimens.ScreenPad, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (saved) str.wifiTitle else str.threadFound.format(found.size),
                style = HandsetType.CardTitle,
                color = HandsetColors.InkPrimary,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = str.closeLabel, tint = HandsetColors.InkPrimary)
            }
        }
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = HandsetDimens.ScreenPad),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (source != null && !saved) {
                item("page_source") {
                    PageSourceCard(
                        source = source,
                        found = found,
                        onOpenPage = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source.url)))
                            }
                        },
                    )
                }
            }
            if (pickable.size > 1 && !saved) {
                item("selection_bar") {
                    val installedCount = found.count { it.packageName in installed }
                    val allPicked = wanted.size == pickable.size
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            buildString {
                                append("${chosen.size} of ${rows.count { it.play?.canInstall != false }} selected")
                                if (installedCount > 0) append(" · $installedCount installed")
                            },
                            style = HandsetType.BodySmall,
                            color = HandsetColors.InkSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = HandsetColors.BgWell,
                            border = BorderStroke(1.dp, HandsetColors.BorderHairline),
                            modifier = Modifier.clip(RoundedCornerShape(999.dp)).clickable {
                                pickable.forEach { picked[it.id] = !allPicked || installedCount > 0 && it.packageName !in installed }
                                planned = false
                            },
                        ) {
                            Text(
                                text = if (allPicked) {
                                    if (installedCount > 0) "New only" else "Clear"
                                } else {
                                    "Select all"
                                },
                                style = HandsetType.TileLabel,
                                color = HandsetColors.Accent,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
            items(rows, key = { it.id }) { item ->
                if (item.play?.canInstall == false) {
                    PlayRow(item.play, installed = item.packageName in installed)
                    return@items
                }
                val progress = states[item.id] ?: AppInstallProgress.Idle
                FoundRow(
                    item = item,
                    checked = chosen.any { it.id == item.id },
                    installed = item.packageName in installed || progress is AppInstallProgress.Installed,
                    progress = progress,
                    problem = problems[item.id] ?: (progress as? AppInstallProgress.Failed)?.reason,
                    waiting = waits.firstOrNull { it.id == item.id },
                    onCheck = {
                        if (helpers.any { helper -> helper.id == item.id }) {
                            if (it) refused -= item.id else refused += item.id
                        }
                        if (found.any { one -> one.id == item.id }) picked[item.id] = it
                        planned = false
                    },
                    onOpen = item.app?.let { listed -> onOpenApp?.let { open -> { open(listed) } } },
                    onInstall = { app.work.launch { install(item, fetch(item)) } },
                    onCancel = { app.downloader.cancelDownload(item.id) },
                )
            }
        }
        val running = queue?.isActive == true
        Column(
            Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val some = chosen.isNotEmpty()
            val tracked = chosen.all { item -> item.link == null || radar.any { it.id == item.id } }
            val allWait = some && chosen.all { item -> waits.any { it.id == item.id } }
            ActionTileGrid(
                if (saved) {
                    listOf(
                        TileAction(str.removeLabel, Icons.Rounded.Delete, enabled = some && !running) {
                            val gone = chosen.map { it.id }.toSet()
                            scope.launch { app.wifi.remove { it.id in gone } }
                            found = found.filterNot { it.id in gone }
                            gone.forEach(picked::remove)
                            if (found.isEmpty()) onClose()
                        },
                    )
                } else {
                    listOfNotNull(
                        TileAction(
                            if (planned) str.inPlanLabel else str.addToPlan,
                            if (planned) Icons.Rounded.Check else Icons.Rounded.Add,
                            enabled = some && !planned,
                        ) {
                            planned = true
                            scope.launch {
                                // A plan holds apps the store knows, and following a project makes it one.
                                val ids = chosen.map { item ->
                                    item.link?.let { app.radar.addOrUpdateRepo(it.source, includePre = false).getOrNull()?.id } ?: item.id
                                }
                                app.repo.addToPlan(ids)
                            }
                        },
                        TileAction(
                            if (tracked) str.releaseTracked else str.releaseTrack,
                            if (tracked) Icons.Rounded.Check else Icons.Rounded.Radar,
                            enabled = !tracked,
                        ) {
                            val links = chosen.mapNotNull { it.link }
                            scope.launch { withContext(NonCancellable) { links.forEach { app.radar.addOrUpdateRepo(it.source) } } }
                        }.takeIf { chosen.any { it.link != null } },
                        TileAction(str.shareAsLink, Icons.Rounded.Share, enabled = some && !sharing) {
                            sharing = true
                            scope.launch {
                                try {
                                    shareList(context, chosen, str, madeLinks)
                                } finally {
                                    sharing = false
                                }
                            }
                        },
                        TileAction(
                            if (allWait) str.wifiWaiting else str.wifiWait,
                            if (allWait) Icons.Rounded.Check else Icons.Rounded.Wifi,
                            enabled = some && !allWait && !running,
                        ) {
                            val later = chosen
                            scope.launch {
                                withContext(NonCancellable) {
                                    app.wifi.addApps(later.mapNotNull { it.app })
                                    app.wifi.add(later.mapNotNull { one -> one.link?.let { WaitingApp(one.id, one.name, one.icon, one.packageName, it) } })
                                }
                            }
                        }.takeIf { onMobileData },
                    )
                },
            )
            Button(
                enabled = running || some,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                onClick = {
                    if (running) {
                        queue?.cancel()
                        rows.forEach { app.downloader.cancelDownload(it.id) }
                    } else {
                        val list = chosen
                        // Not tied to this page, so the list carries on after it is closed.
                        queue = app.work.launch {
                            app.applyInstallChoices()
                            // The next ones download while Android asks about the one before.
                            val files = list.map { async { fetch(it) } }
                            list.forEachIndexed { index, item -> install(item, files[index].await()) }
                            queue = null
                        }
                    }
                },
            ) {
                Text(if (running) str.threadStop else if (some) str.threadInstall.format(chosen.size) else str.installLabel, style = HandsetType.Body)
            }
        }
    }
}

/** A page anyone can open, for people who are signed in. Everyone else sends the same list as text. */
private suspend fun shareList(context: Context, chosen: List<FoundApp>, str: HandsetStrings, made: MutableMap<List<String>, String>) {
    val names = chosen.map { it.name }
    val card = ShareCard(
        title = (names.take(3).joinToString() + if (names.size > 3) " +${names.size - 3}" else "").take(120),
        items = chosen.map { item -> item.link?.let { CardItem(item.name, it.source) } ?: cardItemFor(item.app!!) }.take(ShareCards.MAX_ITEMS),
    )
    val ids = chosen.map { it.id }
    val token = context.getSharedPreferences("handset_account", Context.MODE_PRIVATE).getString("token", "").orEmpty()
    if (token.isNotEmpty() && ids !in made) {
        runCatching { HandsetApi.cardLink(HandsetApi.publishCard(token, card)) }
            .onFailure { if (it is CancellationException) throw it }
            .onSuccess { made[ids] = it }
    }
    val link = made[ids]
    if (link == null) Toast.makeText(context, if (token.isEmpty()) str.shareSignIn else str.shareFailed, Toast.LENGTH_LONG).show()
    val text = if (link != null) "${card.title}\n$link" else ShareCards.asText(card)
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), str.shareAsLink))
}

@Composable
private fun PageSourceCard(
    source: WebPageContent,
    found: List<FoundApp>,
    onOpenPage: () -> Unit,
) {
    val sources = found.map { it.via }.filter { it.isNotBlank() && !it.startsWith("Instead of ") && it != "Google Play swap" }.distinct()
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = HandsetColors.BgSurface,
        border = BorderStroke(1.dp, HandsetColors.BorderHairline),
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(999.dp), color = HandsetColors.BgWell) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Rounded.Language, contentDescription = null, tint = HandsetColors.Accent, modifier = Modifier.size(14.dp))
                        Text(source.host, style = HandsetType.TileLabel, color = HandsetColors.InkPrimary)
                    }
                }
                if (sources.isNotEmpty()) {
                    Text(
                        sources.take(3).joinToString(" · "),
                        style = HandsetType.BodySmall,
                        color = HandsetColors.InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                IconButton(onClick = onOpenPage, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open web page", tint = HandsetColors.InkSecondary, modifier = Modifier.size(17.dp))
                }
            }
            Text(
                source.title.ifBlank { source.host },
                style = HandsetType.CardTitle,
                color = HandsetColors.InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Paid, or not for this phone. It can only be opened in the Play Store, so there is nothing to tick. */
@Composable
private fun PlayRow(play: PlayApp, installed: Boolean) {
    val str = LocalStrings.current
    val context = LocalContext.current
    fun open() {
        if (!installed || !AppInstallManager.openApp(context, play.packageName)) WebPages.openPlay(context, play.packageName)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HandsetColors.BgWell)
            .border(1.dp, HandsetColors.BorderHairline, RoundedCornerShape(16.dp))
            .clickable { open() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // As wide as the tick box of the other rows.
        Spacer(Modifier.width(24.dp))
        FastRemoteIcon(url = play.icon, name = play.name, iconSize = 44.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(play.name, style = HandsetType.Body.copy(fontWeight = FontWeight.SemiBold), color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                play.refusal?.let { listOf(str.playRefused[it.ordinal], play.price.takeIf { _ -> it == PlayRefusal.PAID }.orEmpty()) }
                    ?.filter { it.isNotEmpty() }?.joinToString(" · ") ?: play.about.ifEmpty { LinkHost.PLAY.label },
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IosAppActionPill(
            label = if (installed) str.btnOpen else str.leavePlay,
            variant = ActionPillVariant.SECONDARY_GRAY,
            onClick = ::open,
        )
    }
}

@Composable
private fun FoundRow(
    item: FoundApp,
    checked: Boolean,
    installed: Boolean,
    progress: AppInstallProgress,
    problem: String?,
    waiting: WaitingApp?,
    onCheck: (Boolean) -> Unit,
    onOpen: (() -> Unit)?,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
) {
    val str = LocalStrings.current
    val name = item.name
    val icon = item.icon
    val isSwap = item.via.startsWith("Instead of ") || item.via == "Google Play swap"
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (checked) HandsetColors.BgSurface else HandsetColors.BgWell)
            .border(1.dp, if (checked) HandsetColors.BorderActive else HandsetColors.BorderHairline, RoundedCornerShape(16.dp))
            .toggleable(checked, role = Role.Checkbox, onValueChange = onCheck)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        FastRemoteIcon(url = icon, name = name, iconSize = 44.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = HandsetType.Body.copy(fontWeight = FontWeight.SemiBold), color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.via.isNotBlank() || item.app?.trustTier == TrustTier.UNOFFICIAL) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (item.app?.trustTier == TrustTier.UNOFFICIAL) {
                        Surface(shape = RoundedCornerShape(999.dp), color = HandsetColors.TrustUnofficialDim) {
                            Text(
                                "Patched",
                                style = HandsetType.Telemetry.copy(fontSize = 10.sp),
                                color = HandsetColors.TrustUnofficial,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (item.via.isNotBlank()) {
                        Surface(
                            modifier = Modifier.weight(1f, fill = false),
                            shape = RoundedCornerShape(999.dp),
                            color = if (isSwap) HandsetColors.TrustVerifiedDim else HandsetColors.BgElevated,
                        ) {
                            Text(
                                item.via,
                                style = HandsetType.Telemetry.copy(fontSize = 10.sp),
                                color = if (isSwap) HandsetColors.TrustVerified else HandsetColors.InkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            Text(
                item.app?.summary ?: item.play?.about?.ifEmpty { null } ?: item.link?.let { "${it.host.label} · ${it.project}" }.orEmpty(),
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            item.play?.caution?.let { Text(str.playRefused[it.ordinal], style = HandsetType.BodySmall, color = HandsetColors.TrustUnofficial) }
            if (problem != null) Text(problem, style = HandsetType.BodySmall, color = HandsetColors.DangerLocked)
            if (waiting != null) {
                val here = waiting.ready() != null
                Text(
                    if (here) str.wifiReady else str.wifiWaiting,
                    style = HandsetType.BodySmall,
                    color = if (here) HandsetColors.TrustVerified else HandsetColors.InkSecondary,
                )
            }
            if (installed) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = HandsetColors.TrustVerified, modifier = Modifier.size(16.dp))
                    Text(str.installedBadge, style = HandsetType.BodySmall, color = HandsetColors.TrustVerified)
                }
            }
        }
        if (progress !is AppInstallProgress.Idle && progress !is AppInstallProgress.Installed && progress !is AppInstallProgress.Failed) {
            IosAppActionPill(
                label = str.installLabel,
                variant = ActionPillVariant.GET,
                progress = progress,
                onClick = onInstall,
                onCancel = onCancel,
            )
        } else if (onOpen != null) {
            IconButton(onClick = onOpen, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open app details", tint = HandsetColors.InkSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }
}
