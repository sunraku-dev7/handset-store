package app.handset.store.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.handset.store.HandsetApp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.OnPhone
import app.handset.store.data.model.TrustTier
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.ReceiptLine
import app.handset.store.data.repo.ReceiptResult
import app.handset.store.data.repo.SavingsQuote
import app.handset.store.data.repo.SharedApp
import app.handset.store.data.repo.SwapFinder
import app.handset.store.data.repo.isAssistant
import app.handset.store.data.repo.planOrder
import app.handset.store.engine.DeviceScannerEngine
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.LocalOpenDetailKey
import app.handset.store.ui.components.LocalReducedMotion
import app.handset.store.ui.components.RollingNumber
import app.handset.store.ui.components.iconColor
import app.handset.store.ui.components.pictureAt
import app.handset.store.ui.components.pressSink
import app.handset.store.ui.components.sharedAppIcon
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalHandsetSounds
import coil3.compose.AsyncImage
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long a card stays before the next one comes, in milliseconds. */
private const val CARD_TIME = 3_000L

/** The same after someone touched the cards, so that they can read on. */
private const val REST_TIME = 12_000L

/** How often the cards can go round before they run out, which nobody reaches. */
private const val ROUNDS = 1_000

/** The least height of what is under the title of a card. */
private val ART = 210.dp

/** How far what is on a card lags behind the card itself. */
private val DEPTH = 48.dp

/** Where an app's page was opened from, when that was a card. */
internal const val CARD_ORIGIN = "moment"

/** Round at the top only. The rest of a screenshot is below the edge of the card. */
private val SHOT = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)

internal val ReceiptResult.paidLines: List<ReceiptLine>
    get() = activeLines.filter { (it.yearlySavings ?: 0.0) > 0.0 && (includeUnofficialInTotal || !it.isUnofficial) }.distinctBy { it.fromLabel }

/** An app on this phone, what the store has to use instead, and what that brings. Stars mark words, as in [Story]. */
internal data class SwapIdea(val packageName: String, val name: String, val app: HandsetAppItem, val why: String)

internal sealed interface HomeCard {
    /** [at] is its place in [STORIES]. */
    data class Today(val at: Int) : HomeCard
    /** What this phone could save, or an offer to look when nothing is known yet. */
    data object CouldSave : HomeCard
    data class Swap(val idea: SwapIdea) : HomeCard
    data class Saved(val recap: SavedSoFar) : HomeCard
    data object Share : HomeCard
    data object Debloat : HomeCard
    data object Devices : HomeCard
    data object Updates : HomeCard
    /** [at] is its place in [ASKS]. */
    data class Submit(val at: Int) : HomeCard

    val key: String get() = if (this is Swap) "swap:${idea.packageName}" else this::class.java.name
}

/**
 * Well known apps on this phone that nothing here stands in for yet. [fromFile] says which ones did not come from an app
 * store. Such a copy is likely patched already when the store has a patched build of it, and counts as swapped.
 * An app without a [why] is no idea at all.
 */
internal fun swapIdeas(
    onPhone: OnPhone,
    finder: SwapFinder,
    apps: List<HandsetAppItem>,
    fromFile: (String) -> Boolean,
    why: (packageName: String, name: String, app: HandsetAppItem) -> String?,
): List<SwapIdea> {
    val have = apps.filter { it in onPhone && it.trustTier != TrustTier.UNOFFICIAL }
    val jobsDone = have.mapNotNull { finder.jobOf(it.id, it.name, it.summary) }
    return onPhone.packages.sorted().mapNotNull { pkg ->
        val name = finder.knownName(pkg) ?: return@mapNotNull null
        val answer = finder.find(SharedApp(pkg, name), apps)
        if (answer.listed != null || answer.patched.any { it in onPhone } || answer.patched.isNotEmpty() && fromFile(pkg)) return@mapNotNull null
        val jobDone = answer.job in jobsDone || have.any { pkg in it.replaces }
        // One that does only part of the job is no fair swap.
        (answer.patched + if (jobDone) emptyList() else answer.others).filter { it.id !in answer.job?.partly.orEmpty() }
            .firstNotNullOfOrNull { app -> why(pkg, name, app)?.let { SwapIdea(pkg, name, app, it) } }
    }.distinctBy { it.app.id }
}

