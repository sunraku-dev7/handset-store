package app.handset.store.ui.theme

import android.os.Build
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.handset.store.data.model.AppAppearance
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.data.model.HandsetStrings
import app.handset.store.data.model.LanguageCatalog
import app.handset.store.ui.components.SinkIndication

val LocalStrings = staticCompositionLocalOf { HandsetStrings() }
val LocalAppThemeStyle = staticCompositionLocalOf { AppThemeStyle.LIQUID_GLASS }

private fun glassScheme(light: Boolean) = (if (light) lightColorScheme() else darkColorScheme()).copy(
    primary = HandsetColors.SignalOrange,
    onPrimary = HandsetColors.OnAccent,
    primaryContainer = HandsetColors.SignalOrangeDim,
    onPrimaryContainer = HandsetColors.SignalOrange,
    secondary = HandsetColors.TrustVerified,
    onSecondary = HandsetColors.BgChassis,
    // Tonal buttons and chips: neutral, not the green that means verified.
    secondaryContainer = HandsetColors.BgElevated,
    onSecondaryContainer = HandsetColors.InkPrimary,
    tertiary = HandsetColors.TrustUnofficial,
    onTertiary = HandsetColors.BgChassis,
    tertiaryContainer = HandsetColors.TrustUnofficialDim,
    onTertiaryContainer = HandsetColors.TrustUnofficial,
    background = HandsetColors.BgChassis,
    onBackground = HandsetColors.InkPrimary,
    surface = HandsetColors.BgChassis,
    onSurface = HandsetColors.InkPrimary,
    surfaceContainerLowest = HandsetColors.BgWell,
    surfaceContainerLow = HandsetColors.BgChassis,
    surfaceContainer = HandsetColors.BgSurface,
    surfaceContainerHigh = HandsetColors.BgElevated,
    surfaceContainerHighest = HandsetColors.BgElevated,
    surfaceVariant = HandsetColors.BgElevated,
    onSurfaceVariant = HandsetColors.InkSecondary,
    outline = HandsetColors.BorderActive,
    outlineVariant = HandsetColors.BorderHairline,
    error = HandsetColors.DangerLocked,
    onError = HandsetColors.InkPrimary,
    errorContainer = HandsetColors.DangerLockedDim,
    onErrorContainer = HandsetColors.DangerLocked,
)

private val MaterialDarkScheme = darkColorScheme(
    primary = Color(0xFF7CACF8),
    onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF0842A0),
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFF6DD58C),
    onSecondary = Color(0xFF0A3818),
    // The navigation bar pill uses this: blue, to match the tabs.
    secondaryContainer = Color(0xFF0842A0),
    onSecondaryContainer = Color(0xFFD3E3FD),
    tertiary = Color(0xFFFFB951),
    onTertiary = Color(0xFF452B00),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE2E2E9),
    surfaceContainerLowest = Color(0xFF0C0E13),
    surfaceContainerLow = Color(0xFF191C22),
    surfaceContainer = Color(0xFF1E2027),
    surfaceContainerHigh = Color(0xFF282A31),
    surfaceContainerHighest = Color(0xFF33353C),
    surfaceVariant = Color(0xFF44474F),
    onSurfaceVariant = Color(0xFFC4C6D0),
    outline = Color(0xFF8E9099),
    outlineVariant = Color(0xFF44474F),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

private val HardwareShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val HardwareTypography = Typography(
    displayLarge = HandsetType.HeroTotal,
    headlineMedium = HandsetType.ScreenTitle,
    headlineSmall = HandsetType.CardTitle,
    titleLarge = HandsetType.CardTitle,
    titleMedium = HandsetType.CardTitle.copy(fontSize = 15.5.sp, lineHeight = 20.sp),
    titleSmall = HandsetType.Body.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = HandsetType.Body,
    bodyMedium = HandsetType.BodySmall,
    bodySmall = HandsetType.MonoData,
    labelLarge = HandsetType.Telemetry,
    labelMedium = HandsetType.MonoData,
    labelSmall = HandsetType.Telemetry.copy(fontSize = 9.5.sp),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val StillMotion = object : MotionScheme {
    // Material asks for six kinds of movement. With animations off, each one is already at its end.
    private fun <T> atOnce(): FiniteAnimationSpec<T> = snap()

    override fun <T> fastEffectsSpec() = atOnce<T>()
    override fun <T> defaultEffectsSpec() = atOnce<T>()
    override fun <T> slowEffectsSpec() = atOnce<T>()
    override fun <T> fastSpatialSpec() = atOnce<T>()
    override fun <T> defaultSpatialSpec() = atOnce<T>()
    override fun <T> slowSpatialSpec() = atOnce<T>()
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HandsetTheme(
    reducedMotion: Boolean = false,
    languageTag: String = "",
    themeStyle: AppThemeStyle = AppThemeStyle.LIQUID_GLASS,
    appearance: AppAppearance = AppAppearance.DARK,
    content: @Composable () -> Unit,
) {
    val motion = remember(reducedMotion) {
        if (reducedMotion) StillMotion else MotionScheme.expressive()
    }
    val strings = remember(languageTag) { LanguageCatalog.stringsFor(languageTag) }
    val dir = remember(languageTag) {
        if (LanguageCatalog.isRtl(languageTag)) LayoutDirection.Rtl else LayoutDirection.Ltr
    }
    val material = themeStyle == AppThemeStyle.MATERIAL
    val context = LocalContext.current
    val light = when (appearance) {
        AppAppearance.SYSTEM -> !isSystemInDarkTheme()
        AppAppearance.LIGHT -> true
        AppAppearance.DARK -> false
    }
    val scheme = remember(material, light, context) {
        when {
            !material -> {
                HandsetColors.useGlass(light)
                glassScheme(light)
            }
            // Material 3 dynamic color: the palette comes from the wallpaper on Android 12 and up.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (light) dynamicLightColorScheme(context) else dynamicDarkColorScheme(context)
            else -> if (light) lightColorScheme() else MaterialDarkScheme
        }
    }
    if (material) HandsetColors.useMaterial(scheme, light) else HandsetColors.useGlass(light)
    LocalActivity.current?.window?.let { SystemBarIcons(it, light) }
    CompositionLocalProvider(
        LocalStrings provides strings,
        LocalLayoutDirection provides dir,
        LocalAppThemeStyle provides themeStyle,
    ) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = motion,
            shapes = if (material) Shapes() else HardwareShapes,
            typography = if (material) Typography() else HardwareTypography,
            // Material has its own ripple. The glass look sinks under the finger.
            content = if (material) content else ({ CompositionLocalProvider(LocalIndication provides SinkIndication, content = content) }),
        )
    }
}

/** Dark status and navigation icons on a light background, light ones on dark. */
@Composable
fun SystemBarIcons(window: Window, light: Boolean = HandsetColors.isLight) {
    SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}
