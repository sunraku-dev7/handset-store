package app.handset.store.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.data.remote.HELPER_LEVELS
import app.handset.store.data.remote.Profile
import app.handset.store.data.remote.WeekGoal
import app.handset.store.data.remote.nextLevel
import app.handset.store.data.repo.Habits
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.ui.AccountUiState
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.components.IosLiquidSwitch
import app.handset.store.ui.components.LocalReducedMotion
import app.handset.store.ui.components.celebrate
import app.handset.store.ui.components.popIn
import app.handset.store.ui.scanner.SavingsPicture
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetSoundEvent
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalHandsetSounds
import coil3.compose.AsyncImage
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** What the swaps on this phone bring. All of it is read from the phone itself. */
data class SavedSoFar(
    /** Apps from the store on this phone. */
    val apps: Int,
    /** Paid plans they replace, and what those cost in a year. */
    val plans: Int,
    val worth: Double,
    val currency: String,
    /** Apps that take the place of one with ads, or whose patches block them. */
    val adFree: Int,
    /** Trackers in the apps they stand in for. */
    val trackers: Int,
    /** Installed from here last month, and the name of that month. */
    val fresh: Int = 0,
    val month: String = "",
) {
    val money: String get() = ReceiptEngine.formatMoney(worth, currency)

    fun lines(): List<String> = buildList {
        if (worth > 0) add("$money a year saved on $plans paid plan${if (plans == 1) "" else "s"}")
        if (adFree > 0) add("Ads gone from $adFree app${if (adFree == 1) "" else "s"}")
        if (trackers > 0) add("$trackers tracker${if (trackers == 1) "" else "s"} left behind")
    }
}

/** The Home card about swaps already made, without the money. */
internal fun SavedSoFar.doneLines(): Pair<String, String> {
    val title = when {
        plans == 1 -> "You replaced 1 paid app"
        plans > 1 -> "You replaced $plans paid apps"
        else -> "Your swaps are working"
    }
    val gone = buildList {
        if (adFree > 0) add("$adFree without ads")
        if (trackers > 0) add("$trackers tracker${if (trackers == 1) "" else "s"} gone")
    }
    return title to gone.joinToString(" · ").ifEmpty { "Nice work. Take a look." }
}