/** Ways to ask for an app, a title and a line of text each. */
internal val ASKS = listOf(
    "Know a great free app?" to "Send us its link. *Everyone can get it* once it is in the store.",
    "Missing an app here?" to "Paste its link and Handset *fills in most of the form* for you.",
    "Did you make an app?" to "Put it in the store and *read what people think* of it.",
    "Which app do you use most?" to "If it is free and open, *others may like it too*.",
)

/**
 * Four for [day], counted from 1970: the money, an app with its story, an ask for new apps, and something Handset can do.
 * All but the first change every day. [nothingLeft] is true when every saving on this phone is already made.
 */
internal fun homeCards(day: Long, story: Int, swaps: List<SwapIdea>, recap: SavedSoFar?, nothingLeft: Boolean): List<HomeCard> {
    val saved = recap?.let { HomeCard.Saved(it) }
    val money = saved?.takeIf { nothingLeft } ?: HomeCard.CouldSave
    val can = listOfNotNull(saved?.takeIf { it != money }, HomeCard.Share, HomeCard.Debloat, HomeCard.Devices, HomeCard.Updates)
    // A swap is the best thing it can do, so that comes every other day.
    val turn = day.floorDiv(2)
    val feature = if (swaps.isNotEmpty() && day.mod(2) == 0) HomeCard.Swap(swaps[turn.mod(swaps.size)]) else can[(if (swaps.isEmpty()) day else turn).mod(can.size)]
    return listOf(money, HomeCard.Today(story), HomeCard.Submit(day.mod(ASKS.size)), feature)
}

/** Where a card is: 0 in the middle, 1 when it has gone to the left, -1 when it is still on the right. */
private class CardSpot(val current: Boolean, val offset: () -> Float)

private val LocalCardSpot = compositionLocalOf { CardSpot(false) { 0f } }

/** What the words on a card are written with, black or white. */
private val LocalCardInk = compositionLocalOf { HandsetColors.OnTile }

/** What one card says. Stars mark words in [text], as in [Story]. */
private class Words(val title: String, val text: String, val action: String, val onClick: () -> Unit)

