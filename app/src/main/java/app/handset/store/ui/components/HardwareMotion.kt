package app.handset.store.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.ui.components.glass.liquidPress
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetSoundEvent
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalAppThemeStyle
import app.handset.store.ui.theme.LocalHandsetSounds

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransition = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalNavAnimatedScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }
val LocalReducedMotion = compositionLocalOf { false }
val LocalOpenDetailKey = compositionLocalOf<String?> { null }

/**
 * Spring specs tuned for 120Hz screens.
 */
object HandsetMotion {
    fun <T> fastSpatial(calm: Boolean = false): FiniteAnimationSpec<T> =
        if (calm) snap() else spring(dampingRatio = 0.74f, stiffness = 1200f)

    fun <T> defaultSpatial(calm: Boolean = false): FiniteAnimationSpec<T> =
        if (calm) snap() else spring(dampingRatio = 0.84f, stiffness = 420f)

    fun <T> slowSpatial(calm: Boolean = false): FiniteAnimationSpec<T> =
        if (calm) snap() else spring(dampingRatio = 0.86f, stiffness = 310f)

    fun <T> fastEffects(calm: Boolean = false): FiniteAnimationSpec<T> =
        if (calm) snap() else spring(dampingRatio = 1.0f, stiffness = 1100f)

    @OptIn(ExperimentalSharedTransitionApi::class)
    val SharedBoundsTransform = BoundsTransform { _, _ ->
        spring(dampingRatio = 0.84f, stiffness = 460f)
    }
}

/**
 * Shared element modifier for hero app icon transitions between a list/carousel and Detail,
 * hiding the source icon while the detail screen is open.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedAppIcon(
    key: String?,
    isTarget: Boolean = false,
): Modifier {
    val scope = LocalSharedTransition.current ?: return this
    if (key.isNullOrBlank() || LocalReducedMotion.current) return this
    val activeDetailKey = LocalOpenDetailKey.current
    val visible = if (isTarget) activeDetailKey == key else activeDetailKey != key
    return with(scope) {
        this@sharedAppIcon.sharedElementWithCallerManagedVisibility(
            sharedContentState = rememberSharedContentState(key = key),
            visible = visible,
            boundsTransform = HandsetMotion.SharedBoundsTransform,
        )
    }
}

/**
 * Smooth spring overlay host that animates both entry and exit even for nullable state objects.
 */
@Composable
fun <T> AnimatedOverlay(
    value: T?,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    val calm = LocalReducedMotion.current
    var retained by remember { mutableStateOf(value) }
    if (value != null) retained = value
    AnimatedVisibility(
        visible = value != null,
        modifier = modifier,
        enter = fadeIn(HandsetMotion.fastEffects(calm)) +
            slideInVertically(HandsetMotion.fastSpatial(calm)) { it / 8 } +
            scaleIn(HandsetMotion.fastSpatial(calm), initialScale = 0.94f),
        exit = fadeOut(HandsetMotion.fastEffects(calm)) +
            slideOutVertically(HandsetMotion.fastSpatial(calm)) { it / 8 } +
            scaleOut(HandsetMotion.fastSpatial(calm), targetScale = 0.94f),
    ) {
        retained?.let { content(it) }
    }
}

/**
 * Glides into place each time it comes on screen: up from below, down from above when scrolling back,
 * and from the side in a row that scrolls sideways. It can be read and tapped from the first frame.
 * What is lower on the page comes from further away, so a page fans out without anything waiting its turn.
 */
@Composable
fun Modifier.reveal(): Modifier {
    if (LocalReducedMotion.current) return this
    val shown = remember { Animatable(0f) }
    // Known once it is placed. A list prepares its next rows before they can be seen.
    var from by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(from != null) {
        if (from != null) shown.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 650f))
    }
    return onPlaced { here ->
        if (from != null) return@onPlaced
        val list = here.parentLayoutCoordinates
        val sideways = list != null && here.size.width < list.size.width * 0.7f && here.size.height > list.size.height * 0.6f
        val down = here.positionInRoot().y / here.findRootCoordinates().size.height.coerceAtLeast(1)
        from = when {
            sideways -> Offset(48f, 0f)
            here.positionInParent().y < 0f -> Offset(0f, -48f)
            else -> Offset(0f, 16f + 56f * down.coerceIn(0f, 1f))
        }
    }.graphicsLayer {
        val left = 1f - shown.value
        alpha = (0.5f + shown.value).coerceIn(0f, 1f)
        scaleX = 1f - 0.08f * left
        scaleY = scaleX
        translationX = (from?.x ?: 0f).dp.toPx() * left
        translationY = (from?.y ?: 0f).dp.toPx() * left
    }
}

