package app.handset.store.ui.components

import app.handset.store.ui.components.glass.LiquidTabBar
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.RowScope
import app.handset.store.ui.components.glass.LiquidToggle
import app.handset.store.ui.components.glass.glassRim
import app.handset.store.ui.components.glass.liquidPress
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Tab
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.unit.IntOffset
import app.handset.store.ui.theme.HandsetDimens
import android.graphics.RuntimeShader
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.engine.AppInstallProgress
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetSoundEvent
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalAppThemeStyle
import app.handset.store.ui.theme.LocalHandsetSounds
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

val LocalScreenBackdrop = compositionLocalOf<LayerBackdrop?> { null }

/**
 * Progressive status-bar blur using Haze vertical gradient mask.
 */
/** True for screens drawn below a fixed header, where nothing scrolls under the status bar. */
val LocalUnderSectionHeader = compositionLocalOf { false }

@Composable
fun IosProgressiveStatusBarBlur(
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
    extraHeightBelowStatusBar: Dp = 44.dp,
    blurRadius: Dp = 20.dp,
) {
    if (LocalUnderSectionHeader.current) return
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bandHeight = statusTop + extraHeightBelowStatusBar
    val themeStyle = LocalAppThemeStyle.current
    if (hazeState == null || !themeStyle.usesGlassBlur) {
        val barColor = HandsetColors.BgChassis
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(bandHeight)
                .background(
                    Brush.verticalGradient(
                        0.0f to barColor.copy(alpha = 0.90f),
                        0.55f to barColor.copy(alpha = 0.56f),
                        1.0f to Color.Transparent,
                    ),
                ),
        )
        return
    }
    val subtleTint = Color.Black.copy(alpha = 0.25f)
    val style = remember(subtleTint, blurRadius) {
        HazeBlurStyle {
            blurRadius(blurRadius)
            noiseFactor(0f)
            colorEffects(listOf(HazeColorEffect.tint(subtleTint)))
            progressive(
                HazeProgressive.verticalGradient(
                    easing = LinearEasing,
                    startY = 0f,
                    startIntensity = 1f,
                    endY = Float.POSITIVE_INFINITY,
                    endIntensity = 0f,
                ),
            )
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(bandHeight)
            .hazeBlur(
                input = HazeInput.Sources(hazeState),
                style = style,
                performanceMode = HazePerformanceMode.Balanced,
            ),
    )
}