/** First and last moment of the month before [today], with its name. */
internal fun lastMonth(today: LocalDate, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): Triple<Long, Long, String> {
    val start = today.withDayOfMonth(1).minusMonths(1)
    fun at(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
    return Triple(at(start), at(start.plusMonths(1)), start.month.getDisplayName(TextStyle.FULL_STANDALONE, locale))
}

internal fun levelColor(level: String): Color? = when (level) {
    "Helper" -> HandsetColors.CatDeGoogle
    "Expert" -> HandsetColors.TrustUnofficial
    "Guide" -> HandsetColors.Lime
    else -> null
}

/** Points, this week's goal and who helped. Reading it needs no account; points do. */
@Composable
fun RewardsPage(ui: AccountUiState, account: AccountViewModel, recap: SavedSoFar?, onClose: () -> Unit) {
    val context = LocalContext.current
    var signingIn by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        account.loadNotices()
        account.refreshCrowd()
    }
    val profile = ui.profile.takeIf { ui.signedIn }
    val crowd = ui.crowd
    FullScreenDialog(onClose) {
        DialogHeader("Rewards", onClose)
        LazyColumn(Modifier.weight(1f)) {
            item("level") { TitleCard(profile, onSignIn = { signingIn = true }) }
            if (recap != null) item("recap") { RecapCard(recap) }
            item("weeks") { WeeksCard(remember { Habits.weekRun(context).weeks }) }
            crowd?.goal?.takeIf { it.target > 0 }?.let { goal -> item("goal") { PaddedCard { GoalLine(goal) } } }
            item("badges") { BadgeShelf(badges(ui, recap)) }
            item("titles") { TitleLadder(profile?.points) }
            item("how") {
                Heading("Earn points")
                PaddedCard {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Earn(Icons.Rounded.Storefront, HandsetColors.TileBlue, "An app you suggest gets in", APP_POINTS)
                        Earn(Icons.Rounded.Article, HandsetColors.TileTeal, "Your blog is published", BLOG_POINTS)
                        Earn(Icons.Rounded.BugReport, HandsetColors.TileOrange, "A problem you report gets fixed", FIX_POINTS)
                        Earn(Icons.Rounded.Star, HandsetColors.TileGold, "You review an app", REVIEW_POINTS)
                    }
                }
            }
            if (ui.notices.isNotEmpty()) {
                item("notices") {
                    Heading("For you")
                    PaddedCard {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            ui.notices.take(10).forEachIndexed { index, notice ->
                                if (index > 0) HorizontalDivider(color = HandsetColors.BorderHairline)
                                Column(
                                    Modifier.fillMaxWidth().then(
                                        if (notice.link.startsWith("handset://")) {
                                            Modifier.clickable {
                                                onClose()
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(notice.link)).setPackage(context.packageName))
                                            }
                                        } else {
                                            Modifier
                                        },
                                    ),
                                ) {
                                    Text(notice.title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                                    if (notice.body.isNotBlank()) Text(notice.body, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    if (notice.at > 0) {
                                        Text(
                                            DateUtils.getRelativeTimeSpanString(notice.at).toString(),
                                            style = HandsetType.BodySmall,
                                            color = HandsetColors.InkSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (crowd != null && (crowd.board.isNotEmpty() || profile != null)) {
                item("board") {
                    Heading("Helpers this week")
                    PaddedCard {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            crowd.board.forEach { person ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Face(person.avatar, person.level)
                                    Column(Modifier.weight(1f)) {
                                        Text(person.name, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(person.level, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                                    }
                                    Text("${person.points}", style = HandsetType.FactValue, color = HandsetColors.InkPrimary)
                                }
                            }
                            if (crowd.board.isEmpty()) {
                                Text("Nobody is on the list yet this week.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                            }
                            if (profile != null) {
                                IosGroupedNavigationRow(
                                    title = "Show me in this list",
                                    showChevron = false,
                                    showDivider = false,
                                    trailing = { IosLiquidSwitch(checked = profile.onBoard, onCheckedChange = { account.showOnBoard(it) }) },
                                )
                            }
                        }
                    }
                    Note("The list starts again every Monday. Only people who switched it on are shown.")
                }
            }
        }
    }
    if (signingIn) SignInDialog(ui, account) { signingIn = false }
}

@Composable
private fun Heading(text: String) = Text(
    text,
    style = HandsetType.PostTitle,
    color = HandsetColors.InkPrimary,
    modifier = Modifier.padding(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 20.dp, bottom = 8.dp).semantics { heading() },
)

@Composable
private fun Note(text: String) = Text(
    text,
    style = HandsetType.BodySmall,
    color = HandsetColors.InkSecondary,
    modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad + 4.dp, vertical = 6.dp),
)

@Composable
private fun Earn(icon: ImageVector, tint: Color, what: String, points: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(tint), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = HandsetColors.OnTile, modifier = Modifier.size(20.dp))
        }
        Text(what, style = HandsetType.Body, color = HandsetColors.InkPrimary, modifier = Modifier.weight(1f))
        Text("+$points", style = HandsetType.CardTitle, color = HandsetColors.Lime)
    }
}

/** The colour of a title's card and medal. */
private fun titleColor(level: String): Color = when (level) {
    "Helper" -> HandsetColors.TileTeal
    "Expert" -> HandsetColors.TileOrange
    "Guide" -> HandsetColors.TileGold
    else -> HandsetColors.TileBlue
}

/** What is left to the next title, said as things to do. Null at the top. */
internal fun wayToNext(points: Int): String? {
    val (from, name) = nextLevel(points) ?: return null
    val left = from - points
    fun times(each: Int) = (left + each - 1) / each
    val reviews = times(5)
    val apps = times(50)
    return "$left point${if (left == 1) "" else "s"} to $name: " + (if (reviews == 1) "1 review" else "$reviews reviews") + " or " + (if (apps == 1) "1 app you suggest" else "$apps apps you suggest")
}

/** The title someone holds and how close the next one is. */
@Composable
private fun TitleCard(profile: Profile?, onSignIn: () -> Unit) {
    val context = LocalContext.current
    val sounds = LocalHandsetSounds.current
    val calm = LocalReducedMotion.current
    val title = profile?.level?.ifBlank { null } ?: "Member"
    // A title is announced once, the first time this page shows it.
    var isNew by remember { mutableStateOf(false) }
    LaunchedEffect(profile?.level) {
        if (profile == null || profile.level.isBlank()) return@LaunchedEffect
        val now = HELPER_LEVELS.indexOfFirst { it.second == profile.level }
        val store = momentStore(context)
        val before = store.getInt("title:${profile.username}", 0)
        if (now > before) {
            isNew = true
            sounds?.play(HandsetSoundEvent.INSTALLED)
        }
        if (now != before) store.edit().putInt("title:${profile.username}", now).apply()
    }
    val grown = remember { Animatable(0f) }
    LaunchedEffect(profile?.points) { if (calm) grown.snapTo(1f) else grown.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    Column(
        Modifier
            .padding(horizontal = HandsetDimens.ScreenPad, vertical = 5.dp)
            .fillMaxWidth()
            .celebrate(isNew)
            .clip(RoundedCornerShape(HandsetDimens.CardRadius))
            .background(HandsetColors.wideTile(titleColor(title)))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(HandsetColors.OnTile.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MilitaryTech, contentDescription = null, tint = HandsetColors.OnTile, modifier = Modifier.size(40.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (isNew) "You have a new title" else if (profile != null) "Your title" else "Earn your title",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.OnTile,
                )
                Text(if (profile != null) title else "Helper, Expert, Guide", style = HandsetType.ScreenTitle, color = HandsetColors.OnTile)
                if (profile != null) {
                    Text(
                        "${(profile.points * grown.value).roundToInt()} points" + if (profile.week > 0) " · ${profile.week} this week" else "",
                        style = HandsetType.Body,
                        color = HandsetColors.OnTile,
                    )
                }
            }
        }
        if (profile != null) {
            nextLevel(profile.points)?.let { next ->
                LinearProgressIndicator(
                    progress = { (profile.points.toFloat() / next.first * grown.value).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(10.dp),
                    color = HandsetColors.OnTile,
                    trackColor = HandsetColors.SpotlightBase.copy(alpha = 0.35f),
                    strokeCap = StrokeCap.Round,
                    drawStopIndicator = {},
                )
            }
            Text(wayToNext(profile.points) ?: "This is the highest title. Thank you for all your help.", style = HandsetType.BodySmall, color = HandsetColors.OnTile)
        } else {
            Text("Everyone can review and vote. With a free account it also counts toward your title.", style = HandsetType.Body, color = HandsetColors.OnTile)
            Button(
                onClick = onSignIn,
                colors = ButtonDefaults.buttonColors(containerColor = HandsetColors.OnTile, contentColor = HandsetColors.SpotlightBase),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text("Create account or sign in") }
        }
    }
}

/** Every title with what it brings, so people can see what they are working toward. */
@Composable
private fun TitleLadder(points: Int?) {
    Heading("Titles")
    PaddedCard {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val mine = points?.let { have -> HELPER_LEVELS.last { it.first <= have }.second }
            HELPER_LEVELS.forEach { (from, name) ->
                val reached = points != null && points >= from
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(HandsetColors.wideTile(titleColor(name))), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.MilitaryTech, contentDescription = null, tint = HandsetColors.OnTile, modifier = Modifier.size(26.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(if (name == mine) "$name · you are here" else name, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                        Text(
                            perk(name),
                            style = HandsetType.BodySmall,
                            color = HandsetColors.InkSecondary,
                        )
                    }
                    if (reached) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Reached", tint = HandsetColors.TrustVerified, modifier = Modifier.size(24.dp))
                    } else {
                        Text(if (from == 0) "Start" else "$from points", style = HandsetType.CardTitle, color = HandsetColors.InkSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun WeeksCard(weeks: Int) {
    if (weeks < 1) return
    PaddedCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(HandsetColors.TileOrange), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.DateRange, contentDescription = null, tint = HandsetColors.OnTile, modifier = Modifier.size(24.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(if (weeks == 1) "1 week so far" else "$weeks weeks in a row", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                Text("Look in once a week to keep it going. You can miss one.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
            }
        }
    }
}

/** Something to collect. [have] never passes [need]. */
internal class Badge(val name: String, val how: String, val icon: ImageVector, val tint: Color, done: Int, val need: Int) {
    val have = done.coerceIn(0, need)
    val earned get() = have == need
}

/** All of it is read from what the person did. Most need no account. */
internal fun badges(ui: AccountUiState, saved: SavedSoFar?): List<Badge> {
    val profile = ui.profile.takeIf { ui.signedIn }
    val appsIn = maxOf(profile?.submissions.orEmpty().count { it.status == "approved" }, ui.mine.submitted.count { it.status == "approved" })
    return listOf(
        Badge("First swap", "Have an app from the store on your phone", Icons.Rounded.SwapHoriz, HandsetColors.TileBlue, saved?.apps ?: 0, 1),
        Badge("Saver", "Replace 3 paid plans with free apps", Icons.Rounded.Savings, HandsetColors.TileGreen, saved?.plans ?: 0, 3),
        Badge("Quiet phone", "Swap 5 apps that show ads", Icons.Rounded.Block, HandsetColors.TileTeal, saved?.adFree ?: 0, 5),
        Badge("Voice", "Vote for 3 apps people want", Icons.Rounded.ThumbUp, HandsetColors.TileOrange, ui.votes.size, 3),
        Badge("First words", "Review an app", Icons.Rounded.Star, HandsetColors.TileGold, ui.myReviews.size, 1),
        Badge("Critic", "Review 10 apps", Icons.Rounded.RateReview, HandsetColors.TileRed, ui.myReviews.size, 10),
        Badge("Scout", "Suggest an app that gets into the store", Icons.Rounded.TravelExplore, HandsetColors.TileNavy, appsIn, 1),
        Badge("Writer", "Publish a blog", Icons.Rounded.Article, HandsetColors.TileBlue, profile?.posts.orEmpty().count { it.status == "approved" }, 1),
        Badge("Team player", "Help reach a weekly goal", Icons.Rounded.Groups, HandsetColors.TileGreen, profile?.goals ?: 0, 1),
    )
}

@Composable
private fun BadgeShelf(all: List<Badge>) {
    val sounds = LocalHandsetSounds.current
    // Starts on the one that is closest, so there is always a next thing to do.
    var shown by rememberSaveable { mutableStateOf("") }
    val open = all.firstOrNull { it.name == shown } ?: all.filter { !it.earned }.maxByOrNull { it.have.toFloat() / it.need } ?: all.first()
    Heading("Badges · ${all.count { it.earned }} of ${all.size}")
    PaddedCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            all.chunked(3).forEach { some ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    some.forEach { badge ->
                        BadgeTile(badge, badge === open, Modifier.weight(1f)) {
                            sounds?.tap()
                            shown = badge.name
                        }
                    }
                }
            }
            Text(
                if (open.earned) "${open.name}: you earned this one" else "${open.name}: ${open.how}",
                style = HandsetType.Body,
                color = HandsetColors.InkPrimary,
                modifier = Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun BadgeTile(badge: Badge, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(HandsetDimens.WellRadius))
            .background(if (on) HandsetColors.BgElevated else Color.Transparent)
            .selectable(on, role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.popIn().size(56.dp).clip(CircleShape).background(if (badge.earned) badge.tint else badge.tint.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(badge.icon, contentDescription = null, tint = if (badge.earned) HandsetColors.OnTile else HandsetColors.InkSecondary, modifier = Modifier.size(28.dp))
        }
        Text(badge.name, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (badge.earned) "Earned" else "${badge.have} of ${badge.need}",
            style = HandsetType.TileLabel,
            color = if (badge.earned) HandsetColors.Lime else HandsetColors.InkSecondary,
            maxLines = 1,
        )
    }
}

/** A picture with a ring in the colour of the level. */
@Composable
private fun Face(url: String, level: String) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(levelColor(level) ?: HandsetColors.BgElevated).padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(36.dp).clip(CircleShape).background(HandsetColors.BgElevated),
        )
    }
}

@Composable
internal fun Meter(share: Float, modifier: Modifier = Modifier, color: Color = HandsetColors.Lime, track: Color = HandsetColors.BgElevated) {
    val calm = LocalReducedMotion.current
    val full = remember { Animatable(0f) }
    LaunchedEffect(share) { if (calm) full.snapTo(share.coerceIn(0f, 1f)) else full.animateTo(share.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing)) }
    LinearProgressIndicator(
        progress = { full.value },
        modifier = modifier.fillMaxWidth().height(8.dp),
        color = color,
        trackColor = track,
        strokeCap = StrokeCap.Round,
        drawStopIndicator = {},
    )
}

@Composable
private fun GoalLine(goal: WeekGoal) {
    val reached = goal.done >= goal.target
    Text(if (reached) "This week's goal is reached" else "This week's goal", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
    Meter(goal.done.toFloat() / goal.target, Modifier.padding(vertical = 10.dp))
    Text(
        "${goal.done} of ${goal.target} reviews from everyone" + if (reached) ". Thank you!" else "",
        style = HandsetType.BodySmall,
        color = HandsetColors.InkSecondary,
    )
}

/** Money, ads and trackers, in the colour of money. */
@Composable
private fun RecapCard(recap: SavedSoFar, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(
        modifier
            .padding(horizontal = HandsetDimens.ScreenPad, vertical = 5.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(HandsetDimens.CardRadius))
            .background(HandsetColors.wideTile(HandsetColors.TileGreen))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            if (recap.worth > 0) {
                Text("You save", style = HandsetType.CardTitle, color = HandsetColors.OnTile)
                Text("${recap.money} a year", style = HandsetType.HeroTotal, color = HandsetColors.OnTile)
                Text(
                    if (recap.plans == 1) "One of your apps replaces a paid plan." else "Your apps replace ${recap.plans} paid plans.",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.OnTile,
                )
            } else {
                Text(recap.lines().first(), style = HandsetType.ScreenTitle, color = HandsetColors.OnTile)
            }
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (recap.adFree > 0) SavedStat(Icons.Rounded.Block, "${recap.adFree}", if (recap.adFree == 1) "app without its ads" else "apps without their ads", Modifier.weight(1f))
            if (recap.trackers > 0) SavedStat(Icons.Rounded.VisibilityOff, "${recap.trackers}", if (recap.trackers == 1) "tracker left behind" else "trackers left behind", Modifier.weight(1f))
        }
        if (recap.fresh > 0) {
            Text(
                if (recap.fresh == 1) "1 new app from Handset in ${recap.month}" else "${recap.fresh} new apps from Handset in ${recap.month}",
                style = HandsetType.BodySmall,
                color = HandsetColors.OnTile,
            )
        }
        Button(
            onClick = { scope.launch { runCatching { SavingsPicture.share(context, recap) } } },
            colors = ButtonDefaults.buttonColors(containerColor = HandsetColors.OnTile, contentColor = HandsetColors.SpotlightBase),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { Text("Share what you saved") }
    }
}

@Composable
private fun SavedStat(icon: ImageVector, number: String, what: String, modifier: Modifier) {
    Column(
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(HandsetDimens.WellRadius))
            .background(HandsetColors.SpotlightBase.copy(alpha = 0.28f))
            .padding(12.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, tint = HandsetColors.OnTile, modifier = Modifier.size(20.dp))
            Text(number, style = HandsetType.ScreenTitle, color = HandsetColors.OnTile)
        }
        Text(what, style = HandsetType.BodySmall, color = HandsetColors.OnTile)
    }
}

@Composable
internal fun RecapDialog(recap: SavedSoFar, onClose: () -> Unit) {
    FullScreenDialog(onClose) {
        DialogHeader("What you save", onClose)
        RecapCard(recap)
    }
}

internal fun momentStore(context: Context) = context.getSharedPreferences("home_moment", Context.MODE_PRIVATE)