enum class HardwareKeyTone {
    PRIMARY_ORANGE,
    DARK_ACTIVE,
    MUTED,
    DONE_GREEN,
    DANGER,
}

/**
 * Rounded capsule action button.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HardwareKeyButton(
    label: String,
    tone: HardwareKeyTone,
    modifier: Modifier = Modifier,
    minHeight: Dp = 32.dp,
    horizontalPad: Dp = 14.dp,
    verticalPad: Dp = 6.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    if (LocalAppThemeStyle.current == AppThemeStyle.MATERIAL) {
        val clickSounds = LocalHandsetSounds.current
        val press = {
            clickSounds?.play(HandsetSoundEvent.TAP)
            onClick()
        }
        val text: @Composable RowScope.() -> Unit = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        val size = modifier.defaultMinSize(minHeight = maxOf(minHeight, 40.dp))
        if (tone == HardwareKeyTone.PRIMARY_ORANGE) {
            Button(onClick = press, shapes = ButtonDefaults.shapes(), enabled = enabled, modifier = size, content = text)
        } else {
            val scheme = MaterialTheme.colorScheme
            FilledTonalButton(
                onClick = press,
                shapes = ButtonDefaults.shapes(),
                enabled = enabled,
                modifier = size,
                colors = if (tone == HardwareKeyTone.DANGER) {
                    ButtonDefaults.filledTonalButtonColors(containerColor = scheme.errorContainer, contentColor = scheme.onErrorContainer)
                } else {
                    ButtonDefaults.filledTonalButtonColors()
                },
                content = text,
            )
        }
        return
    }
    val sounds = LocalHandsetSounds.current
    val calm = LocalReducedMotion.current
    val shape = CircleShape
    val (bg, border, textColor) = when (tone) {
        HardwareKeyTone.PRIMARY_ORANGE -> Triple(
            if (enabled) HandsetColors.SignalOrange else HandsetColors.BgElevated,
            Color.White.copy(alpha = if (enabled) 0.22f else 0.06f),
            if (enabled) HandsetColors.OnAccent else HandsetColors.InkTelemetry,
        )
        HardwareKeyTone.DARK_ACTIVE -> Triple(
            HandsetColors.BgElevated,
            Color.White.copy(alpha = 0.14f),
            HandsetColors.SignalOrange,
        )
        HardwareKeyTone.MUTED -> Triple(
            HandsetColors.BgElevated.copy(alpha = 0.88f),
            HandsetColors.BorderHairline,
            HandsetColors.InkPrimary,
        )
        HardwareKeyTone.DONE_GREEN -> Triple(
            HandsetColors.TrustVerifiedDim,
            HandsetColors.TrustVerified.copy(alpha = 0.34f),
            HandsetColors.TrustVerified,
        )
        HardwareKeyTone.DANGER -> Triple(
            HandsetColors.DangerLockedDim,
            HandsetColors.DangerLocked.copy(alpha = 0.45f),
            HandsetColors.DangerLocked,
        )
    }

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .liquidPress(enabled)
            .clip(shape)
            .background(bg)
            .border(0.5.dp, border, shape)
            .then(
                if (enabled) {
                    Modifier.clickable(interactionSource = null, indication = null) {
                        sounds?.play(HandsetSoundEvent.TAP)
                        onClick()
                    }
                } else Modifier,
            )
            .padding(horizontal = horizontalPad, vertical = verticalPad),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = HandsetType.Telemetry.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.1.sp,
            ),
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Clean gallery-style section header.
 */
@Composable
fun HardwareSectionHeader(
    title: String,
    count: Int? = null,
    active: Boolean = true,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val normalized = remember(title) {
            title.trim()
                .lowercase()
                .split(' ')
                .filter { it.isNotBlank() }
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        }
        Text(
            text = normalized,
            style = HandsetType.CardTitle.copy(
                fontSize = 22.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
            ),
            color = HandsetColors.InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        } else if (count != null && count > 0 && active) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = "$count",
                style = HandsetType.BodySmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = HandsetColors.InkSecondary,
                maxLines = 1,
            )
        }
    }
}

/**
 * Inset hairline separator matching iOS grouped list cards.
 */
@Composable
fun LedgerHairline(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(HandsetColors.LedgerDivider),
    )
}

/** The row or card gives a little under the finger and springs back. Pass the same source to its clickable. */
@Composable
fun Modifier.pressSink(source: InteractionSource, down: Float = 0.96f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !LocalReducedMotion.current) down else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 500f),
        label = "pressSink",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
