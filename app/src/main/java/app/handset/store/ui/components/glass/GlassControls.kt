/*
 * LiquidToggle, LiquidSlider and the press stretch are adapted from the catalog app of
 * AndroidLiquidGlass (https://github.com/Kyant0/AndroidLiquidGlass).
 * Copyright 2025 Kyant. Licensed under the Apache License, Version 2.0.
 * Changed: colors come from the app theme, the backdrop is the surface the control sits on.
 */
package app.handset.store.ui.components.glass

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import app.handset.store.ui.components.LocalReducedMotion
import app.handset.store.ui.theme.HandsetColors
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh
import kotlinx.coroutines.flow.collectLatest

/** The lit top edge that reads as the rim of a pane of glass. */
fun Modifier.glassRim(shape: Shape): Modifier = border(
    0.75.dp,
    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.14f))),
    shape,
)

/** Press response of a glass button: it swells, leans toward the finger and lights up under it. */
fun Modifier.liquidPress(enabled: Boolean = true): Modifier = composed {
    if (!enabled || LocalReducedMotion.current) return@composed this
    val scope = rememberCoroutineScope()
    val highlight = remember(scope) { InteractiveHighlight(scope) }
    this
        .graphicsLayer {
            val progress = highlight.pressProgress
            val pressScale = lerp(1f, 1f + 4.dp.toPx() / size.height, progress)
            val maxOffset = size.minDimension
            val offset = highlight.offset
            translationX = maxOffset * tanh(0.05f * offset.x / maxOffset)
            translationY = maxOffset * tanh(0.05f * offset.y / maxOffset)
            val maxDragScale = 4.dp.toPx() / size.height
            val angle = atan2(offset.y, offset.x)
            scaleX = pressScale + maxDragScale * abs(cos(angle) * offset.x / size.maxDimension) * (size.width / size.height).fastCoerceAtMost(1f)
            scaleY = pressScale + maxDragScale * abs(sin(angle) * offset.y / size.maxDimension) * (size.height / size.width).fastCoerceAtMost(1f)
        }
        .then(highlight.modifier)
        .then(highlight.gestureModifier)
}

@Composable
fun LiquidToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val surface = HandsetColors.BgSurface
    val backdrop = rememberCanvasBackdrop { drawRect(surface) }
    val accent = HandsetColors.TrustVerified
    val track = Color(0xFF787880).copy(alpha = 0.36f)
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val dragWidth = with(LocalDensity.current) { 20.dp.toPx() }
    val scope = rememberCoroutineScope()
    val selected by rememberUpdatedState(checked)
    val select by rememberUpdatedState(onCheckedChange)
    var didDrag by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(if (checked) 1f else 0f) }
    val drag = remember(scope) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = fraction,
            valueRange = 0f..1f,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 1.5f,
            onDragStopped = {
                if (didDrag) {
                    fraction = if (targetValue >= 0.5f) 1f else 0f
                    select(fraction == 1f)
                    didDrag = false
                }
            },
            onDrag = { _, amount ->
                if (!didDrag) didDrag = amount.x != 0f
                val delta = amount.x / dragWidth
                fraction = (if (isLtr) fraction + delta else fraction - delta).fastCoerceIn(0f, 1f)
            },
        )
    }
    LaunchedEffect(drag) { snapshotFlow { fraction }.collectLatest { drag.updateValue(it) } }
    LaunchedEffect(drag) {
        snapshotFlow { selected }.collectLatest { on ->
            val target = if (on) 1f else 0f
            if (target != fraction) {
                fraction = target
                drag.animateToValue(target)
            }
        }
    }

    val trackBackdrop = rememberLayerBackdrop()
    Box(
        modifier.toggleable(value = checked, interactionSource = null, indication = null, role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .layerBackdrop(trackBackdrop)
                .clip(CircleShape)
                .drawBehind { drawRect(lerp(track, accent, drag.value)) }
                .size(64.dp, 28.dp),
        )
        Box(
            Modifier
                .graphicsLayer {
                    val padding = 2.dp.toPx()
                    translationX = if (isLtr) lerp(padding, padding + dragWidth, drag.value) else lerp(-padding, -(padding + dragWidth), drag.value)
                }
                .then(drag.modifier)
                .drawBackdrop(
                    backdrop = rememberCombinedBackdrop(
                        backdrop,
                        rememberBackdrop(trackBackdrop) { drawTrack ->
                            val press = drag.pressProgress
                            scale(lerp(2f / 3f, 0.75f, press), lerp(0f, 0.75f, press)) { drawTrack() }
                        },
                    ),
                    shape = { CircleShape },
                    effects = {
                        val press = drag.pressProgress
                        blur(8.dp.toPx() * (1f - press))
                        lens(5.dp.toPx() * press, 10.dp.toPx() * press, chromaticAberration = true)
                    },
                    highlight = {
                        Highlight.Ambient.copy(
                            width = Highlight.Ambient.width / 1.5f,
                            blurRadius = Highlight.Ambient.blurRadius / 1.5f,
                            alpha = drag.pressProgress,
                        )
                    },
                    shadow = { Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.05f)) },
                    innerShadow = { InnerShadow(radius = 4.dp * drag.pressProgress, alpha = drag.pressProgress) },
                    layerBlock = {
                        scaleX = drag.scaleX
                        scaleY = drag.scaleY
                        val velocity = drag.velocity / 50f
                        scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = { drawRect(Color.White.copy(alpha = 1f - drag.pressProgress)) },
                )
                .size(40.dp, 24.dp),
        )
    }
}