/** The story of the day, and what Handset can do for this phone. */
@Composable
internal fun HomeCards(
    apps: List<HandsetAppItem>,
    onPhone: OnPhone,
    receipt: ReceiptResult?,
    recap: SavedSoFar?,
    currency: String,
    onOpenScan: () -> Unit,
    onOpenApp: (HandsetAppItem) -> Unit,
    onDebloat: () -> Unit,
    onDevices: () -> Unit,
    onUpdates: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    account: AccountViewModel = viewModel(),
) {
    val context = LocalContext.current
    val sounds = LocalHandsetSounds.current
    // Brings the ratings and install counts of the whole store, which only Home asks for.
    LaunchedEffect(Unit) { if (HandsetApi.configured) account.peek() }
    var today by remember { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    // A closed card is back the next time the app is opened.
    var closed by rememberSaveable { mutableStateOf(listOf<String>()) }
    var opened by rememberSaveable { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { today = LocalDate.now().toEpochDay() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        closed = emptyList()
        opened++
    }
    if (apps.isEmpty()) return

    val story = remember(today) {
        val store = momentStore(context)
        storyAt(store.getInt("story", -1), store.getLong("story_day", 0), today)
            .also { store.edit().putInt("story", it).putLong("story_day", today).apply() }
    }
    val repo = (context.applicationContext as HandsetApp).repo
    val swaps by produceState(emptyList<SwapIdea>(), apps, onPhone, currency) {
        value = withContext(Dispatchers.IO) {
            val blocks = readBlocks(context)
            swapIdeas(onPhone, repo.swaps, apps, { DeviceScannerEngine.isFromFile(context, it) }) { pkg, name, app ->
                val cost = ReceiptEngine.computeSavingsDetail(app.savingsKey?.let { repo.prices[it] }?.takeIf { it.app == pkg }, currency)
                swapReason(name, app, cost, currency, blocks[app.id])
            }
        }
    }
    val couldSave = receipt?.totalSavedYearly ?: 0.0
    val cards = homeCards(today, story, swaps, recap, nothingLeft = receipt != null && couldSave <= 0 && (recap?.worth ?: 0.0) > 0).filter { it.key !in closed }
    if (cards.isEmpty()) return
    val platforms = rememberPlatforms(apps)
    val cameWith by produceState(emptyList<String>()) { value = withContext(Dispatchers.IO) { DeviceScannerEngine.cameWith(context) } }

    // Turns in a circle: page after page, with the first card again behind the last.
    val count = cards.size
    var here by rememberSaveable { mutableIntStateOf(0) }
    val pager = key(count) { rememberPagerState(if (count > 1) ROUNDS / 2 * count + here.coerceAtMost(count - 1) else 0) { if (count > 1) ROUNDS * count else 1 } }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { here = it % count } }
    var guess by rememberSaveable(story) { mutableIntStateOf(-1) }
    var showShare by rememberSaveable { mutableStateOf(false) }
    var showSaved by rememberSaveable { mutableStateOf(false) }
    if (showShare) ShareHowPage { showShare = false }
    if (showSaved && recap != null) RecapDialog(recap) { showSaved = false }

    // Moves on by itself, and rests a while after a touch. Never for a screen reader, which would lose its place.
    val scope = rememberCoroutineScope()
    val still = LocalReducedMotion.current
    val listening = remember { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    var touches by remember(opened) { mutableIntStateOf(0) }
    var resting by remember(opened) { mutableStateOf(false) }
    fun touched() {
        touches++
        resting = true
    }
    LaunchedEffect(pager) { pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) touched() } }
    val turning = !still && !listening && !showShare && !showSaved && LocalOpenDetailKey.current == null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pager, pager.settledPage, turning, touches) {
        if (turning && count > 1) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(if (resting) REST_TIME else CARD_TIME)
            resting = false
            // Every frame of this draws the whole screen again, so it is short.
            pager.animateScrollToPage(pager.settledPage + 1, animationSpec = tween(420, easing = FastOutSlowInEasing))
        }
    }
    // Opening the app again starts at the first card.
    LaunchedEffect(opened) { if (opened > 0) pager.scrollToPage(pager.currentPage / count * count) }
    fun turn(by: Int) {
        sounds?.tap()
        touched()
        scope.launch { pager.animateScrollToPage(pager.currentPage + by) }
    }

    // The tallest card sets the height, so that nothing below jumps.
    var tallest by remember(cards, guess, receipt, cameWith) { mutableIntStateOf(0) }
    val room = with(LocalDensity.current) { tallest.toDp() }
    // Each card lights the page around it in its own colour.
    val tints = remember(cards, apps) {
        cards.map { card ->
            val logo = when (card) {
                is HomeCard.Today -> apps.firstOrNull { it.id == STORIES[card.at].appId }?.iconUrl
                is HomeCard.Swap -> card.idea.app.iconUrl
                else -> null
            }
            { if (logo != null) HandsetColors.brightCard(iconColor(logo)) else cardColor(card) }
        }
    }
    fun place() = pager.currentPage + pager.currentPageOffsetFraction
    val glow = Modifier.drawBehind {
        val low = floor(place()).toInt()
        val light = HandsetColors.cardGlow(lerp(tints[low.mod(count)](), tints[(low + 1).mod(count)](), place() - low))
        val radius = size.width * 0.75f
        scale(1f, size.height / radius * 0.62f, Offset(center.x, size.height * 0.62f)) {
            val middle = Offset(center.x, size.height * 0.62f)
            drawCircle(Brush.radialGradient(listOf(light, Color.Transparent), middle, radius), radius, middle)
        }
    }
    Column(modifier.then(glow)) {
        HorizontalPager(
            pager,
            Modifier.onSizeChanged { tallest = it.height },
            contentPadding = PaddingValues(horizontal = HandsetDimens.ScreenPad),
            pageSpacing = 10.dp,
            // Enough on both sides that every card is measured.
            beyondViewportPageCount = count / 2,
            verticalAlignment = Alignment.Top,
        ) { page ->
            val card = cards[page % count]
            val close = {
                sounds?.tap()
                touched()
                closed = closed + card.key
            }
            val current = pager.currentPage == page
            val spot = remember(pager, page, current) { CardSpot(current) { if (still) 0f else (place() - page).coerceIn(-1f, 1f) } }
            CompositionLocalProvider(LocalCardSpot provides spot) { when (card) {
                is HomeCard.Today -> StoryCard(STORIES[card.at], apps, room, close, guess, onGuess = {
                    guess = it
                    touched()
                }, onOpenApp)
                is HomeCard.Swap -> {
                    val app = card.idea.app
                    AppCard(Words("Swap ${card.idea.name} for ${app.name.replace("*", "")}", card.idea.why, "See app") { onOpenApp(app) }, app, 1, room, close)
                }
                HomeCard.CouldSave -> if (receipt != null && couldSave > 0) {
                    MoneyCard(receipt, couldSave, room, close, { repo.swaps.knownName(it) }, onOpenScan)
                } else {
                    val words = if (receipt == null) {
                        Words("What do your apps cost you?", "Handset is looking for paid apps it can replace. The scan *stays on this phone*.", "Scan my phone", onOpenScan)
                    } else {
                        Words("No paid apps to replace", "Handset looked at the apps you have. The scan *stays on this phone*.", "Scan again", onOpenScan)
                    }
                    DeepCard(words, HandsetColors.CardMoney, room, close) {
                        // What people watch and listen to comes first.
                        StoreWall(remember(apps) { apps.filter { it.savingsKey != null }.sortedBy { planOrder(it.savingsKey) } })
                    }
                }
                else -> {
                    val words = when (card) {
                        is HomeCard.Saved -> {
                            val (title, detail) = card.recap.doneLines()
                            // Two amounts of money side by side get mixed up.
                            Words(if (couldSave <= 0 && card.recap.worth > 0) "You save ${card.recap.money} a year" else title, detail, "See it") { showSaved = true }
                        }
                        HomeCard.Share -> Words("Share a page, get its apps", "Reading about apps on a website? Share the page to Handset and it *finds them for you*.", "Show me how") { showShare = true }
                        HomeCard.Debloat -> Words(if (cameWith.isEmpty()) "Remove apps you never use" else "Your phone came with ${cameWith.size} apps", "Remove the ones *you never use*. You can bring them back any time.", "Take a look", onDebloat)
                        HomeCard.Devices -> Words("Apps for your TV and PC", "Pick a free app here and *send it over*. No cable needed.", "Show me", onDevices)
                        HomeCard.Updates -> Words("All your updates in one place", "Handset looks for new versions and *brings them together* on one page.", "See updates", onUpdates)
                        else -> ASKS[(card as HomeCard.Submit).at].let { (title, text) -> Words(title, text, "Submit app", onSubmit) }
                    }
                    DeepCard(words, cardColor(card), room, close) {
                        val mine = remember(apps, onPhone) { apps.filter { it in onPhone } }
                        when {
                            card == HomeCard.Debloat && cameWith.isNotEmpty() -> PhoneWall(cameWith)
                            card == HomeCard.Devices -> StoreWall(remember(apps, platforms) { apps.filter { it.id in platforms.tv }.sortedByDescending { it.stars } })
                            card is HomeCard.Submit -> StoreWall(remember(apps, card) { apps.sortedByDescending { it.addedAt }.drop(card.at * 8) })
                            (card == HomeCard.Updates || card is HomeCard.Saved) && mine.isNotEmpty() -> PhoneWall(remember(mine) { mine.map { it.packageName } })
                            else -> StoreWall(remember(apps) { apps.sortedByDescending { it.stars } })
                        }
                    }
                }
            } }
        }
        if (count > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            TurnButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous card") { turn(-1) }
            val ink = HandsetColors.InkPrimary
            // The long dot flows from one place to the next along with the finger.
            Canvas(Modifier.padding(horizontal = 6.dp).size(width = (count * 14 + 7).dp, height = 7.dp)) {
                var x = 0f
                repeat(count) { at ->
                    val away = abs(place() - at).mod(count.toFloat())
                    val near = (1f - minOf(away, count - away)).coerceIn(0f, 1f)
                    val wide = 7.dp.toPx() * (1f + 2f * near)
                    drawRoundRect(ink.copy(alpha = 0.28f + 0.72f * near), Offset(x, 0f), Size(wide, size.height), CornerRadius(size.height / 2))
                    x += wide + 7.dp.toPx()
                }
            }
            TurnButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next card") { turn(1) }
        }
    }
}

