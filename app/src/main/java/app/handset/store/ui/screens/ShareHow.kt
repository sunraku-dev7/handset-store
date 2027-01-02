package app.handset.store.ui.screens

import coil3.compose.AsyncImage
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.handset.store.R
import app.handset.store.ui.components.IosSegmentedControl
import app.handset.store.ui.components.WideButton
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

private const val EXAMPLE_PAGE = "https://en.wikipedia.org/wiki/List_of_free_and_open-source_Android_applications"
private const val EXAMPLE_APP = "https://play.google.com/store/apps/details?id=com.google.android.youtube"

/** Opens the phone's own share list, so what follows is the real thing. */
private fun tryShare(context: Context, link: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
    context.startActivity(Intent.createChooser(send, null))
}

/** How sharing to Handset goes, step by step, each one drawn the way it looks on a phone. */
@Composable
internal fun ShareHowPage(onClose: () -> Unit) {
    val context = LocalContext.current
    var from by rememberSaveable { mutableIntStateOf(0) }
    val play = from == 1
    // The guide's card would cover the steps.
    CompositionLocalProvider(LocalGuideCard provides null) {
        FullScreenDialog(onClose) {
            DialogHeader("How to share", onClose)
            IosSegmentedControl(
                options = listOf("Website", "Play Store"),
                icons = listOf(Icons.Rounded.Language, Icons.Rounded.ShoppingBag),
                selectedIndex = from,
                onSelect = { from = it },
                modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp),
            )
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (play) {
                    Step(1, "Open an app, tap the three dots, then Share") { PlayDrawing() }
                    Step(2, "Pick Handset") { ShareListDrawing() }
                    Step(3, "See free apps to use instead") { SwapDrawing() }
                } else {
                    Step(1, "Open a page about apps and tap Share") { PageDrawing() }
                    Step(2, "Pick Handset") { ShareListDrawing() }
                    Step(3, "Tick the apps you want") { FoundDrawing() }
                }
            }
            Column(Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (play) "This shares YouTube's Play Store page. Pick Handset when the list opens." else "This shares a real page about free apps. Pick Handset when the list opens.",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                )
                WideButton("Try it now", { tryShare(context, if (play) EXAMPLE_APP else EXAMPLE_PAGE) })
            }
        }
    }
}

@Composable
private fun Step(number: Int, title: String, drawing: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(HandsetColors.Accent), contentAlignment = Alignment.Center) {
                Text("$number", style = HandsetType.CardTitle, color = HandsetColors.OnAccent)
            }
            Text(title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(HandsetDimens.CardRadius))
                .background(HandsetColors.BgSurface)
                .padding(14.dp)
                // The title already says it.
                .clearAndSetSemantics {},
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = drawing,
        )
    }
}

/** The ring around the thing to tap. */
@Composable
private fun TapHere(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(HandsetDimens.WellRadius)
    Box(Modifier.border(2.dp, HandsetColors.Lime, shape).padding(6.dp), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun Line(width: Float, height: Dp = 8.dp) {
    Box(Modifier.fillMaxWidth(width).height(height).clip(CircleShape).background(HandsetColors.BgElevated))
}

@Composable
private fun Tile(icon: ImageVector, tint: Color, size: Dp = 44.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(HandsetDimens.BadgeRadius)).background(tint), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = HandsetColors.OnTile, modifier = Modifier.size(size / 2))
    }
}

@Composable
private fun PageDrawing() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.weight(1f).clip(CircleShape).background(HandsetColors.BgElevated).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = HandsetColors.InkSecondary, modifier = Modifier.size(14.dp))
            Text("any-blog.com", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, maxLines = 1)
        }
        TapHere { Icon(Icons.Rounded.Share, contentDescription = null, tint = HandsetColors.InkPrimary, modifier = Modifier.size(22.dp)) }
    }
    Text("10 free apps worth having", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
    Line(1f)
    Line(0.7f)
}

@Composable
private fun PlayDrawing() {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile(Icons.Rounded.MusicNote, HandsetColors.TileOrange)
        Column(Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("A music app", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
            Line(0.8f)
            Line(0.5f)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.MoreVert, contentDescription = null, tint = HandsetColors.InkPrimary, modifier = Modifier.size(24.dp))
            TapHere { Text("Share", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.padding(horizontal = 10.dp)) }
        }
    }
}

@Composable
private fun ShareListDrawing() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Target("Messages") { Tile(Icons.Rounded.Sms, HandsetColors.TileGrey) }
        TapHere {
            Target("Handset") {
                AsyncImage(R.drawable.ic_launcher_handset, contentDescription = null, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(HandsetDimens.BadgeRadius)))
            }
        }
        Target("Mail") { Tile(Icons.Rounded.Email, HandsetColors.TileGrey) }
        Target("Copy") { Tile(Icons.Rounded.ContentCopy, HandsetColors.TileGrey) }
    }
}

@Composable
private fun Target(name: String, icon: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        icon()
        Text(name, style = HandsetType.TileLabel, color = HandsetColors.InkPrimary, maxLines = 1)
    }
}

@Composable
private fun FoundDrawing() {
    Found(Icons.Rounded.PlayArrow, HandsetColors.TileRed, "Video player", ticked = true)
    Found(Icons.Rounded.Photo, HandsetColors.TileBlue, "Photo gallery", ticked = true)
    Found(Icons.Rounded.Lock, HandsetColors.TileTeal, "Password manager", ticked = false)
    DrawnButton("Install 2 apps", Modifier.fillMaxWidth())
}

@Composable
private fun Found(icon: ImageVector, tint: Color, name: String, ticked: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile(icon, tint, 36.dp)
        Text(name, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.weight(1f))
        Icon(
            if (ticked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
            contentDescription = null,
            tint = if (ticked) HandsetColors.Lime else HandsetColors.InkSecondary,
        )
    }
}

@Composable
private fun SwapDrawing() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile(Icons.Rounded.MusicNote, HandsetColors.TileGreen)
        Column(Modifier.weight(1f)) {
            Text("A free music app", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
            Text("Use this one instead", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        }
        DrawnButton("Get")
    }
}

@Composable
private fun DrawnButton(label: String, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.Accent).padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = HandsetType.CardTitle, color = HandsetColors.OnAccent) }
}