/**
 * Interactive Liquid Glass circular button with Kyant0 Backdrop refraction,
 * spring scale expansion, rubber-band drag displacement, and sound/haptic feedback.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun IosLiquidGlassCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    size: Dp = 40.dp,
    badgeCount: Int = 0,
    contentDescription: String = "",
    content: @Composable BoxScope.() -> Unit,
) {
    if (LocalAppThemeStyle.current == AppThemeStyle.MATERIAL) {
        val clickSounds = LocalHandsetSounds.current
        BadgedBox(badge = { if (badgeCount > 0) Badge { Text(badgeCount.coerceAtMost(99).toString()) } }, modifier = modifier) {
            FilledTonalIconButton(
                shapes = IconButtonDefaults.shapes(),
                onClick = {
                    clickSounds?.tap()
                    onClick()
                },
                modifier = Modifier.size(size).semantics {
                    if (contentDescription.isNotBlank()) this.contentDescription = contentDescription
                },
            ) { Box(contentAlignment = Alignment.Center, content = content) }
        }
        return
    }
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val sounds = LocalHandsetSounds.current
    val scope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)
    val calm = LocalReducedMotion.current
    val themeStyle = LocalAppThemeStyle.current

    val pressScaleAnim = remember { Animatable(1f) }
    val glowAnim = remember { Animatable(0f) }
    val offsetXAnim = remember { Animatable(0f) }
    val offsetYAnim = remember { Animatable(0f) }

    val maxDisplacementPx = with(density) { 8.dp.toPx() }
    val dragScalePx = with(density) { 26.dp.toPx() }
    val hitSlopPx = with(density) { 14.dp.toPx() }
    val maxClickDragPx = with(density) { 44.dp.toPx() }
    val sizePx = with(density) { size.toPx() }

    val surfaceTint = HandsetColors.BgSurface.copy(alpha = 0.42f)
    val rimBrush = remember {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.44f),
                Color.White.copy(alpha = 0.12f),
            ),
        )
    }

    Box(modifier = modifier.size(size)) {
        val glassModifier = if (backdrop != null && !calm && themeStyle.usesGlassBlur) {
            Modifier
                .fillMaxSize()
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(14.dp.toPx())
                        val safeH = 11.dp.toPx().coerceAtMost(this.size.minDimension * 0.34f)
                        val safeA = 20.dp.toPx()
                        if (themeStyle.usesLens && safeH >= 0.75f && safeA >= 0.75f) {
                            lens(
                                refractionHeight = safeH,
                                refractionAmount = safeA,
                                depthEffect = true,
                                chromaticAberration = true,
                            )
                        }
                    },
                    highlight = {
                        Highlight(
                            width = 0.75.dp,
                            alpha = 0.65f,
                            style = HighlightStyle.Default,
                        )
                    },
                    shadow = {
                        Shadow(
                            radius = 10.dp,
                            offset = DpOffset(0.dp, 3.dp),
                            color = Color.Black.copy(alpha = 0.32f),
                        )
                    },
                    onDrawSurface = {
                        drawRect(surfaceTint)
                    },
                )
        } else {
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(if (themeStyle == AppThemeStyle.OPAQUE) HandsetColors.BgElevated else HandsetColors.GlassFill)
                .border(0.75.dp, rimBrush, CircleShape)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = pressScaleAnim.value
                    scaleY = pressScaleAnim.value
                    translationX = offsetXAnim.value
                    translationY = offsetYAnim.value
                }
                .pointerInput(sizePx, maxDisplacementPx, calm) {
                    var activeAnimJob: Job? = null
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        activeAnimJob?.cancel()
                        activeAnimJob = scope.launch {
                            launch {
                                pressScaleAnim.animateTo(
                                    targetValue = if (calm) 0.94f else 1.14f,
                                    animationSpec = spring(dampingRatio = 0.60f, stiffness = 540f),
                                )
                            }
                            launch {
                                glowAnim.animateTo(
                                    targetValue = 1f,
                                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 620f),
                                )
                            }
                        }

                        var lastPos = down.position
                        var releasedCleanly = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    if (change != null) {
                                        lastPos = change.position
                                        change.consume()
                                        releasedCleanly = true
                                    }
                                    break
                                }
                                change.consume()
                                lastPos = change.position
                                if (!calm) {
                                    val rawDx = lastPos.x - down.position.x
                                    val rawDy = lastPos.y - down.position.y
                                    val rawDist = hypot(rawDx, rawDy)
                                    if (rawDist > 0.5f) {
                                        val displaced = maxDisplacementPx * tanh(rawDist / dragScalePx)
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            offsetXAnim.snapTo((rawDx / rawDist) * displaced)
                                            offsetYAnim.snapTo((rawDy / rawDist) * displaced)
                                        }
                                    }
                                }
                            }
                        } finally {
                            activeAnimJob?.cancel()
                            activeAnimJob = scope.launch {
                                val rel = spring<Float>(dampingRatio = 0.56f, stiffness = 380f)
                                launch { pressScaleAnim.animateTo(1f, rel) }
                                launch { offsetXAnim.animateTo(0f, rel) }
                                launch { offsetYAnim.animateTo(0f, rel) }
                                launch { glowAnim.animateTo(0f, spring(dampingRatio = 0.80f, stiffness = 420f)) }
                            }
                            if (releasedCleanly) {
                                val inside = lastPos.x >= -hitSlopPx &&
                                    lastPos.x <= sizePx + hitSlopPx &&
                                    lastPos.y >= -hitSlopPx &&
                                    lastPos.y <= sizePx + hitSlopPx
                                val moved = hypot(lastPos.x - down.position.x, lastPos.y - down.position.y)
                                if (inside && moved <= maxClickDragPx) {
                                    sounds?.tap()
                                    currentOnClick()
                                }
                            }
                        }
                    }
                }
                .then(
                    if (contentDescription.isNotBlank()) {
                        Modifier.semantics {
                            role = Role.Button
                            this.contentDescription = contentDescription
                        }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(modifier = glassModifier)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        drawContent()
                        val g = glowAnim.value
                        if (g > 0.01f) {
                            drawCircle(color = Color.White.copy(alpha = 0.14f * g))
                        }
                    },
                contentAlignment = Alignment.Center,
                content = content,
            )
        }

        if (badgeCount > 0) {
            val badgeText = if (badgeCount > 99) "99+" else badgeCount.toString()
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-3).dp)
                    .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                    .clip(CircleShape)
                    .background(HandsetColors.DangerLocked)
                    .border(1.5.dp, HandsetColors.BgChassis, CircleShape)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = badgeText,
                    color = Color.White,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}

/* ========================================================================== *
 * Tab bar entries (the glass bar itself is in glass/LiquidTabs.kt)
 * ========================================================================== */

