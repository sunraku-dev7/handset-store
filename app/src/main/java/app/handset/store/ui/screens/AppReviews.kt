package app.handset.store.ui.screens

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.remote.AppReview
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.remote.friendlyError
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import coil3.compose.AsyncImage
import java.util.Locale
import kotlinx.coroutines.launch

// Long enough to have opened it. A review written in the first minute says nothing.
private const val TRIED_AFTER_MS = 10 * 60_000L

/** Whether an app on the phone has been there long enough to rate. Where it came from does not matter. */
internal fun triedHere(context: Context, packageName: String): Boolean {
    val since = runCatching { context.packageManager.getPackageInfo(packageName, 0).firstInstallTime }.getOrNull() ?: return false
    return System.currentTimeMillis() - since > TRIED_AFTER_MS
}

internal fun ratingText(average: Double): String = String.format(Locale.getDefault(), "%.1f", average)

internal fun reviewCount(number: Int): String = if (number == 1) "1 review" else "$number reviews"

/** Near the top of an app page: what people think of it, and the stars to tap. */
@Composable
fun RateCard(app: HandsetAppItem, isInstalled: Boolean, modifier: Modifier = Modifier, account: AccountViewModel = viewModel()) {
    val ui by account.state.collectAsStateWithLifecycle()
    LaunchedEffect(app.id) { account.refreshCrowd() }
    if (!HandsetApi.configured || ':' in app.id) return
    val context = LocalContext.current
    val visit by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val mayReview = app.id in ui.myReviews || remember(app.packageName, isInstalled, visit) { isInstalled && triedHere(context, app.packageName) }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HandsetDimens.CardRadius))
            .background(HandsetColors.BgSurface)
            .padding(16.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (app.id !in ui.myReviews) RateRule(isInstalled, mayReview)
        if (mayReview) {
            MyReviewBox(app, account)
        } else {
            // Shown before it can be used, so people know that they can rate.
            Text("Rate ${app.name.removeSuffix("*")}", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
            StarLine(0, 34.dp, Modifier.padding(vertical = 6.dp), gap = 14.dp)
        }
        if (ui.message.isNotBlank()) Text(ui.message, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
    }
}

/** Says up front who can rate, in a colour nobody misses. */
@Composable
private fun RateRule(installed: Boolean, ready: Boolean) {
    val (icon, tint, text) = when {
        !installed -> Triple(Icons.Rounded.Download, HandsetColors.TrustUnofficial, "Install this app first to rate it")
        !ready -> Triple(Icons.Rounded.Schedule, HandsetColors.Accent, "You have this app. Try it for a few minutes, then rate it")
        else -> Triple(Icons.Rounded.CheckCircle, HandsetColors.TrustVerified, "You have this app. Tap a star")
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HandsetDimens.WellRadius))
            .background(tint.copy(alpha = 0.16f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(text, style = HandsetType.Body, color = HandsetColors.InkPrimary)
    }
}

/** Stars and words from people who have the app. Empty until someone has written one. */
@Composable
fun ReviewsSection(app: HandsetAppItem, account: AccountViewModel = viewModel()) {
    val ui by account.state.collectAsStateWithLifecycle()
    val found = ui.crowd?.apps?.get(app.id)?.takeIf { it.n > 0 } ?: return
    var all by rememberSaveable(app.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad)) {
        Text(
            "Reviews",
            style = HandsetType.PostTitle,
            color = HandsetColors.InkPrimary,
            modifier = Modifier.padding(top = 28.dp, bottom = 12.dp).semantics { heading() },
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(HandsetDimens.CardRadius))
                .background(HandsetColors.BgSurface)
                .padding(16.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val average = found.average
            if (average != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(ratingText(average), style = HandsetType.HeroTotal, color = HandsetColors.InkPrimary)
                    Column {
                        StarLine(Math.round(average).toInt(), 18.dp)
                        Text(reviewCount(found.n), style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                    }
                }
            } else {
                Text("${reviewCount(found.n)} so far", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
            }
            found.latest.forEach { review ->
                HorizontalDivider(color = HandsetColors.BorderHairline)
                ReviewRow(review)
            }
            if (found.n > found.latest.size) {
                TextButton(onClick = { all = true }) { Text("See all reviews") }
            }
        }
    }
    if (all) AllReviews(app, account) { all = false }
}

/** One tap on a star saves it. Words can follow. */
@Composable
private fun MyReviewBox(app: HandsetAppItem, account: AccountViewModel) {
    val ui by account.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val mine = ui.myReviews[app.id]
    var writing by rememberSaveable(app.id) { mutableStateOf(false) }
    var words by rememberSaveable(app.id) { mutableStateOf(mine?.body.orEmpty()) }
    var sending by remember { mutableStateOf(false) }

    fun save(stars: Int, text: String, done: () -> Unit = {}) {
        if (sending) return
        sending = true
        scope.launch {
            if (account.review(app.id, stars, text, app.version)) done()
            sending = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (mine == null) "Rate ${app.name.removeSuffix("*")}" else "Your rating", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
        if (mine == null) EarnLine(REVIEW_POINTS, "for your review", ui, account)
        Row {
            (1..5).forEach { star ->
                val on = star <= (mine?.stars ?: 0)
                IconButton(
                    onClick = {
                        save(star, mine?.body.orEmpty())
                        if (mine?.body.isNullOrEmpty()) writing = true
                    },
                    enabled = !sending,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        if (on) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = if (star == 1) "1 star" else "$star stars",
                        tint = if (on) HandsetColors.TrustUnofficial else HandsetColors.InkSecondary,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
        }
        if (mine != null && writing) {
            OutlinedTextField(
                value = words,
                onValueChange = { words = it.take(500) },
                label = { Text("What should others know? (optional)") },
                textStyle = HandsetType.Body,
                minLines = 2,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !sending && words.trim() != mine.body, onClick = { save(mine.stars, words.trim()) { writing = false } }) {
                    Text(if (sending) "Saving…" else "Post")
                }
                TextButton(onClick = { writing = false; words = mine.body }) { Text("Not now") }
            }
        } else if (mine != null) {
            if (mine.body.isNotBlank()) Text(mine.body, style = HandsetType.Body, color = HandsetColors.InkPrimary)
            Row {
                TextButton(onClick = { words = mine.body; writing = true }) { Text(if (mine.body.isBlank()) "Add a few words" else "Edit") }
                TextButton(onClick = { account.deleteReview(app.id); words = "" }) { Text("Delete", color = HandsetColors.DangerLocked) }
            }
        }
    }
}

@Composable
internal fun StarLine(stars: Int, size: Dp, modifier: Modifier = Modifier, gap: Dp = 0.dp) {
    Row(
        modifier.clearAndSetSemantics { if (stars > 0) contentDescription = "$stars of 5 stars" },
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        (1..5).forEach {
            Icon(
                if (it <= stars) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = null,
                tint = if (it <= stars) HandsetColors.TrustUnofficial else HandsetColors.InkSecondary,
                modifier = Modifier.size(size),
            )
        }
    }
}

@Composable
internal fun ReviewRow(review: AppReview, onReport: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AsyncImage(
                model = review.avatar,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(32.dp).clip(CircleShape).background(HandsetColors.BgElevated),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    // A level is only worth showing once it says something.
                    listOf(review.name.ifBlank { "Handset user" }, review.level.takeIf { it != "Member" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                    style = HandsetType.TileLabel,
                    color = HandsetColors.InkPrimary,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StarLine(review.stars, 14.dp)
                    val about = listOf(
                        if (review.at > 0) DateUtils.getRelativeTimeSpanString(review.at, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString() else "",
                        review.version.removePrefix("v").let { if (it.isBlank()) "" else "version $it" },
                    ).filter { it.isNotBlank() }
                    Text(about.joinToString(" · "), style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, maxLines = 1)
                }
            }
            if (onReport != null) {
                IconButton(onClick = onReport) { Icon(Icons.Rounded.Flag, contentDescription = "Report this review", tint = HandsetColors.InkSecondary) }
            }
        }
        if (review.body.isNotBlank()) Text(review.body, style = HandsetType.Body, color = HandsetColors.InkPrimary)
        if (review.reply.isNotBlank()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.BgElevated).padding(12.dp),
            ) {
                Text("Developer", style = HandsetType.TileLabel, color = HandsetColors.Accent)
                Text(review.reply, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
            }
        }
    }
}

@Composable
private fun AllReviews(app: HandsetAppItem, account: AccountViewModel, onClose: () -> Unit) {
    var reviews by remember { mutableStateOf<List<AppReview>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(app.id) {
        runCatching { HandsetApi.reviews(app.id) }
            .onSuccess { reviews = it }
            .onFailure { error = friendlyError(it, "Couldn't load the reviews") }
    }
    FullScreenDialog(onClose) {
        DialogHeader("Reviews", onClose)
        if (reviews == null && error.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotEmpty()) {
            Text(error, style = HandsetType.Body, color = HandsetColors.InkSecondary, modifier = Modifier.padding(HandsetDimens.ScreenPad))
        }
        LazyColumn(Modifier.weight(1f)) {
            items(reviews.orEmpty(), key = { it.id }) { review ->
                Column(Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp).animateItem()) {
                    ReviewRow(review) {
                        account.reportReview(review.id)
                        reviews = reviews?.filterNot { it.id == review.id }
                    }
                }
            }
        }
    }
}