@Composable
fun LiquidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
) {
    val surface = HandsetColors.BgSurface
    val backdrop = rememberCanvasBackdrop { drawRect(surface) }
    val accent = HandsetColors.AccentBlue
    val track = Color(0xFF787880).copy(alpha = 0.36f)
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValueChange)
    val trackBackdrop = rememberLayerBackdrop()

    var dragging by remember { mutableStateOf(false) }
    var width by remember { mutableIntStateOf(1) }
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val scope = rememberCoroutineScope()
    val drag = remember(scope) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = current,
            valueRange = valueRange,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 1.5f,
            onDragStopped = {},
            onDrag = { _, _ -> },
        )
    }
    // The finger's position is the value, so nothing depends on how fast the saved setting comes back.
    fun moveTo(x: Float) {
        val across = (x / width).coerceIn(0f, 1f)
        val target = valueRange.start + (valueRange.endInclusive - valueRange.start) * if (isLtr) across else 1f - across
        drag.updateValue(target)
        change(target)
    }
    LaunchedEffect(drag) {
        snapshotFlow { current }.collectLatest { if (!dragging && drag.targetValue != it) drag.updateValue(it) }
    }

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .pointerInput(drag) { detectTapGestures { moveTo(it.x) } }
            // Claiming only sideways movement leaves the sheet free to scroll, and keeps it from stealing the drag.
            .pointerInput(drag) {
                fun end() {
                    dragging = false
                    drag.release()
                }
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragging = true
                        drag.press()
                        moveTo(it.x)
                    },
                    onDragEnd = ::end,
                    onDragCancel = ::end,
                ) { pointer, _ ->
                    pointer.consume()
                    moveTo(pointer.position.x)
                }
            }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
                setProgress { change(it.coerceIn(valueRange)); true }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val length = constraints.maxWidth

        Box(Modifier.layerBackdrop(trackBackdrop)) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(track)
                    .height(6.dp)
                    .fillMaxWidth(),
            )
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(accent)
                    .height(6.dp)
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        val filled = (constraints.maxWidth * drag.progress).fastRoundToInt()
                        layout(filled, placeable.height) { placeable.place(0, 0) }
                    },
            )
        }

        Box(
            Modifier
                .graphicsLayer {
                    translationX = (-size.width / 2f + length * drag.progress)
                        .fastCoerceIn(-size.width / 4f, length - size.width * 3f / 4f) * if (isLtr) 1f else -1f
                }
                .drawBackdrop(
                    backdrop = rememberCombinedBackdrop(
                        backdrop,
                        rememberBackdrop(trackBackdrop) { drawTrack ->
                            val press = drag.pressProgress
                            scale(lerp(2f / 3f, 1f, press), lerp(0f, 1f, press)) { drawTrack() }
                        },
                    ),
                    shape = { CircleShape },
                    effects = {
                        val press = drag.pressProgress
                        blur(8.dp.toPx() * (1f - press))
                        lens(10.dp.toPx() * press, 14.dp.toPx() * press, chromaticAberration = true)
                    },
                    highlight = {
                        Highlight.Ambient.copy(
                            width = Highlight.Ambient.width / 1.5f,
                            blurRadius = Highlight.Ambient.blurRadius / 1.5f,
                            alpha = drag.pressProgress,
                        )
                    },
                    shadow = { Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.05f)) },
                    innerShadow = { InnerShadow(radius = 4.dp * drag.pressProgress, alpha = drag.pressProgress) },
                    layerBlock = {
                        scaleX = drag.scaleX
                        scaleY = drag.scaleY
                        val velocity = drag.velocity / 10f
                        scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = { drawRect(Color.White.copy(alpha = 1f - drag.pressProgress)) },
                )
                .size(40.dp, 24.dp),
        )
    }
}
