package app.handset.store.ui.screens

import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.WavingHand
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.repo.Habits
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.ReceiptLine
import app.handset.store.data.repo.ReceiptResult
import app.handset.store.data.repo.planOrder
import app.handset.store.ui.StartChoice
import app.handset.store.ui.components.WideButton
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

/** Green for money, on the choice and on the page it opens. */
private val SavingsTile = HandsetColors.CardLime

/**
 * The one question a new person gets. Each answer opens the thing itself, and the first one shows what it found
 * right here. [receipt] is null until the phone was checked.
 */
@Composable
fun StartScreen(receipt: ReceiptResult?, onCheck: () -> Unit, onOpenApp: (HandsetAppItem) -> Unit, onPlan: (List<HandsetAppItem>) -> Unit, onChoose: (StartChoice) -> Unit, onShown: () -> Unit) {
    var checking by rememberSaveable { mutableStateOf(false) }
    fun choose(choice: StartChoice) {
        onShown()
        onChoose(choice)
    }
    BackHandler { if (checking) checking = false else choose(StartChoice.FIND) }
    Column(
        Modifier
            .fillMaxSize()
            .background(HandsetColors.BgChassis)
            // Nothing behind this screen should react to touches.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = HandsetDimens.ScreenPad),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(28.dp))
        if (checking) {
            FirstResult(
                receipt = receipt,
                onOpenApp = { app ->
                    onShown()
                    onOpenApp(app)
                },
                onPlan = { apps ->
                    onShown()
                    onPlan(apps)
                },
                onEverything = { choose(StartChoice.SAVE) },
                onBack = { checking = false },
            )
            return@Column
        }
        Header(Icons.Rounded.WavingHand, "What do you want to do?", "Pick one to start. The rest is always a tap away.")
        StartRow(Icons.Rounded.Savings, SavingsTile, "Stop paying for apps", "Checks your phone for paid apps that have a free replacement") {
            onCheck()
            checking = true
        }
        StartRow(Icons.Rounded.Block, HandsetColors.CardCoral, "Get apps without ads", "Popular apps with the ads taken out") { choose(StartChoice.NO_ADS) }
        StartRow(Icons.Rounded.SystemUpdateAlt, HandsetColors.CardSky, "Update my apps", "See which apps on your phone have a newer version") { choose(StartChoice.UPDATE) }
        StartRow(Icons.Rounded.Search, HandsetColors.CardSand, "Find an app", "Search free and open apps") { choose(StartChoice.FIND) }
        TextButton(onClick = { choose(StartChoice.FIND) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Just look around", style = HandsetType.Body, color = HandsetColors.InkSecondary)
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** The paid apps found on this phone, the easiest swap first. Ticking the ones they pay for makes the total theirs. */
@Composable
private fun ColumnScope.FirstResult(receipt: ReceiptResult?, onOpenApp: (HandsetAppItem) -> Unit, onPlan: (List<HandsetAppItem>) -> Unit, onEverything: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    if (receipt == null) {
        Header(Icons.Rounded.Savings, "Looking at your apps", "This stays on your phone.", SavingsTile)
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = HandsetColors.Lime, trackColor = HandsetColors.BgElevated)
        return
    }
    val found = remember(receipt) { easiestFirst(receipt).take(MAX_FOUND) }
    if (found.isEmpty()) {
        Header(Icons.Rounded.Savings, "Nothing to cancel", "We found no paid app here that a free one can replace.", SavingsTile)
        WideButton("Back", onBack)
        return
    }
    var paying by remember { mutableStateOf(Habits.paying(context)) }
    val mine = found.filter { it.planKey in paying }
    val total = if (mine.isEmpty()) receipt else remember(receipt, paying) { onlyThese(receipt, mine.map { it.planKey }.toSet()) }
    val picks = mine.map { it.app }.distinctBy { it.id }
    Header(
        Icons.Rounded.Savings,
        (if (mine.isEmpty()) "You could save " else "You can save ") + ReceiptEngine.formatMoney(total.totalSavedYearly, total.currency) +
            if (total.hasOneTimeSavings) " in the first year" else " a year",
        when {
            mine.isEmpty() -> "Tick the ones you pay for."
            picks.size == 1 -> "${picks.first().name.removeSuffix("*")} does the same for free."
            else -> "${picks.size} free apps can replace what you ticked."
        },
        SavingsTile,
    )
    found.forEach { line ->
        val on = line.planKey in paying
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .clip(RoundedCornerShape(HandsetDimens.CardRadius))
                .background(HandsetColors.BgSurface)
                .toggleable(on, role = Role.Checkbox) {
                    Habits.setPaying(context, line.planKey, it)
                    paying = Habits.paying(context)
                }
                .padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(line.shownName, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                Text("${line.cost(receipt.currency)}. ${line.app.name.removeSuffix("*")} is free.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
            }
            Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.padding(8.dp))
        }
    }
    Spacer(Modifier.height(4.dp))
    if (picks.isEmpty()) {
        WideButton("See everything we found", onEverything)
    } else {
        // Several go to the plan, which shows how each one is doing.
        if (picks.size == 1) WideButton("Get ${picks.first().name.removeSuffix("*")}", { onOpenApp(picks.first()) })
        else WideButton("Get all ${picks.size} free apps", { onPlan(picks) })
        TextButton(onClick = onEverything, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("See everything we found", style = HandsetType.Body, color = HandsetColors.InkSecondary)
        }
    }
    Spacer(Modifier.height(8.dp))
}

private const val MAX_FOUND = 4

internal val ReceiptLine.planKey: String get() = plan ?: priceKey ?: triggerKey

internal val ReceiptLine.shownName: String get() = name.ifBlank { fromLabel }

internal fun ReceiptLine.cost(currency: String): String =
    ReceiptEngine.formatMoney(yearlySavings ?: 0.0, currency) + if (isOneTime) " once" else " a year"

/** Video and music first, then whatever needs no changed copy, then the biggest saving. */
internal fun easiestFirst(receipt: ReceiptResult): List<ReceiptLine> =
    receipt.paidLines.distinctBy { it.planKey }.sortedWith(compareBy<ReceiptLine> { planOrder(it.planKey) }.thenBy { it.isUnofficial }.thenByDescending { it.yearlySavings ?: 0.0 })

internal fun onlyThese(receipt: ReceiptResult, plans: Set<String>): ReceiptResult =
    ReceiptEngine.recalculateTotals(receipt.copy(lines = receipt.lines.filter { it.planKey in plans }))

@Composable
private fun StartRow(icon: ImageVector, tile: Color, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .clip(RoundedCornerShape(HandsetDimens.CardRadius))
            .background(tile)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(HandsetColors.OnCard), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tile, modifier = Modifier.size(26.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = HandsetType.CardTitle, color = HandsetColors.OnCard)
            Text(detail, style = HandsetType.BodySmall, color = HandsetColors.OnCard)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = HandsetColors.OnCard)
    }
}

