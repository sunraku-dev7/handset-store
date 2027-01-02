package app.handset.store.ui.screens

import coil3.compose.AsyncImage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.handset.store.R
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.remote.nextLevel
import app.handset.store.ui.AccountUiState
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

// What the server gives for each. Keep in step with POINTS in worker/src/crowd.js.
internal const val APP_POINTS = 50
internal const val BLOG_POINTS = 30
internal const val FIX_POINTS = 10
internal const val REVIEW_POINTS = 5

/** What a title brings. */
internal fun perk(title: String): String = when (title) {
    "Helper" -> "A coloured ring around your picture, and your title on your reviews"
    "Expert" -> "The gold app icon"
    "Guide" -> "Your name in the Hall of credits, which comes with the app"
    else -> "Review apps, vote and write blogs"
}

/** What [adding] these points does for someone with [points]. Null points means no account. */
internal fun earnNote(points: Int?, adding: Int): String {
    if (points == null) return "Needs a free account"
    val (from, title) = nextLevel(points) ?: return "You already have the highest title. Thank you."
    val brings = perk(title).replaceFirstChar { it.lowercase() }
    return if (points + adding >= from) "That makes you $title: $brings." else "${from - points} points to $title: $brings."
}

/** Says what something earns, on the page where it is done. Without an account, one can be made right there. */
@Composable
internal fun EarnLine(points: Int, forWhat: String, ui: AccountUiState, account: AccountViewModel, modifier: Modifier = Modifier) {
    if (!HandsetApi.configured) return
    var joining by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HandsetDimens.WellRadius))
            .background(HandsetColors.TileGold.copy(alpha = 0.18f))
            .heightIn(min = 56.dp)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.MilitaryTech, contentDescription = null, tint = HandsetColors.TrustUnofficial, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text("+$points points $forWhat", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
            // Empty while the points are still on their way.
            val note = if (ui.signedIn) ui.profile?.let { earnNote(it.points, points) } else earnNote(null, points)
            if (note != null) Text(note, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        }
        if (!ui.signedIn) TextButton(onClick = { joining = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Create") }
    }
    if (joining) SignInDialog(ui, account) { joining = false }
}

/** The badge, the code for it, and one tap to copy or send it. [link] is where the badge leads. */
@Composable
internal fun BadgeCard(link: String, mine: Boolean) {
    val context = LocalContext.current
    val code = remember(link) { HandsetApi.badgeCode(link) }
    var copied by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(HandsetDimens.CardRadius)).background(HandsetColors.BgSurface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (mine) "Put this badge in your project" else "Know who made it? Send them this badge", style = HandsetType.PostTitle, color = HandsetColors.InkPrimary)
        BadgePicture()
        Text(
            if (mine) "People who find your project get the app in a tap. Paste the code in your README or on your website."
            else "They paste the code in their README or on their website, and people who find the project get the app in a tap.",
            style = HandsetType.Body,
            color = HandsetColors.InkPrimary,
        )
        SelectionContainer {
            Text(
                code,
                style = HandsetType.MonoData,
                color = HandsetColors.InkPrimary,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.BgElevated).padding(12.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val copy = { copyText(context, "Badge", code); copied = true }
            val send = { shareText(context, if (mine) code else "Your app can have a \"Get it on Handset\" badge. Paste this in your README or on your website:\n\n$code") }
            Button(onClick = if (mine) copy else send, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (!mine) "Send it" else if (copied) "Copied" else "Copy code") }
            OutlinedButton(onClick = if (mine) send else copy, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (mine) "Share" else if (copied) "Copied" else "Copy code") }
        }
    }
}

/** Drawn like the one on the server, which is a file type the app cannot show. */
@Composable
private fun BadgePicture() {
    val shape = RoundedCornerShape(15.dp)
    Row(
        Modifier
            .clip(shape)
            .background(HandsetColors.SpotlightBase)
            .border(1.dp, HandsetColors.OnTile.copy(alpha = 0.5f), shape)
            .padding(start = 10.dp, end = 18.dp, top = 9.dp, bottom = 9.dp)
            .clearAndSetSemantics { contentDescription = "The badge: Get it on Handset" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(R.drawable.ic_launcher_handset, contentDescription = null, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
        Column {
            Text("Get it on", style = HandsetType.TileLabel, color = HandsetColors.OnTile)
            Text("Handset", style = HandsetType.PostTitle, color = HandsetColors.OnTile)
        }
    }
}

@Composable
internal fun BadgeDialog(link: String, mine: Boolean, onClose: () -> Unit) = FullScreenDialog(onClose) {
    DialogHeader("Badge", onClose)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(HandsetDimens.ScreenPad)) { BadgeCard(link, mine) }
}
