package app.handset.store.ui.screens

import app.handset.store.ui.components.TrustBadges
import app.handset.store.ui.components.WideButton
import app.handset.store.data.repo.PlayRefusal
import app.handset.store.engine.WebPages
import app.handset.store.data.repo.LinkHost
import app.handset.store.data.repo.ReleaseLink
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Surface
import app.handset.store.data.repo.WebPageContent
import app.handset.store.data.repo.AppsInText
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.material3.Button
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.handset.store.HandsetApp
import app.handset.store.data.local.UserPreferences
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.HandsetStrings
import app.handset.store.data.model.TrustTier
import app.handset.store.data.remote.PlayPage
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.SavingsQuote
import app.handset.store.data.repo.SharedApp
import app.handset.store.data.repo.SwapAnswer
import app.handset.store.data.repo.SwapFinder
import app.handset.store.engine.ApkDownloadManager
import app.handset.store.engine.ApkReader
import app.handset.store.engine.AppInstallManager
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.DeviceScannerEngine
import app.handset.store.engine.missingHelper
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.FactTiles
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.StoreShimmerBox
import app.handset.store.ui.components.factsOf
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the page shows about one shared app. */
private class SwapView(
    val shared: SharedApp,
    val answer: SwapAnswer,
    val trackers: Int?,
    val cost: SavingsQuote?,
    /** The apps that give what [cost] pays for. */
    val savers: List<String>,
    val apps: List<HandsetAppItem>,
) {
    fun savingWith(app: HandsetAppItem, str: HandsetStrings, currency: String): String? = cost?.takeIf { app.id in savers }?.let {
        str.swapYouSave.format(ReceiptEngine.formatMoney(it.amount, currency) + if (it.isOneTime) "" else " ${str.factAYear}")
    }
}

@Composable
fun SwapScreen(
    text: String,
    repo: CatalogRepository,
    downloader: ApkDownloadManager,
    prefs: UserPreferences,
    emptyPage: WebPageContent? = null,
    closedSite: String = "",
    onOpenInStore: (String) -> Unit,
    onPaste: (String) -> Unit,
    onClose: () -> Unit,
) {
    val str = LocalStrings.current
    val context = LocalContext.current
    val onlyLink = closedSite.isNotEmpty() || remember(text) { AppsInText.isFromReddit(text) }
    val currency by prefs.currencyFlow.collectAsStateWithLifecycle("USD")
    var asked by rememberSaveable(text) { mutableStateOf(text) }
    var view by remember { mutableStateOf<SwapView?>(null) }
    var searching by remember { mutableStateOf(true) }

    LaunchedEffect(asked, currency) {
        if (emptyPage != null && asked == text) {
            searching = false
            return@LaunchedEffect
        }
        searching = true
        view = null
        try {
            withContext(Dispatchers.Default) {
                lookUp(asked, repo, currency, context) {
                    view = it
                    searching = false
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Whatever was found before the failure stays on screen.
        }
        searching = false
    }

    Column(Modifier.fillMaxSize().background(HandsetColors.BgChassis).systemBarsPadding().imePadding()) {
        TopRow(str.swapTitle, onClose)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(HandsetDimens.CardGap),
        ) {
            val found = view
            if (onlyLink && asked == text) PasteCard(closedSite, onPaste, onClose)
            when {
                found != null -> Answer(found, currency, downloader, prefs, onOpenInStore)
                searching -> Loading(str.swapLooking)
                emptyPage != null && asked == text -> WebEmptyCard(emptyPage) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(emptyPage.url))) }
                }
                onlyLink && asked == text -> Unit
                else -> Text(str.swapWhichApp, style = HandsetType.ScreenTitle, color = HandsetColors.InkPrimary)
            }
            if (!searching) NameField(suggest = { repo.swaps.suggest(it, found?.apps.orEmpty()) }, onAsk = { asked = it })
        }
    }
}

/** While a shared post or web article is being read. */
@Composable
fun ReadingScreen(site: String = "", onClose: () -> Unit) {
    val str = LocalStrings.current
    val heading = if (site.isNotBlank()) "Scanning $site" else str.redditReading
    Column(Modifier.fillMaxSize().background(HandsetColors.BgChassis).systemBarsPadding()) {
        TopRow(heading, onClose)
        Column(Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp)) { Loading(heading) }
    }
}