/** The colour that fits what a card is about. */
private fun cardColor(card: HomeCard): Color = when (card) {
    HomeCard.CouldSave, is HomeCard.Saved -> HandsetColors.CardMoney
    is HomeCard.Submit -> HandsetColors.CardGive
    HomeCard.Share -> HandsetColors.CardShare
    HomeCard.Debloat -> HandsetColors.CardClean
    HomeCard.Devices -> HandsetColors.CardScreen
    else -> HandsetColors.CardFresh
}

/** Why a swap is worth it: it is free where the other one costs money, or its patches take the ads out. Null for anything less. */
internal fun swapReason(name: String, app: HandsetAppItem, cost: SavingsQuote?, currency: String, blocks: BlockList?): String? {
    val noAds = app.trustTier == TrustTier.UNOFFICIAL && blocks?.ads?.isNotEmpty() == true
    val price = cost?.let { "${it.service} costs *${ReceiptEngine.formatMoney(it.amount, currency)}*${if (it.isOneTime) "" else " a year"}." }
    return when {
        price != null && noAds -> "$price This one is free, and *the ads are gone*."
        price != null -> "$price This one is free."
        noAds -> "The same $name, but *without the ads*. It is free."
        else -> null
    }
}

@Composable
private fun TurnButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, contentDescription = label, tint = HandsetColors.InkSecondary, modifier = Modifier.size(24.dp)) }
}

