package app.handset.store.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.data.repo.sizeLabel
import app.handset.store.engine.AppInstallProgress
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalHandsetSounds
import app.handset.store.ui.theme.LocalStrings
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One labelled action. [active] marks a toggle that is on or the main action of its row. */
data class TileAction(
    val label: String,
    val icon: ImageVector,
    val active: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** The one main action of a page or sheet. [lime] is for getting an app. */
@Composable
fun WideButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, lime: Boolean = false) {
    val sounds = LocalHandsetSounds.current
    val (fill, ink) = when {
        !enabled -> HandsetColors.BgElevated to HandsetColors.InkSecondary
        lime -> HandsetColors.Lime to HandsetColors.OnLime
        else -> HandsetColors.Accent to HandsetColors.OnAccent
    }
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .pressSink(source)
            .clip(RoundedCornerShape(HandsetDimens.WellRadius))
            .background(fill)
            .clickable(source, LocalIndication.current, enabled = enabled, role = Role.Button) {
                sounds?.tap()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = HandsetType.CardTitle, color = ink, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Gets one app. While that runs, the same place shows how far it is and stops it. */
@Composable
fun InstallButton(label: String, progress: AppInstallProgress, onClick: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier, open: Boolean = false) {
    val spot = modifier.celebrate(progress is AppInstallProgress.Installed)
    when (progress) {
        is AppInstallProgress.Resolving -> WavyDownloadBar("Finding the right file...", null, spot, onCancel = onCancel)
        is AppInstallProgress.Downloading -> {
            val fraction = progress.fraction.takeIf { progress.totalBytes > 0L }
            WavyDownloadBar(
                label = "Downloading · ${sizeLabel(progress.downloadedBytes).ifEmpty { "0 MB" }}",
                fraction = fraction,
                modifier = spot,
                percentText = fraction?.let { "${(it * 100).toInt()}%" },
                onCancel = onCancel,
            )
        }
        is AppInstallProgress.VerifyingSignature -> WavyDownloadBar("Checking the download...", null, spot)
        is AppInstallProgress.Installing -> WavyDownloadBar("Installing...", null, spot)
        else -> {
            // The small pills shout their label. A wide button does not have to.
            val calm = if (label == label.uppercase()) label.lowercase().replaceFirstChar(Char::titlecase) else label
            WideButton(calm, onClick, spot, lime = !open)
        }
    }
}

/** Equal-width icon and label tiles, [perRow] to a line, so no action sits off screen. */
@Composable
fun ActionTileGrid(actions: List<TileAction>, modifier: Modifier = Modifier, perRow: Int = 4, fill: Color = HandsetColors.BgSurface) {
    val sounds = LocalHandsetSounds.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.chunked(perRow).forEach { line ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                line.forEach { action ->
                    val ink = if (action.active) HandsetColors.OnAccent else HandsetColors.Accent
                    val source = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .reveal()
                            .pressSink(source, 0.9f)
                            .alpha(if (action.enabled) 1f else 0.4f)
                            .fillMaxHeight()
                            .heightIn(min = 60.dp)
                            .clip(RoundedCornerShape(HandsetDimens.WellRadius))
                            .background(if (action.active) HandsetColors.Accent else fill)
                            .clickable(source, LocalIndication.current, enabled = action.enabled, role = Role.Button) {
                                sounds?.tap()
                                action.onClick()
                            }
                            .padding(horizontal = 4.dp, vertical = 9.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(action.icon, contentDescription = null, tint = ink, modifier = Modifier.pop(action.active).size(20.dp))
                        Spacer(Modifier.height(4.dp))
                        Text(
                            action.label,
                            style = HandsetType.TileLabel,
                            color = if (action.active) HandsetColors.OnAccent else HandsetColors.InkPrimary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // Keep a short last line on the same column widths.
                if (actions.size > perRow) repeat(perRow - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The list sort order, named on the button and picked from a menu. */
@Composable
fun SortMenu(sortMode: Int, onSelect: (Int) -> Unit) {
    val str = LocalStrings.current
    val sounds = LocalHandsetSounds.current
    val options = listOf(str.sortRecommended, str.sortAZ, str.sortZA, str.sortVerifiedFirst, str.sortInstalledFirst)
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .height(36.dp)
                .clip(CircleShape)
                .background(HandsetColors.BgSurface)
                .clickable(role = Role.DropdownList) {
                    sounds?.tap()
                    open = true
                }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.SwapVert, contentDescription = str.sortLabel, tint = HandsetColors.Accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(options[sortMode.coerceIn(0, options.lastIndex)], style = HandsetType.TileLabel, color = HandsetColors.InkPrimary, maxLines = 1)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = HandsetColors.BgElevated) {
            options.forEachIndexed { index, label ->
                DropdownMenuItem(
                    text = { Text(label, style = HandsetType.Body, color = HandsetColors.InkPrimary) },
                    trailingIcon = if (index == sortMode) {
                        { Icon(Icons.Rounded.Check, contentDescription = null, tint = HandsetColors.Accent) }
                    } else {
                        null
                    },
                    onClick = {
                        sounds?.tap()
                        open = false
                        onSelect(index)
                    },
                )
            }
        }
    }
}

/** A "more" button for the actions that are not needed on every visit. [TileAction.active] shows a tick. */
@Composable
fun OverflowMenu(actions: List<TileAction>, modifier: Modifier = Modifier) {
    val sounds = LocalHandsetSounds.current
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(HandsetColors.BgSurface)
                .clickable(role = Role.Button) {
                    sounds?.tap()
                    open = true
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.MoreHoriz, contentDescription = "More", tint = HandsetColors.Accent, modifier = Modifier.size(20.dp))
        }
        ActionMenu(actions, expanded = open, onDismiss = { open = false })
    }
}

@Composable
fun ActionMenu(actions: List<TileAction>, expanded: Boolean, onDismiss: () -> Unit) {
    val sounds = LocalHandsetSounds.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = HandsetColors.BgElevated) {
        actions.forEach { action ->
            DropdownMenuItem(
                text = { Text(action.label, style = HandsetType.Body, color = HandsetColors.InkPrimary) },
                leadingIcon = { Icon(action.icon, contentDescription = null, tint = HandsetColors.Accent) },
                trailingIcon = if (action.active) {
                    { Icon(Icons.Rounded.Check, contentDescription = "On", tint = HandsetColors.Accent) }
                } else {
                    null
                },
                onClick = {
                    sounds?.tap()
                    onDismiss()
                    action.onClick()
                },
            )
        }
    }
}