@Composable
private fun TopRow(title: String, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = HandsetDimens.TopBarHeight).padding(start = HandsetDimens.ScreenPad, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = HandsetType.CardTitle,
            color = HandsetColors.InkPrimary,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        IconButton(onClick = onClose) {
            Icon(Icons.Rounded.Close, contentDescription = LocalStrings.current.closeLabel, tint = HandsetColors.InkPrimary)
        }
    }
}

@Composable
private fun WebEmptyCard(page: WebPageContent, onOpen: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = HandsetColors.BgSurface,
        border = BorderStroke(1.dp, HandsetColors.BorderHairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                page.title.ifBlank { page.host },
                style = HandsetType.CardTitle,
                color = HandsetColors.InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "No app found on ${page.host}. Type its name below.",
                style = HandsetType.Body,
                color = HandsetColors.InkSecondary,
            )
            CardTiles(listOf(leaveTile("Open ${page.host}", onOpen)))
        }
    }
}

/** For a share without words: how to get them here, and automatic/one-tap pickup once copied. */
@Composable
private fun PasteCard(site: String, onPaste: (String) -> Unit, onClose: () -> Unit) {
    val str = LocalStrings.current
    val context = LocalContext.current
    val clipboard = remember { context.getSystemService(ClipboardManager::class.java) }
    val openedAt = remember { System.currentTimeMillis() }
    var copied by remember { mutableStateOf(false) }
    // Android shows the clipboard only to the window in front. Its description says there is text without reading it.
    val inFront = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(inFront) {
        if (!inFront) return@LaunchedEffect
        val about = clipboard.primaryClipDescription
        val fresh = about != null && about.hasMimeType("text/*") && System.currentTimeMillis() - about.timestamp < 10 * 60_000
        copied = fresh
        if (about != null && about.hasMimeType("text/*") &&
            System.currentTimeMillis() - about.timestamp < 10 * 60_000 &&
            about.timestamp > openedAt
        ) {
            val words = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            val cleaned = AppsInText.withoutReddit(words)
            if (cleaned.isNotBlank()) onPaste(words)
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HandsetColors.BgElevated).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (site.isEmpty()) str.pasteTitle else str.webClosed.format(site), style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.semantics { heading() })
        Text(if (site.isEmpty()) str.pasteHint else str.webClosedHint, style = HandsetType.Body, color = HandsetColors.InkSecondary)
        WideButton(
            label = if (copied) str.pasteUse else str.pasteGoBack,
            onClick = {
                val words = if (copied) clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty() else ""
                if (words.isBlank()) onClose() else onPaste(words)
            },
        )
    }
}

/** The shape of the answer, so nothing jumps when it arrives. */
@Composable
private fun Loading(label: String) {
    Column(Modifier.semantics { contentDescription = label }, verticalArrangement = Arrangement.spacedBy(HandsetDimens.CardGap)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            StoreShimmerBox(Modifier.size(64.dp), RoundedCornerShape(16.dp))
            StoreShimmerBox(Modifier.weight(1f).height(28.dp))
        }
        StoreShimmerBox(Modifier.fillMaxWidth().height(100.dp), RoundedCornerShape(HandsetDimens.WellRadius))
        repeat(3) { StoreShimmerBox(Modifier.fillMaxWidth().height(76.dp), RoundedCornerShape(16.dp)) }
    }
}