/** The story of the day. A question keeps its answer back until a guess. */
@Composable
private fun StoryCard(story: Story, apps: List<HandsetAppItem>, room: Dp, onClose: () -> Unit, guess: Int, onGuess: (Int) -> Unit, onOpenApp: (HandsetAppItem) -> Unit) {
    val app = remember(apps, story) { apps.firstOrNull { it.id == story.appId } }
    val answer = story.answers.getOrNull(story.right)
    val open = { app?.let(onOpenApp) ?: Unit }
    when {
        answer != null && guess < 0 -> AppCard(Words(story.title, "", "", open), app, story.shot, room, onClose) {
            story.answers.forEachIndexed { i, choice ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(HandsetDimens.WellRadius))
                        .background(HandsetColors.cardWell(LocalCardInk.current))
                        .clickable(role = Role.Button) { onGuess(i) }
                        .heightIn(min = 50.dp)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(choice, style = HandsetType.CardTitle, color = LocalCardInk.current, textAlign = TextAlign.Center) }
            }
        }
        else -> {
            val verdict = answer?.let { if (guess == story.right) "*You got it: $it.* " else "*Surprise: $it.* " }.orEmpty()
            AppCard(Words(story.title, verdict + story.text, if (app != null) "See app" else "", open), app, story.shot, room, onClose)
        }
    }
}