@Immutable
data class GlassNavTabSpec<T>(
    val value: T,
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0,
)

/* ========================================================================== *
 * Sticky Liquid Glass Search Pill
 * ========================================================================== */

@Composable
fun LiquidGlassSearchPill(
    placeholder: String,
    backdrop: Backdrop?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (LocalAppThemeStyle.current == AppThemeStyle.MATERIAL) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth().height(52.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, contentDescription = null)
                Spacer(Modifier.width(16.dp))
                Text(
                    placeholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        return
    }
    val themeStyle = LocalAppThemeStyle.current
    val useGlass = themeStyle.usesGlassBlur
    val bgTint = when (themeStyle) {
        AppThemeStyle.LIQUID_GLASS, AppThemeStyle.FROSTED -> HandsetColors.BgSurface.copy(alpha = 0.62f)
        AppThemeStyle.OPAQUE, AppThemeStyle.MATERIAL -> HandsetColors.BgElevated
    }
    val rim = Brush.verticalGradient(
        listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.06f)),
    )
    val pillMod = if (useGlass && backdrop != null) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { CircleShape },
            effects = {
                vibrancy()
                blur(16.dp.toPx())
                val safeH = 10.dp.toPx().coerceAtMost(size.minDimension * 0.34f)
                val safeA = 18.dp.toPx()
                if (themeStyle.usesLens && safeH >= 0.75f && safeA >= 0.75f) {
                    lens(safeH, safeA, depthEffect = true, chromaticAberration = false)
                }
            },
            highlight = { Highlight(width = 0.6.dp, alpha = 0.45f, style = HighlightStyle.Default) },
            shadow = { Shadow(radius = 12.dp, offset = DpOffset(0.dp, 4.dp), color = Color.Black.copy(alpha = 0.35f)) },
            onDrawSurface = { drawRect(bgTint) },
        )
    } else {
        Modifier
            .clip(CircleShape)
            .background(if (themeStyle == AppThemeStyle.OPAQUE) HandsetColors.BgElevated else HandsetColors.DockBg)
            .border(0.6.dp, rim, CircleShape)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .then(pillMod)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = HandsetColors.InkSecondary,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = placeholder,
            color = HandsetColors.InkSecondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/* ========================================================================== *
 * True iOS Green Optical Switch
 * ========================================================================== */

@Composable
fun IosLiquidSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sounds = LocalHandsetSounds.current
    val haptic = LocalHapticFeedback.current
    val change = { on: Boolean ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        sounds?.tap()
        onCheckedChange(on)
    }
    if (LocalAppThemeStyle.current == AppThemeStyle.MATERIAL) {
        Switch(
            checked = checked,
            onCheckedChange = change,
            modifier = modifier,
            thumbContent = if (checked) {
                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
            } else {
                null
            },
        )
    } else {
        LiquidToggle(checked = checked, onCheckedChange = change, modifier = modifier)
    }
}

/* ========================================================================== *
 * Category Pill Strip & Segmented Control
 * ========================================================================== */

@Immutable
data class IosCategoryPillSpec<T>(
    val value: T,
    val label: String,
    val icon: ImageVector,
)