@Composable
private fun Answer(view: SwapView, currency: String, downloader: ApkDownloadManager, prefs: UserPreferences, onOpenInStore: (String) -> Unit) {
    val str = LocalStrings.current
    val name = SwapFinder.shortName(view.shared.name)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        FastRemoteIcon(url = view.shared.icon, name = name, iconSize = 64.dp)
        Text(
            name,
            style = HandsetType.ScreenTitle,
            color = HandsetColors.InkPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
    FactTiles(factsOf(str, currency, view.cost, view.trackers, view.shared.ads, view.shared.sharesData))
    val answer = view.answer
    if (answer.listed != null) {
        Text(str.swapAlreadyOpen, style = HandsetType.Body, color = HandsetColors.InkSecondary)
        SwapRow(answer.listed, view.apps, downloader, prefs, onOpenInStore)
    }
    if (answer.patched.isNotEmpty() || answer.others.isNotEmpty()) {
        Column(Modifier.padding(top = 6.dp)) {
            Text(str.swapTo, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.semantics { heading() })
        }
        (answer.patched.take(2) + answer.others).forEach { SwapRow(it, view.apps, downloader, prefs, onOpenInStore, view.savingWith(it, str, currency)) }
    }
    if (answer.isEmpty) {
        Text(str.swapNothing, style = HandsetType.Body, color = HandsetColors.InkSecondary)
        val app = LocalContext.current.applicationContext as HandsetApp
        val pkg = view.shared.packageName
        var refusal by remember(pkg) { mutableStateOf<PlayRefusal?>(null) }
        val onPlay by produceState<HandsetAppItem?>(null, pkg) {
            value = try {
                val offer = app.play.offers(listOf(pkg).filter(ReleaseLink::isPackage)).firstOrNull()
                val shelf = offer?.takeIf { !it.canInstall || it.caution != null }?.let { app.repo.onOpenShelf(pkg) }
                val entry = shelf?.let { app.repo.linkedRelease(it) }?.entry ?: offer?.takeIf { it.canInstall }?.entry
                refusal = if (entry == null) offer?.refusal else offer?.caution
                entry?.let(app.radar::toAppItem)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        refusal?.let { Text("${LinkHost.PLAY.label}: ${str.playRefused[it.ordinal]}", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary) }
        onPlay?.let { SwapRow(it, view.apps, downloader, prefs, onOpenInStore) }
    }
}

@Composable
private fun SwapRow(
    app: HandsetAppItem,
    apps: List<HandsetAppItem>,
    downloader: ApkDownloadManager,
    prefs: UserPreferences,
    onOpenInStore: (String) -> Unit,
    saving: String? = null,
) {
    val str = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val states by downloader.states.collectAsStateWithLifecycle()
    val progress = states[app.id] ?: AppInstallProgress.Idle
    val installed by produceState(emptySet<String>(), progress) {
        value = withContext(Dispatchers.IO) { DeviceScannerEngine.getInstalledPackagesMap(context).keys }
    }
    val patched = app.trustTier == TrustTier.UNOFFICIAL
    // A patched build often keeps the original's package, so "installed" may mean the original.
    val mine = app.packageName in installed && (!patched || AppInstallManager.isInstalledByThisStore(context, app.packageName))
    var warn by remember { mutableStateOf(false) }

    fun install() = downloader.startDownloadAndInstall(app)
    fun start() {
        scope.launch {
            when {
                // It needs a second app first, and the store's page explains that.
                missingHelper(app, apps, installed) != null -> onOpenInStore(app.id)
                patched && !prefs.unofficialAckFlow.first() -> warn = true
                else -> install()
            }
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HandsetColors.BgElevated)
            .clickable(enabled = app.isFromPlay || !app.id.startsWith("radar:")) { if (app.isFromPlay) WebPages.openPlay(context, app.packageName) else onOpenInStore(app.id) }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FastRemoteIcon(url = app.iconUrl, name = app.name, iconSize = 44.dp)
        Column(Modifier.weight(1f)) {
            Text(app.name.removeSuffix("*"), style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (saving != null) Text(saving, style = HandsetType.BodySmall, color = HandsetColors.Lime)
            TrustBadges(app, Modifier.padding(vertical = 3.dp))
            Text(app.summary, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        IosAppActionPill(
            label = when {
                mine -> str.btnOpen
                progress is AppInstallProgress.Failed -> str.btnRetry
                else -> str.installLabel.uppercase()
            },
            variant = if (mine) ActionPillVariant.SECONDARY_GRAY else ActionPillVariant.GET,
            progress = progress,
            onClick = { if (mine) AppInstallManager.openApp(context, app.packageName) else start() },
            onCancel = { downloader.cancelDownload(app.id) },
        )
    }
    if (warn) {
        HandsetAlertDialog(
            onDismissRequest = { warn = false },
            title = { Text(app.name.removeSuffix("*"), style = HandsetType.CardTitle, color = HandsetColors.InkPrimary) },
            text = { Text(str.swapPatchedWarning, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary) },
            confirmButton = {
                TextButton(onClick = { warn = false; install() }) {
                    Text(str.installLabel, style = HandsetType.Body, color = HandsetColors.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { warn = false }) { Text(str.cancelLabel, style = HandsetType.Body, color = HandsetColors.InkSecondary) }
            },
        )
    }
}

/** What to install instead of the app a Play Store link leads to. With nothing to offer, Play Store opens at once. */
@Composable
fun PlayCard(
    packageName: String,
    app: HandsetApp,
    prefs: UserPreferences,
    onOpenInStore: (String) -> Unit,
    onOpenPlay: () -> Unit,
    onClose: () -> Unit,
) {
    val str = LocalStrings.current
    val context = LocalContext.current
    var view by remember(packageName) { mutableStateOf<SwapView?>(null) }
    var currency by remember { mutableStateOf("USD") }
    LaunchedEffect(packageName) {
        try {
            app.applyInstallChoices()
            currency = prefs.currencyFlow.first()
            withContext(Dispatchers.Default) {
                lookUp("market://details?id=$packageName", app.repo, currency, context) { if (!it.answer.isEmpty) view = it }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Whatever was found before the failure stays on the card.
        }
        if (view == null) onOpenPlay()
    }
    val found = view
    FloatingCard(onClose) {
        CardHeader(
            icon = found?.shared?.icon,
            name = found?.shared?.name?.let(SwapFinder::shortName) ?: packageName,
            about = "Google Play",
            onClose = onClose,
        )
        if (found == null) {
            CardLoading(str.swapLooking)
        } else {
            val answer = found.answer
            val listed = answer.listed
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (listed != null) {
                    Text(str.swapAlreadyOpen, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                    SwapRow(listed, found.apps, app.downloader, prefs, onOpenInStore)
                } else {
                    val facts = factsOf(str, currency, found.cost, found.trackers, found.shared.ads, found.shared.sharesData)
                    if (facts.isNotEmpty()) {
                        Text(
                            facts.joinToString(" · ") { "${it.value} ${it.note}" },
                            style = HandsetType.BodySmall,
                            color = HandsetColors.TrustUnofficial,
                        )
                    }
                    Text(str.swapTo, style = HandsetType.Body, color = HandsetColors.InkPrimary, modifier = Modifier.semantics { heading() })
                    (answer.patched.take(1) + answer.others).take(3).forEach { SwapRow(it, found.apps, app.downloader, prefs, onOpenInStore, found.savingWith(it, str, currency)) }
                }
            }
        }
        val first = found?.answer?.run { listed ?: patched.firstOrNull() ?: others.firstOrNull() }
        CardTiles(listOfNotNull(first?.let { wifiTile(app, it.id) { app.wifi.addApps(listOf(it)) } }, leaveTile(str.leavePlay, onOpenPlay)))
    }
}

/** For links that do not name an app, and for when the wrong one was found. */
@Composable
private fun NameField(suggest: (String) -> List<String>, onAsk: (String) -> Unit) {
    val str = LocalStrings.current
    var typed by rememberSaveable { mutableStateOf("") }
    fun ask(name: String) {
        if (name.isBlank()) return
        typed = ""
        onAsk(name.trim())
    }
    Column(Modifier.padding(top = 6.dp)) {
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = HandsetType.Body.copy(color = HandsetColors.InkPrimary),
            label = { Text(str.swapTypeName, color = HandsetColors.InkSecondary) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = HandsetColors.InkSecondary) },
            shape = RoundedCornerShape(HandsetDimens.WellRadius),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { ask(typed) }),
        )
        remember(typed) { suggest(typed) }.forEach { name ->
            Text(
                name,
                style = HandsetType.Body,
                color = HandsetColors.InkPrimary,
                modifier = Modifier.fillMaxWidth().clickable { ask(name) }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 13.dp),
            )
        }
    }
}

/** Shows what our own list knows at once, then again with what Play and the phone itself say. */
private suspend fun lookUp(text: String, repo: CatalogRepository, currency: String, context: Context, show: (SwapView) -> Unit) {
    val apps = repo.observeAllApps().first { it.isNotEmpty() }
    val named = repo.swaps.read(text, apps) ?: return
    val pkg = named.packageName
    val price = repo.priceOf(pkg)
    fun view(shared: SharedApp, trackers: Int?) = SwapView(
        shared = shared,
        answer = repo.swaps.find(shared, apps),
        trackers = trackers,
        cost = ReceiptEngine.computeSavingsDetail(price, currency),
        savers = price?.saves.orEmpty(),
        apps = apps,
    )
    val counted = repo.trackers[pkg]?.count
    val stored = repo.swaps.original(pkg)
    val known = if (stored == null) named else named.copy(
        name = stored.name,
        genre = stored.genre,
        ads = stored.ads,
        sharesData = stored.shares,
    )
    if (known.name.isNotBlank()) show(view(known, counted))
    if (pkg.isEmpty()) return
    // Some apps have no Play page in every country. What we know is enough then.
    val page = PlayPage.read(pkg)?.let { it.copy(name = known.name.ifBlank { it.name }) }
    val shared = page ?: known.takeIf { it.name.isNotBlank() } ?: return
    show(view(shared, counted))
    ApkReader.trackersIn(context, pkg)?.let { show(view(shared, it.size)) }
}
