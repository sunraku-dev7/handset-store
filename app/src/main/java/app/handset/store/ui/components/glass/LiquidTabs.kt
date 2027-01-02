/*
 * Adapted from LiquidBottomTabs in the catalog app of AndroidLiquidGlass
 * (https://github.com/Kyant0/AndroidLiquidGlass).
 * Copyright 2025 Kyant. Licensed under the Apache License, Version 2.0.
 * Changed: tab list with icons and badges, app theme colors, still under Reduce Motion.
 */
package app.handset.store.ui.components.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import app.handset.store.ui.components.GlassNavTabSpec
import app.handset.store.ui.components.LocalReducedMotion
import app.handset.store.ui.components.pop
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalAppThemeStyle
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** A glass bar with a droplet that can be dragged across the tabs, refracting what is under it. */
@Composable
fun <T> LiquidTabBar(
    tabs: List<GlassNavTabSpec<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    val count = tabs.size
    val calm = LocalReducedMotion.current
    val accent = HandsetColors.Accent
    val style = LocalAppThemeStyle.current
    val blurred = style.usesGlassBlur
    val refracts = style.usesLens
    val container = if (blurred) HandsetColors.GlassBar else HandsetColors.BgElevated
    val selectedIndex = tabs.indexOfFirst { it.value == selected }.coerceAtLeast(0)
    val external by rememberUpdatedState(selectedIndex)
    val choose by rememberUpdatedState(onSelect)
    val currentTabs by rememberUpdatedState(tabs)
    val tabsBackdrop = rememberLayerBackdrop()

    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val density = LocalDensity.current
        val totalWidth = constraints.maxWidth.toFloat()
        val tabWidth = (totalWidth - with(density) { 8.dp.toPx() }) / count
        val pull = remember { Animatable(0f) }
        val panelOffset by remember(density, totalWidth) {
            derivedStateOf {
                val fraction = (pull.value / totalWidth).fastCoerceIn(-1f, 1f)
                with(density) { 4.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction)) }
            }
        }
        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val scope = rememberCoroutineScope()
        var currentIndex by remember { mutableIntStateOf(selectedIndex) }
        val drag = remember(scope, count, tabWidth, calm) {
            DampedDragAnimation(
                animationScope = scope,
                initialValue = external.toFloat(),
                valueRange = 0f..(count - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = if (calm) 1f else 78f / 56f,
                onDragStopped = {
                    val target = targetValue.fastRoundToInt().fastCoerceIn(0, count - 1)
                    currentIndex = target
                    animateToValue(target.toFloat())
                    scope.launch { pull.animateTo(0f, spring(1f, 300f, 0.5f)) }
                },
                onDrag = { _, amount ->
                    updateValue((targetValue + amount.x / tabWidth * if (isLtr) 1f else -1f).fastCoerceIn(0f, (count - 1).toFloat()))
                    scope.launch { pull.snapTo(pull.value + amount.x) }
                },
            )
        }
        LaunchedEffect(Unit) { snapshotFlow { external }.collectLatest { currentIndex = it } }
        LaunchedEffect(drag) {
            snapshotFlow { currentIndex }.drop(1).collectLatest { index ->
                drag.animateToValue(index.toFloat())
                if (index != external) choose(currentTabs[index].value)
            }
        }
        val highlight = remember(scope, tabWidth) {
            InteractiveHighlight(scope) { size, _ ->
                Offset(
                    if (isLtr) (drag.value + 0.5f) * tabWidth + panelOffset else size.width - (drag.value + 0.5f) * tabWidth + panelOffset,
                    size.height / 2f,
                )
            }
        }

        val items: @Composable RowScope.(Float, Boolean) -> Unit = { pressScale, tinted ->
            tabs.forEachIndexed { index, tab ->
                // The tinted copy is one colour all over, so a filled tab would be a blot there.
                val filled = tab.highlighted && !tinted
                val ink = if (filled) HandsetColors.OnTileScreen else HandsetColors.InkPrimary
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .then(if (filled) Modifier.background(HandsetColors.cardFill(HandsetColors.TileScreen)) else Modifier)
                        .clickable(interactionSource = null, indication = null, role = Role.Tab) {
                            // Tapping the current tab again is passed on; the screen decides what it means.
                            if (index == currentIndex) choose(tab.value) else currentIndex = index
                        }
                        .semantics {
                            this.selected = index == external
                            if (tab.badgeCount > 0) stateDescription = "${tab.badgeCount} new"
                        }
                        .graphicsLayer {
                            val scale = lerp(1f, pressScale, drag.pressProgress)
                            scaleX = scale
                            scaleY = scale
                        },
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(tab.icon, contentDescription = null, tint = ink, modifier = Modifier.pop(index == external).size(22.dp))
                    Text(tab.label, style = HandsetType.TileLabel, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // The bar itself.
        Row(
            Modifier
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        if (blurred) {
                            vibrancy()
                            blur(if (refracts) 8.dp.toPx() else 20.dp.toPx())
                        }
                        if (refracts) lens(24.dp.toPx(), 24.dp.toPx())
                    },
                    layerBlock = {
                        val scale = lerp(1f, 1f + 16.dp.toPx() / size.width, drag.pressProgress)
                        scaleX = scale
                        scaleY = scale
                    },
                    onDrawSurface = { drawRect(container) },
                )
                .then(highlight.modifier)
                .height(64.dp)
                .fillMaxWidth()
                .padding(4.dp)
                // The droplet draws its own tinted copy, so nothing is drawn under it. Otherwise icons double.
                .drawWithContent {
                    val squash = drag.velocity / 10f
                    val wide = tabWidth * drag.scaleX / (1f - (squash * 0.75f).fastCoerceIn(-0.2f, 0.2f))
                    val tall = size.height * drag.scaleY * (1f - (squash * 0.25f).fastCoerceIn(-0.2f, 0.2f))
                    val along = (drag.value + 0.5f) * tabWidth
                    val x = if (isLtr) along else size.width - along
                    val droplet = Path().apply {
                        addRoundRect(
                            RoundRect(x - wide / 2f, (size.height - tall) / 2f, x + wide / 2f, (size.height + tall) / 2f, CornerRadius(tall / 2f)),
                        )
                    }
                    clipPath(droplet, ClipOp.Difference) { this@drawWithContent.drawContent() }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) { items(1f, false) }

        // An unseen copy tinted with the accent; the droplet refracts it.
        Row(
            Modifier
                .clearAndSetSemantics {}
                .alpha(0f)
                .layerBackdrop(tabsBackdrop)
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        val press = drag.pressProgress
                        if (blurred) {
                            vibrancy()
                            blur(8.dp.toPx())
                        }
                        if (refracts) lens(24.dp.toPx() * press, 24.dp.toPx() * press)
                    },
                    highlight = { Highlight.Default.copy(alpha = drag.pressProgress) },
                    onDrawSurface = { drawRect(container) },
                )
                .then(highlight.modifier)
                .height(56.dp)
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .graphicsLayer(colorFilter = ColorFilter.tint(accent)),
            verticalAlignment = Alignment.CenterVertically,
        ) { items(1.2f, true) }

        // The droplet.
        Box(
            Modifier
                .padding(horizontal = 4.dp)
                .graphicsLayer {
                    translationX = if (isLtr) drag.value * tabWidth + panelOffset else size.width - (drag.value + 1f) * tabWidth + panelOffset
                }
                .then(highlight.gestureModifier)
                .then(drag.modifier)
                .drawBackdrop(
                    backdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop),
                    shape = { CircleShape },
                    effects = {
                        val press = drag.pressProgress
                        if (refracts) lens(10.dp.toPx() * press, 14.dp.toPx() * press, chromaticAberration = true)
                    },
                    highlight = { Highlight.Default.copy(alpha = drag.pressProgress) },
                    shadow = { Shadow(alpha = drag.pressProgress) },
                    innerShadow = { InnerShadow(radius = 8.dp * drag.pressProgress, alpha = drag.pressProgress) },
                    layerBlock = {
                        scaleX = drag.scaleX
                        scaleY = drag.scaleY
                        val velocity = drag.velocity / 10f
                        scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = {
                        val press = drag.pressProgress
                        drawRect(HandsetColors.InkPrimary.copy(alpha = 0.1f), alpha = 1f - press)
                        drawRect(Color.Black.copy(alpha = 0.03f * press))
                    },
                )
                .height(56.dp)
                .fillMaxWidth(1f / count),
        )

        // Counts sit above the droplet, so its tint never turns them into blobs.
        Row(
            Modifier
                .clearAndSetSemantics {}
                .graphicsLayer { translationX = panelOffset }
                .height(64.dp)
                .fillMaxWidth()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(22.dp)) {
                        if (tab.badgeCount > 0) {
                            Badge(Modifier.align(Alignment.TopEnd).wrapContentSize(unbounded = true).offset(x = 14.dp, y = (-5).dp)) {
                                Text(tab.badgeCount.coerceAtMost(99).toString())
                            }
                        }
                    }
                    Text(tab.label, style = HandsetType.TileLabel, maxLines = 1, modifier = Modifier.alpha(0f))
                }
            }
        }
    }
}