@Composable
fun <T> IosCategoryPillRow(
    items: List<IosCategoryPillSpec<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sounds = LocalHandsetSounds.current
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items, key = { it.label }) { item ->
            val isSelected = item.value == selected
            if (LocalAppThemeStyle.current == AppThemeStyle.MATERIAL) {
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        sounds?.tap()
                        onSelect(item.value)
                    },
                    label = { Text(item.label) },
                    leadingIcon = { Icon(item.icon, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
                )
                return@items
            }
            val bg = if (isSelected) HandsetColors.AccentBlue else HandsetColors.InkPrimary.copy(alpha = 0.10f)
            val fg = if (isSelected) HandsetColors.OnAccent else HandsetColors.InkPrimary
            Row(
                modifier = Modifier
                    .height(38.dp)
                    .liquidPress()
                    .clip(CircleShape)
                    .background(bg)
                    .glassRim(CircleShape)
                    .clickable {
                        sounds?.tap()
                        onSelect(item.value)
                    }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = item.label,
                    color = fg,
                    fontSize = 14.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun IosSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    icons: List<ImageVector>,
    modifier: Modifier = Modifier,
) {
    val sounds = LocalHandsetSounds.current
    val select = { index: Int ->
        sounds?.tap()
        onSelect(index)
    }
    val selected = selectedIndex.coerceIn(0, options.lastIndex)
    when (LocalAppThemeStyle.current) {
        // The same control as the main tab bar.
        // The same glass bar as the main tabs, over a soft glow so the droplet has something to bend.
        AppThemeStyle.LIQUID_GLASS, AppThemeStyle.FROSTED, AppThemeStyle.OPAQUE -> {
            val base = HandsetColors.BgSurface
            val glow = HandsetColors.AccentBlue.copy(alpha = 0.16f)
            LiquidTabBar(
                tabs = options.mapIndexed { i, label -> GlassNavTabSpec(i, label, icons[i]) },
                selected = selected,
                onSelect = select,
                backdrop = rememberCanvasBackdrop {
                    drawRect(base)
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, glow, Color.Transparent)))
                },
                modifier = modifier.fillMaxWidth(),
            )
        }
        // Material 3 Expressive connected button group: the chosen button rounds out as it is picked.
        AppThemeStyle.MATERIAL -> Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            options.forEachIndexed { index, label ->
                ToggleButton(
                    checked = index == selected,
                    onCheckedChange = { select(index) },
                    modifier = Modifier.weight(1f).height(56.dp).semantics { role = Role.Tab },
                    shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(icons[index], contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.height(3.dp))
                        Text(label, style = HandsetType.TileLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/* ========================================================================== *
 * Grouped Cards, Rows & Section Headers
 * ========================================================================== */

@Composable
fun IosGroupedCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val material = LocalAppThemeStyle.current == AppThemeStyle.MATERIAL
    val shape = if (material) MaterialTheme.shapes.large else RoundedCornerShape(cornerRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .reveal(1)
            .clip(shape)
            .background(HandsetColors.BgSurface)
            .then(if (material) Modifier else Modifier.glassRim(shape)),
        content = content,
    )
}

@Composable
fun IosSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    if (LocalAppThemeStyle.current == AppThemeStyle.MATERIAL) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        return
    }
    Text(
        text = text.uppercase(),
        color = HandsetColors.InkSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.5.sp,
        modifier = modifier.padding(horizontal = 24.dp, vertical = 6.dp),
    )
}

/** A row icon on one of Material 3's shapes, in a tonal color picked from the row's name. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShapedIcon(icon: ImageVector, key: String) {
    val scheme = MaterialTheme.colorScheme
    val pick = Math.floorMod(key.hashCode(), 3)
    val shape = when (pick) {
        0 -> MaterialShapes.Cookie9Sided
        1 -> MaterialShapes.Clover4Leaf
        else -> MaterialShapes.Sunny
    }.toShape()
    val (container, ink) = when (pick) {
        0 -> scheme.primaryContainer to scheme.onPrimaryContainer
        1 -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    Box(Modifier.size(40.dp).clip(shape).background(container), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun IosGroupedNavigationRow(
    title: String,
    modifier: Modifier = Modifier,
    valueText: String? = null,
    valueColor: Color = HandsetColors.InkSecondary,
    titleColor: Color = HandsetColors.InkPrimary,
    icon: ImageVector? = null,
    iconBg: Color = HandsetColors.AccentBlue,
    showChevron: Boolean = true,
    showDivider: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val sounds = LocalHandsetSounds.current
    if (LocalAppThemeStyle.current == AppThemeStyle.MATERIAL) {
        Column(modifier.fillMaxWidth()) {
            ListItem(
                headlineContent = { Text(title, color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = if (onClick != null) {
                    Modifier.clickable {
                        sounds?.tap()
                        onClick()
                    }
                } else {
                    Modifier
                },
                leadingContent = leading ?: icon?.let { { ShapedIcon(it, title) } },
                trailingContent = trailing ?: {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!valueText.isNullOrBlank()) Text(valueText, color = valueColor, maxLines = 1)
                        if (showChevron) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            if (showDivider) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
        return
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable {
                        sounds?.tap()
                        onClick()
                    }
                } else Modifier,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(12.dp))
            } else if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(29.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(iconBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
            }
            Text(
                text = title,
                color = titleColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) {
                trailing()
            } else {
                if (!valueText.isNullOrBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = valueText,
                        color = valueColor,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (showChevron) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = HandsetColors.InkTelemetry,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = if (icon != null) 57.dp else 16.dp)
                    .height(0.5.dp)
                    .background(HandsetColors.InkPrimary.copy(alpha = 0.09f)),
            )
        }
    }
}

/* ========================================================================== *
 * Capsule GET / OPEN / UPDATE / Progress Ring Action Button
 * ========================================================================== */

