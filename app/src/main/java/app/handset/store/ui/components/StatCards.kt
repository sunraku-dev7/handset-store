package app.handset.store.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

/** The big card at the top of a page: an icon in a tinted disc, a title and a line under it. */
@Composable
fun HeroCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    below: @Composable () -> Unit = {},
) {
    IosGroupedCard(modifier = modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(HandsetColors.Accent.copy(alpha = 0.22f), Color.Transparent)))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.popIn().size(72.dp).clip(CircleShape).background(HandsetColors.Accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = HandsetColors.OnAccent, modifier = Modifier.size(38.dp))
            }
            Spacer(Modifier.height(4.dp))
            Text(title, style = HandsetType.ScreenTitle, color = HandsetColors.InkPrimary, textAlign = TextAlign.Center)
            Text(subtitle, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, textAlign = TextAlign.Center)
            below()
        }
    }
}

data class Stat(
    val label: String,
    val value: String,
    val icon: ImageVector,
    val tint: Color,
    val onClick: (() -> Unit)? = null,
)

/** Equal tiles, each with a coloured icon, a large value and its name. */
@Composable
fun StatGrid(stats: List<Stat>, modifier: Modifier = Modifier, perRow: Int = 2) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad).reveal(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        stats.chunked(perRow).forEach { line ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                line.forEach { stat ->
                    val source = remember { MutableInteractionSource() }
                    val click = stat.onClick
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(if (click != null) Modifier.pressSink(source) else Modifier)
                            .clip(RoundedCornerShape(HandsetDimens.CardRadius))
                            .background(HandsetColors.BgSurface)
                            .then(
                                if (click != null) {
                                    Modifier.clickable(source, indication = null, role = Role.Button, onClick = click)
                                } else {
                                    Modifier
                                },
                            )
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(stat.tint.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(stat.icon, contentDescription = null, tint = stat.tint, modifier = Modifier.size(19.dp))
                        }
                        Spacer(Modifier.height(2.dp))
                        if (stat.value.any { it.isDigit() } && stat.value.none { it.isLetter() || it == ' ' }) {
                            RollingNumber(stat.value, HandsetType.CardTitle, HandsetColors.InkPrimary)
                        } else {
                            Text(stat.value, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(stat.label, style = HandsetType.TileLabel, color = HandsetColors.InkSecondary, maxLines = 2)
                    }
                }
                repeat(perRow - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