/** A card about one app: the colour of its logo and a screenshot of it. */
@Composable
private fun AppCard(words: Words, app: HandsetAppItem?, shot: Int, room: Dp, onClose: () -> Unit, choices: (@Composable () -> Unit)? = null) {
    val color by animateColorAsState(HandsetColors.brightCard(app?.let { iconColor(it.iconUrl) }), label = "card")
    DeepCard(words, color, room, onClose, choices, logo = app?.takeIf { it.screenshots.isNotEmpty() }?.let { { Box(Modifier.fliesToPage(it)) { FastRemoteIcon(it.iconUrl, it.name, 40.dp) } } }) {
        if (app != null) Screenshot(app, app.screenshots.getOrNull(shot) ?: app.screenshots.firstOrNull().orEmpty())
    }
}

/** What this phone could save, and up to three of its paid apps, first what people watch and listen to. */
@Composable
private fun MoneyCard(receipt: ReceiptResult, couldSave: Double, room: Dp, onClose: () -> Unit, nameOf: (String) -> String?, onOpenScan: () -> Unit) {
    val paid = receipt.paidLines.sortedBy { planOrder(it.priceKey) }
    CardShape(HandsetColors.CardMoney, room, onOpenScan, onClose) {
        Column(Modifier.fillMaxWidth().heightIn(min = room).padding(22.dp)) {
            Text("You could save", style = HandsetType.Body, color = LocalCardInk.current)
            RollingNumber(ReceiptEngine.formatMoney(couldSave, receipt.currency), HandsetType.Amount, LocalCardInk.current)
            Text("${if (receipt.hasOneTimeSavings) "in year one" else "a year"}, with free apps", style = HandsetType.Body, color = LocalCardInk.current)
            Column(Modifier.padding(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                paid.filterNot { isAssistant(it.priceKey) }.take(3).forEach { line ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        InstalledAppIcon(line.triggerKey, 32.dp)
                        Text(nameOf(line.triggerKey) ?: line.fromLabel, style = HandsetType.CardTitle, color = LocalCardInk.current, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(ReceiptEngine.formatMoney(line.yearlySavings ?: 0.0, receipt.currency), style = HandsetType.Body, color = LocalCardInk.current)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Pill(if (paid.size > 3) "See all ${paid.size}" else "See my receipt")
        }
    }
}

/** A title over the full width. Under it the words on the left, and [art] on the right that runs off the bottom edge. */
@Composable
private fun DeepCard(
    words: Words,
    color: Color,
    room: Dp,
    onClose: () -> Unit,
    choices: (@Composable () -> Unit)? = null,
    logo: (@Composable () -> Unit)? = null,
    art: @Composable BoxScope.() -> Unit,
) {
    CardShape(color, room, words.onClick.takeIf { words.action.isNotEmpty() }, onClose) {
        Text(
            words.title,
            style = HandsetType.PageTitle.copy(lineBreak = LineBreak.Heading),
            color = LocalCardInk.current,
            modifier = Modifier.padding(start = 22.dp, end = 60.dp, top = 22.dp, bottom = 14.dp),
        )
        // Its own height while the tallest card is looked for, and after that whatever room is left.
        Row(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 18.dp).then(if (room > 0.dp) Modifier.weight(1f) else Modifier.height(IntrinsicSize.Min)),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(0.58f).fillMaxHeight().heightIn(min = ART).padding(bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (words.text.isNotEmpty()) {
                    val text = remember(words.text) {
                        val (plain, marks) = marked(words.text)
                        AnnotatedString(plain, marks.map { AnnotatedString.Range(SpanStyle(fontWeight = FontWeight.SemiBold), it.first, it.last + 1) })
                    }
                    Text(text, style = HandsetType.Body, color = LocalCardInk.current, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                choices?.invoke()
                if (words.action.isNotEmpty()) {
                    Spacer(Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        logo?.invoke()
                        Pill(words.action)
                    }
                }
            }
            // A picture has no say in how tall the card is.
            val spot = LocalCardSpot.current
            Box(Modifier.weight(0.42f).fillMaxHeight()) { Box(Modifier.matchParentSize().graphicsLayer { translationX = -spot.offset() * DEPTH.toPx() }, content = art) }
        }
    }
}

/** The card itself: one colour, a way to close it, and one thing that a tap anywhere else does. */
@Composable
private fun CardShape(color: Color, room: Dp, onClick: (() -> Unit)?, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val press = remember { MutableInteractionSource() }
    val spot = LocalCardSpot.current
    val ink = HandsetColors.cardInk(color)
    val tilt = Modifier.graphicsLayer {
        val off = spot.offset()
        // Turns around the edge next to the middle card, so that the edge stays in view.
        transformOrigin = TransformOrigin(if (off > 0f) 1f else 0f, 0.5f)
        scaleX = 1f - 0.08f * abs(off)
        scaleY = scaleX
        rotationY = -14f * off
        cameraDistance = 14f * density
    }
    Box(tilt.pressSink(press, 0.98f).clip(RoundedCornerShape(HandsetDimens.CardRadius)).background(remember(color) { HandsetColors.cardFill(color) })) {
        CompositionLocalProvider(LocalCardInk provides ink) { Column(
            Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(press, ripple(), role = Role.Button, onClick = onClick) else Modifier)
                .heightIn(min = room),
            content = content,
        ) }
        IconButton(onClose, Modifier.align(Alignment.TopEnd).padding(6.dp)) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(HandsetColors.cardWell(ink)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, contentDescription = "Close this card", tint = ink, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** Looks like a button. The whole card is the button, so this one does nothing by itself. */
@Composable
private fun Pill(label: String) {
    Box(Modifier.clip(CircleShape).background(LocalCardInk.current).heightIn(min = 40.dp).padding(horizontal = 16.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
        Text(label, style = HandsetType.FactValue, color = HandsetColors.cardInk(LocalCardInk.current), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The logo grows into the one on the app's page. Only the card in the middle does this, as the same card can be there twice. */
@Composable
private fun Modifier.fliesToPage(app: HandsetAppItem): Modifier = sharedAppIcon(if (LocalCardSpot.current.current) "$CARD_ORIGIN:${app.id}" else null)

/** A screenshot that runs off the bottom of the card. The logo takes its place when there is none. */
@Composable
private fun BoxScope.Screenshot(app: HandsetAppItem, url: String) {
    // First a small copy, then the picture itself.
    var stage by remember(url) { mutableIntStateOf(if (url.isEmpty()) 2 else 0) }
    if (stage == 2) {
        Box(Modifier.align(Alignment.Center).then(if (app.screenshots.isEmpty()) Modifier.fliesToPage(app) else Modifier)) { FastRemoteIcon(app.iconUrl, app.name, 104.dp) }
        return
    }
    AsyncImage(
        model = if (stage == 0) pictureAt(url, 480, null) else url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alignment = Alignment.TopCenter,
        onError = { stage++ },
        modifier = Modifier.fillMaxSize().clip(SHOT).background(HandsetColors.cardWell(LocalCardInk.current)).border(1.dp, HandsetColors.cardWell(LocalCardInk.current), SHOT),
    )
}

/** Two columns of icons that run off the bottom of the card. */
@Composable
private fun <T> BoxScope.Wall(of: List<T>, icon: @Composable (T) -> Unit) {
    val spot = LocalCardSpot.current
    Row(Modifier.align(Alignment.TopStart).wrapContentHeight(Alignment.Top, unbounded = true), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        of.take(8).withIndex().groupBy { it.index % 2 }.forEach { (side, column) ->
            Column(Modifier.padding(top = if (side == 0) 0.dp else 30.dp).graphicsLayer { translationX = -spot.offset() * side * DEPTH.toPx() }, verticalArrangement = Arrangement.spacedBy(10.dp)) { column.forEach { icon(it.value) } }
        }
    }
}

@Composable
private fun BoxScope.StoreWall(apps: List<HandsetAppItem>) = Wall(apps.filter { it.iconUrl.isNotBlank() }.distinctBy { it.iconUrl }) { FastRemoteIcon(it.iconUrl, it.name, 60.dp) }

@Composable
private fun BoxScope.PhoneWall(packages: List<String>) = Wall(packages.distinct()) { InstalledAppIcon(it, 60.dp) }