enum class ActionPillVariant {
    PRIMARY_BLUE,
    SECONDARY_GRAY,
    HERO_TRANSLUCENT,
    DONE_GREEN,
    MUTED,
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun IosAppActionPill(
    label: String,
    variant: ActionPillVariant,
    modifier: Modifier = Modifier,
    progress: AppInstallProgress = AppInstallProgress.Idle,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onCancel: (() -> Unit)? = null,
) {
    val sounds = LocalHandsetSounds.current
    val isDownloading = progress is AppInstallProgress.Downloading
    val isConnectingOrVerifying = progress is AppInstallProgress.VerifyingSignature || progress is AppInstallProgress.Installing

    if ((isDownloading || isConnectingOrVerifying) && onCancel != null) {
        if (LocalAppThemeStyle.current == AppThemeStyle.MATERIAL) {
            Box(
                modifier = modifier.size(40.dp).clip(CircleShape).clickable(enabled = isDownloading) {
                    sounds?.tap()
                    onCancel()
                },
                contentAlignment = Alignment.Center,
            ) {
                if (progress is AppInstallProgress.Downloading) {
                    val sweep by animateFloatAsState(progress.fraction.coerceIn(0.02f, 1f), label = "wavyRing")
                    CircularWavyProgressIndicator(progress = { sweep }, modifier = Modifier.size(36.dp))
                    Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary))
                } else {
                    LoadingIndicator(Modifier.size(36.dp))
                }
            }
            return
        }
        val ringBlue = if (variant == ActionPillVariant.HERO_TRANSLUCENT) Color.White else HandsetColors.AccentBlue
        val track = ringBlue.copy(alpha = 0.25f)
        val frac = when (progress) {
            is AppInstallProgress.Downloading -> progress.fraction.coerceIn(0.02f, 1f)
            is AppInstallProgress.VerifyingSignature -> 0.90f
            is AppInstallProgress.Installing -> 0.96f
            else -> 0f
        }
        val animFrac by animateFloatAsState(
            targetValue = frac,
            animationSpec = tween(220),
            label = "dlSweep",
        )
        val inf = rememberInfiniteTransition(label = "connectSpin")
        val spinAngle by inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            label = "spinAngle",
        )
        Box(
            modifier = modifier
                .size(30.dp)
                .clip(CircleShape)
                .clickable(enabled = isDownloading) {
                    sounds?.tap()
                    onCancel()
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(2.dp)) {
                val stroke = 2.5.dp.toPx()
                if (isDownloading) {
                    drawArc(track, 0f, 360f, false, style = Stroke(stroke, cap = StrokeCap.Round))
                    drawArc(ringBlue, -90f, animFrac * 360f, false, style = Stroke(stroke, cap = StrokeCap.Round))
                } else {
                    drawArc(track, 0f, 360f, false, style = Stroke(stroke, cap = StrokeCap.Round))
                    drawArc(ringBlue, spinAngle, 260f, false, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
            if (isDownloading) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(ringBlue),
                )
            }
        }
        return
    }

    val (bg, textColor) = when (variant) {
        ActionPillVariant.PRIMARY_BLUE -> HandsetColors.AccentBlue to HandsetColors.OnAccent
        ActionPillVariant.SECONDARY_GRAY -> HandsetColors.BgElevated to HandsetColors.AccentBlue
        ActionPillVariant.HERO_TRANSLUCENT -> Color.White.copy(alpha = 0.24f) to Color.White
        ActionPillVariant.DONE_GREEN -> Color(0xFF30D158).copy(alpha = 0.16f) to Color(0xFF30D158)
        ActionPillVariant.MUTED -> HandsetColors.BgElevated to HandsetColors.InkSecondary
    }

    if (LocalAppThemeStyle.current == AppThemeStyle.MATERIAL) {
        val press = {
            sounds?.tap()
            onClick()
        }
        val size = modifier.defaultMinSize(minWidth = 72.dp).height(36.dp)
        val inside = PaddingValues(horizontal = 16.dp)
        val text: @Composable RowScope.() -> Unit = { Text(label, maxLines = 1, softWrap = false) }
        when (variant) {
            ActionPillVariant.PRIMARY_BLUE ->
                Button(onClick = press, shapes = ButtonDefaults.shapes(), enabled = enabled, modifier = size, contentPadding = inside, content = text)
            ActionPillVariant.HERO_TRANSLUCENT -> FilledTonalButton(
                onClick = press,
                shapes = ButtonDefaults.shapes(),
                enabled = enabled,
                modifier = size,
                contentPadding = inside,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = bg, contentColor = textColor),
                content = text,
            )
            else -> FilledTonalButton(onClick = press, shapes = ButtonDefaults.shapes(), enabled = enabled, modifier = size, contentPadding = inside, content = text)
        }
        return
    }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 68.dp, minHeight = 30.dp)
            .liquidPress(enabled)
            .clip(CircleShape)
            .background(bg)
            .glassRim(CircleShape)
            .then(
                if (enabled) {
                    Modifier.clickable(interactionSource = null, indication = null) {
                        sounds?.tap()
                        onClick()
                    }
                } else Modifier,
            )
            .padding(horizontal = 15.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/* ========================================================================== *
 * Expandable In-Window Modal Sheet (84% -> Fullscreen)
 * ========================================================================== */

@Composable
fun IosExpandableSheetOverlay(
    visible: Boolean,
    title: String,
    onDismiss: () -> Unit,
    onExitAnimationFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
    leadingAction: (@Composable BoxScope.(backdrop: Backdrop) -> Unit)? = null,
    content: @Composable (topContentPadding: Dp, bottomContentPadding: Dp) -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    val presentation = remember { Animatable(0f) }
    val expansion = remember { Animatable(0f) }
    val dismissDragPx = remember { Animatable(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(visible) {
        if (visible) {
            settleJob?.cancel()
            dismissDragPx.snapTo(0f)
            presentation.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 360f))
        } else {
            settleJob?.cancel()
            presentation.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
            expansion.snapTo(0f)
            dismissDragPx.snapTo(0f)
            onExitAnimationFinished()
        }
    }

    if (!visible && presentation.value <= 0.001f) return

    BackHandler(enabled = visible) { onDismiss() }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val restTopPx = containerH * 0.14f
        val expandRangePx = restTopPx.coerceAtLeast(1f)
        val dismissThresholdPx = with(density) { 112.dp.toPx() }

        fun applyDelta(dy: Float): Float {
            if (dy == 0f) return 0f
            settleJob?.cancel()
            var consumed = 0f
            if (dy < 0f) {
                var up = -dy
                if (dismissDragPx.value > 0f) {
                    val u = minOf(up, dismissDragPx.value)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        dismissDragPx.snapTo((dismissDragPx.value - u).coerceAtLeast(0f))
                    }
                    up -= u
                    consumed -= u
                }
                if (up > 0f && expansion.value < 1f) {
                    val rem = (1f - expansion.value) * expandRangePx
                    val u = minOf(up, rem)
                    val next = (expansion.value + u / expandRangePx).coerceIn(0f, 1f)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { expansion.snapTo(next) }
                    consumed -= u
                }
            } else {
                var down = dy
                if (expansion.value > 0f) {
                    val cur = expansion.value * expandRangePx
                    val u = minOf(down, cur)
                    val next = (expansion.value - u / expandRangePx).coerceIn(0f, 1f)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { expansion.snapTo(next) }
                    down -= u
                    consumed += u
                }
                if (down > 0f) {
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        dismissDragPx.snapTo(dismissDragPx.value + down * 0.88f)
                    }
                    consumed += down
                }
            }
            return consumed
        }

        fun settle(vy: Float): Boolean {
            if (dismissDragPx.value > dismissThresholdPx || (vy > 1400f && expansion.value <= 0.08f)) {
                onDismiss()
                return true
            }
            if (dismissDragPx.value > 0f) {
                settleJob?.cancel()
                settleJob = scope.launch {
                    launch { dismissDragPx.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 380f)) }
                    launch { expansion.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 380f)) }
                }
                return true
            }
            if (expansion.value in 0.001f..0.999f) {
                val target = if (expansion.value >= 0.40f || vy < -700f) 1f else 0f
                settleJob?.cancel()
                settleJob = scope.launch { expansion.animateTo(target, spring(dampingRatio = 0.86f, stiffness = 360f)) }
                return true
            }
            return false
        }

        val nestedConn = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    val dy = available.y
                    if (dy < 0f && expansion.value < 1f) return Offset(0f, applyDelta(dy))
                    if (dy > 0f && dismissDragPx.value > 0f) return Offset(0f, applyDelta(dy))
                    return Offset.Zero
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput && available.y > 0f) {
                        return Offset(0f, applyDelta(available.y))
                    }
                    return Offset.Zero
                }
                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (settle(available.y)) return available
                    return Velocity.Zero
                }
                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    settle(available.y)
                    return Velocity.Zero
                }
            }
        }

        val sheetTopOffsetPx = (1f - expansion.value) * restTopPx
        val sheetCorner = lerpDp(28.dp, 0.dp, expansion.value)
        val sheetShape = RoundedCornerShape(topStart = sheetCorner, topEnd = sheetCorner)
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val extraStatusPad = lerpDp(0.dp, statusTop, expansion.value)
        val scrimAlpha = (0.58f * presentation.value * (1f - (dismissDragPx.value / (dismissThresholdPx * 2.4f)).coerceIn(0f, 0.65f))).coerceIn(0f, 0.65f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )

        val sheetBackdrop = rememberLayerBackdrop()
        val themeStyle = LocalAppThemeStyle.current
        val useGlass = themeStyle.usesGlassBlur
        val material = themeStyle == AppThemeStyle.MATERIAL
        val sheetBg = if (material) MaterialTheme.colorScheme.surfaceContainerLow else HandsetColors.BgSheet

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = sheetTopOffsetPx + dismissDragPx.value + (1f - presentation.value) * containerH
                }
                .clip(sheetShape)
                .background(sheetBg)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .nestedScroll(nestedConn),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (useGlass) Modifier.layerBackdrop(sheetBackdrop) else Modifier),
            ) {
                content(14.dp + extraStatusPad + 54.dp, navBottom + 28.dp)
            }

            // Sheet header with drag handle & floating close button
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.0f to sheetBg,
                            0.72f to sheetBg.copy(alpha = 0.88f),
                            1.0f to Color.Transparent,
                        ),
                    )
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { applyDelta(it) },
                        onDragStopped = { settle(it) },
                    )
                    .padding(top = 10.dp + extraStatusPad, bottom = 12.dp, start = 16.dp, end = 16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(if (material) HandsetColors.InkSecondary.copy(alpha = 0.4f) else HandsetColors.InkPrimary.copy(alpha = 0.28f)),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (leadingAction != null) {
                        Box(modifier = Modifier.size(38.dp)) {
                            leadingAction(sheetBackdrop)
                        }
                    } else {
                        Spacer(Modifier.size(38.dp))
                    }
                    Text(
                        text = title,
                        color = HandsetColors.InkPrimary,
                        style = if (material) MaterialTheme.typography.titleLarge else LocalTextStyle.current.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                        textAlign = if (material) TextAlign.Start else TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    )
                    IosLiquidGlassCircleButton(
                        onClick = onDismiss,
                        backdrop = sheetBackdrop,
                        size = 38.dp,
                        contentDescription = "Close",
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, tint = HandsetColors.InkPrimary, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}

val MorpheTabIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "MorpheTabIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(7.2f, 3.5f)
            lineTo(16.8f, 3.5f)
            quadTo(20.5f, 3.5f, 20.5f, 7.2f)
            lineTo(20.5f, 16.8f)
            quadTo(20.5f, 20.5f, 16.8f, 20.5f)
            lineTo(7.2f, 20.5f)
            quadTo(3.5f, 20.5f, 3.5f, 16.8f)
            lineTo(3.5f, 7.2f)
            quadTo(3.5f, 3.5f, 7.2f, 3.5f)
            close()
        }
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.1f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(7.5f, 16.4f)
            lineTo(7.5f, 7.8f)
            lineTo(12f, 12.6f)
            lineTo(16.5f, 7.8f)
            lineTo(16.5f, 16.4f)
        }
    }.build()
}
