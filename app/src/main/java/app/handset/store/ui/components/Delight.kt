package app.handset.store.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.handset.store.ui.theme.HandsetColors
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A number whose digits roll into place like a mileage counter whenever it changes, and [fromZero] the first time it is shown. */
@Composable
fun RollingNumber(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, fromZero: Boolean = true) {
    if (LocalReducedMotion.current) {
        Text(text, modifier, style = style, color = color, maxLines = 1)
        return
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val digits = remember(style, density) { List(10) { measurer.measure("$it", style) } }
    Row(modifier.clearAndSetSemantics { contentDescription = text }) {
        text.forEachIndexed { at, sign ->
            // Counted from the right, so that $99 to $102 keeps its last digit in place.
            key(text.length - at) {
                if (sign in '0'..'9') RollingDigit(sign - '0', at, digits, color, fromZero) else Text("$sign", style = style, color = color)
            }
        }
    }
}

@Composable
private fun RollingDigit(digit: Int, order: Int, digits: List<TextLayoutResult>, color: Color, fromZero: Boolean) {
    var rolled by rememberSaveable { mutableStateOf(!fromZero) }
    val at = remember { Animatable(if (rolled) digit.toFloat() else 0f) }
    LaunchedEffect(digit) {
        if (!rolled) delay(order * 20L)
        rolled = true
        at.animateTo(digit.toFloat(), spring(dampingRatio = 0.82f, stiffness = 260f))
    }
    fun place() = at.value.coerceIn(0f, 9f)
    Spacer(
        Modifier
            .layout { measurable, _ ->
                val low = floor(place()).toInt()
                val width = lerp(digits[low].size.width.toFloat(), digits[(low + 1).coerceAtMost(9)].size.width.toFloat(), place() - low).roundToInt()
                val placed = measurable.measure(Constraints.fixed(width, digits[0].size.height))
                layout(width, digits[0].size.height) { placed.place(0, 0) }
            }
            .drawBehind {
                val low = floor(place()).toInt()
                val gone = (place() - low) * size.height
                clipRect {
                    drawText(digits[low], color, Offset(0f, -gone))
                    if (gone > 0f) drawText(digits[low + 1], color, Offset(0f, size.height - gone))
                }
            },
    )
}

private const val PIECES = 28

/** A short burst of paper when [done] turns true while it is on screen. Something that was done before stays quiet. */
@Composable
fun Modifier.celebrate(done: Boolean): Modifier {
    if (LocalReducedMotion.current) return this
    val time = remember { Animatable(1f) }
    var before by remember { mutableStateOf(done) }
    LaunchedEffect(done) {
        val now = done && !before
        before = done
        if (now) {
            time.snapTo(0f)
            time.animateTo(1f, tween(1100, easing = LinearOutSlowInEasing))
        }
    }
    val colors = HandsetColors.party
    return drawWithContent {
        drawContent()
        val t = time.value
        if (t >= 1f) return@drawWithContent
        repeat(PIECES) { i ->
            // Spread without luck: each piece turns by the golden angle from the one before.
            val angle = Math.toRadians(i * 137.5)
            val reach = (70 + i % 5 * 26).dp.toPx() * t
            val spot = Offset(
                center.x + cos(angle).toFloat() * reach * 1.35f,
                center.y + sin(angle).toFloat() * reach * 0.8f - 46.dp.toPx() * t + 90.dp.toPx() * t * t,
            )
            val piece = Size((5 + i % 3).dp.toPx(), (8 + i % 2 * 3).dp.toPx())
            rotate(i * 47f + 420f * t, spot) {
                drawRoundRect(colors[i % colors.size].copy(alpha = 1f - t * t), spot - Offset(piece.width / 2, piece.height / 2), piece, CornerRadius(1.5.dp.toPx()))
            }
        }
    }
}

/** Jumps a little when [on] turns true: a like, a vote, something saved. */
@Composable
fun Modifier.pop(on: Boolean): Modifier {
    if (LocalReducedMotion.current) return this
    val size = remember { Animatable(1f) }
    var before by remember { mutableStateOf(on) }
    LaunchedEffect(on) {
        val now = on && !before
        before = on
        if (now) {
            size.snapTo(0.5f)
            size.animateTo(1f, spring(dampingRatio = 0.32f, stiffness = 420f))
        }
    }
    return graphicsLayer {
        scaleX = size.value
        scaleY = size.value
    }
}

/** Springs up to its size when it is first shown. It can be seen from the start. */
@Composable
fun Modifier.popIn(): Modifier {
    if (LocalReducedMotion.current) return this
    val size = remember { Animatable(0.6f) }
    LaunchedEffect(Unit) { size.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 700f)) }
    return graphicsLayer {
        scaleX = size.value
        scaleY = size.value
    }
}

/** What everything that can be tapped does under the finger: it sinks a little and lights up. */
object SinkIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = SinkNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = -7
}

private class SinkNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val depth = Animatable(0f)
    private var focused by mutableStateOf(false)

    override fun onAttach() {
        coroutineScope.launch {
            var presses = 0
            source.interactions.collect {
                when (it) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses--
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                }
                val down = presses > 0
                launch { depth.animateTo(if (down) 1f else 0f, if (down) spring(stiffness = 1400f) else spring(dampingRatio = 0.5f, stiffness = 420f)) }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val deep = depth.value
        val by = if (currentValueOf(LocalReducedMotion)) 1f else 1f - 0.05f * deep
        scale(by) { this@draw.drawContent() }
        val light = (0.09f * deep).coerceAtLeast(0f) + if (focused) 0.12f else 0f
        if (light > 0f) drawRect(HandsetColors.InkPrimary.copy(alpha = light))
    }
}