/** What a page is for, said once. [fresh] ones also go to people who had the app before. */
@Immutable
class PageTip(val icon: ImageVector, val text: String, val fresh: Boolean = false, val action: String? = null)

/** By tab, or by section for the tabs that have them. */
val PAGE_TIPS = mapOf(
    "HOME" to PageTip(Icons.Rounded.Home, "The switch at the top also shows apps for your TV and computer.", fresh = true),
    // On Home too, on a later start than its own tip.
    "SHARE" to PageTip(Icons.Rounded.Share, "Share a web page or a Play Store app to Handset, and it finds the apps for you.", fresh = true, action = "Show me how"),
    "MORPHE" to PageTip(Icons.Rounded.Block, "These are popular apps changed to remove ads. They install beside or in place of the original."),
    "RESEAM" to PageTip(Icons.Rounded.Extension, "More changed apps, made by another team."),
    "SHIZUKU" to PageTip(Icons.Rounded.Extension, "Shizuku is a free helper app. These apps use it to do things Android normally blocks."),
    "RADAR" to PageTip(Icons.Rounded.Radar, "Apps from outside the store live here, and you get told when they have an update."),
    "RECEIPT" to PageTip(Icons.Rounded.Savings, "Check your phone to see what you could stop paying for."),
    "PLAN" to PageTip(Icons.Rounded.Checklist, "The free apps you picked wait here. Install them together."),
    "DEBLOAT" to PageTip(Icons.Rounded.DeleteSweep, "Remove apps that came with your phone. You can bring them back."),
    "SYSTEM" to PageTip(Icons.Rounded.Memory, "Phone details, app permissions and a check for app files."),
    "COMMUNITY" to PageTip(Icons.Rounded.Forum, "Vote for apps you want. You don't need an account.", fresh = true),
    "PROFILE" to PageTip(Icons.Rounded.Person, "Your saved apps, messages and settings are here."),
)

private const val TIPS = "tips"

private fun tipStore(context: Context) = context.getSharedPreferences("page_tips", Context.MODE_PRIVATE)

/** People who had the app before this existed only get the fresh ones. */
internal fun seenTips(context: Context): Set<String> =
    tipStore(context).getStringSet(TIPS, null)?.toSet() ?: PAGE_TIPS.filterValues { !it.fresh }.keys

internal fun markTipSeen(context: Context, place: String): Set<String> =
    (seenTips(context) + place).also { tipStore(context).edit().putStringSet(TIPS, it).apply() }

/** A new person starts with every tip ahead of them. */
internal fun startTips(context: Context) = tipStore(context).edit().putStringSet(TIPS, emptySet()).apply()

/** A swipe to either side closes it, and so does the button. */
@Composable
fun PageTipCard(tip: PageTip, onAction: () -> Unit, onClose: () -> Unit) = key(tip) {
    val swipe = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue != SwipeToDismissBoxValue.Settled) onClose()
    }
    SwipeToDismissBox(swipe, backgroundContent = {}) { TipRow(tip, onAction, onClose) }
}

@Composable
private fun TipRow(tip: PageTip, onAction: () -> Unit, onClose: () -> Unit) {
    val shape = RoundedCornerShape(HandsetDimens.CardRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(HandsetColors.BgElevated)
            .border(0.75.dp, HandsetColors.InkPrimary.copy(alpha = 0.16f), shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(tip.icon, contentDescription = null, tint = HandsetColors.Accent, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(tip.text, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary, modifier = Modifier.padding(vertical = 8.dp))
            if (tip.action != null) {
                TextButton(onClick = onAction, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(tip.action, style = HandsetType.CardTitle, color = HandsetColors.Accent)
                }
            }
        }
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close tip", tint = HandsetColors.InkSecondary) }
    }
}
