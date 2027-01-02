package app.handset.store.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

object HandsetColors {
    /** Tint for notifications, the same in both themes. */
    val BrandBlue = Color(0xFF1487FC)

    // Set from the active theme: pure black for Liquid Glass, the Material 3 color roles for Material.
    var BgChassis by mutableStateOf(Color(0xFF000000))
        private set
    var BgSurface by mutableStateOf(Color(0xFF1C1C1E))
        private set
    var BgWell by mutableStateOf(Color(0xFF121214))
        private set
    var BgElevated by mutableStateOf(Color(0xFF2C2C2E))
        private set
    var BorderHairline by mutableStateOf(Color(0x14FFFFFF))
        private set
    var BorderActive by mutableStateOf(Color(0x2EFFFFFF))
        private set
    var InkPrimary by mutableStateOf(Color(0xFFFFFFFF))
        private set
    var InkSecondary by mutableStateOf(Color(0xFF98989D))
        private set
    var InkTelemetry by mutableStateOf(Color(0xFF8A8A90))
        private set
    /** Links, switches and what is selected. Plain ink in the store's own themes, so that [Lime] is the only colour. */
    var Accent by mutableStateOf(Color(0xFFFFFFFF))
        private set

    /** Text and icons drawn on top of the accent. */
    var OnAccent by mutableStateOf(Color(0xFF000000))
        private set

    /** Only for getting an app and for money saved. */
    var Lime by mutableStateOf(Color(0xFFC8F031))
        private set
    var OnLime by mutableStateOf(Color(0xFF121600))
        private set
    val LimeDim: Color get() = Lime.copy(alpha = 0.14f)

    /** Set together with the palette, so the fixed tokens below can follow it. */
    var isLight by mutableStateOf(false)
        private set

    private fun tone(dark: Long, light: Long) = Color(if (isLight) light else dark)

    fun useGlass(light: Boolean) {
        isLight = light
        BgChassis = tone(0xFF000000, 0xFFF2F2F7)
        BgSurface = tone(0xFF1C1C1E, 0xFFFFFFFF)
        BgWell = tone(0xFF121214, 0xFFE9E9EF)
        BgElevated = tone(0xFF2C2C2E, 0xFFE5E5EA)
        BorderHairline = tone(0x14FFFFFF, 0x14000000)
        BorderActive = tone(0x2EFFFFFF, 0x2E000000)
        InkPrimary = tone(0xFFFFFFFF, 0xFF111114)
        InkSecondary = tone(0xFF98989D, 0xFF5F5F66)
        InkTelemetry = tone(0xFF8A8A90, 0xFF6B6B72)
        Accent = InkPrimary
        OnAccent = tone(0xFF000000, 0xFFFFFFFF)
        // The bright one cannot be read on white.
        Lime = tone(0xFFC8F031, 0xFF4B7A0B)
        OnLime = tone(0xFF121600, 0xFFFFFFFF)
    }

    fun useMaterial(scheme: ColorScheme, light: Boolean) {
        isLight = light
        BgChassis = scheme.surface
        BgSurface = scheme.surfaceContainer
        BgWell = scheme.surfaceContainerLow
        BgElevated = scheme.surfaceContainerHighest
        BorderHairline = scheme.outlineVariant
        BorderActive = scheme.outline
        InkPrimary = scheme.onSurface
        InkSecondary = scheme.onSurfaceVariant
        InkTelemetry = scheme.outline
        Accent = scheme.primary
        OnAccent = scheme.onPrimary
        Lime = scheme.primary
        OnLime = scheme.onPrimary
    }

    // Thermal paper receipt palette (used by Receipt sheet and PNG export)
    val PaperStock = Color(0xFFF4F1EA)
    val PaperCrease = Color(0xFFE6E0D3)
    val PaperInk = Color(0xFF171614)
    val PaperInkMuted = Color(0xFF625D54)
    val PaperStamp = Color(0xFFD9381E)

    // Semantic colors
    val SignalOrange: Color get() = Accent
    val SignalOrangeDim: Color get() = Accent.copy(alpha = 0.15f)
    val TrustVerified: Color get() = tone(0xFF30D158, 0xFF1B7F37)
    val TrustVerifiedDim: Color get() = tone(0x1F30D158, 0x1F1B7F37)
    val TrustUnofficial: Color get() = tone(0xFFFF9F0A, 0xFFA85D00)
    val TrustUnofficialDim: Color get() = tone(0x1FFF9F0A, 0x1FA85D00)
    val DangerLocked: Color get() = tone(0xFFFF453A, 0xFFC9251B)
    val DangerLockedDim: Color get() = tone(0x1FFF453A, 0x1FC9251B)
    val CatDeGoogle: Color get() = tone(0xFF64D2FF, 0xFF00719F)
    val CatDeGoogleDim: Color get() = tone(0x1F64D2FF, 0x1F00719F)
    // Behind a white icon, so each row of Profile can be told apart at a glance.
    val TileBlue = Color(0xFF2F6FE4)
    val TileRed = Color(0xFFB23A2B)
    val TileNavy = Color(0xFF3A5378)
    val TileOrange = Color(0xFFD1570F)
    val TileGold = Color(0xFFB07708)
    val TileGreen = Color(0xFF1F8A4C)
    val TileTeal = Color(0xFF0B8390)
    val TileGrey = Color(0xFF6B7280)

    /** The TV & PC button: bright blue, like a screen that is on. */
    val TileScreen = Color(0xFF1463FF)
    val OnTileScreen = Color.White

    /** Bits of paper, when something worked out. */
    val party = listOf(TileGold, TileBlue, TileOrange, TileScreen, TileGreen)
    val OnTile = Color.White

    /** A wide card in one tile colour, a little darker so that small white text stays easy to read. */
    fun wideTile(tile: Color): Color = lerp(tile, Color.Black, 0.18f)

    // Bright cards with dark text, the same in both themes.
    val CardLime = Color(0xFFC8F031)
    val CardCoral = Color(0xFFFF8A65)
    val CardSky = Color(0xFF8CC4FF)
    val CardSand = Color(0xFFE9DCC0)
    val OnCard = Color(0xFF141414)

    // Cards in one bright colour, the same in both themes. One about an app takes the colour of its logo.
    // The others have one that fits what they are about. cardInk says what to write on them with.
    val CardMoney = Color(0xFF1FD86B) // green: money kept
    val CardGive = Color(0xFFE3205B) // pink red: giving something to others
    val CardShare = Color(0xFF1CC4F7) // sky: sending
    val CardClean = Color(0xFFFF7D1F) // orange: clearing things out
    val CardScreen = Color(0xFF1463FF) // the blue of the TV & PC button
    val CardFresh = Color(0xFFFFCC1A) // yellow: new and up to date
    val CardPlain = Color(0xFF17CDB6)

    /** The card colour a pop-up asks for by name. Null is the app's own. */
    fun cardNamed(name: String): Color? = when (name) {
        "money" -> CardMoney
        "give" -> CardGive
        "share" -> CardShare
        "clean" -> CardClean
        "screen" -> CardScreen
        "fresh" -> CardFresh
        "plain" -> CardPlain
        else -> null
    }

    /** One colour, a touch deeper toward the bottom right. */
    fun cardFill(color: Color): Brush = Brush.linearGradient(listOf(color, lerp(color, Color.Black, 0.08f)))

    /** Black or white, whichever is easy to read on [card]. */
    fun cardInk(card: Color): Color = if (card.luminance() > 0.21f) OnCard else OnTile

    /** Behind something small on a card. It moves away from the ink, so that words on it get easier to read. */
    fun cardWell(ink: Color): Color = if (ink == OnTile) Color.Black.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.32f)

    /** A logo's main colour, as bright as it can be with easy words on it. */
    fun brightCard(logo: Color?): Color {
        if (logo == null) return CardPlain
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(logo.toArgb(), hsv)
        return brightCard(hsv[0], hsv[1])
    }

    internal fun brightCard(hue: Float, saturation: Float): Color {
        var value = 0.96f
        while (true) {
            val color = Color.hsv(hue.coerceIn(0f, 360f), saturation.coerceIn(0.72f, 0.88f), value)
            // In between, neither black nor white words are easy to read.
            if (color.luminance() !in 0.165f..0.28f) return color
            value -= 0.02f
        }
    }

    /** The light a card throws on the page around it. */
    fun cardGlow(card: Color): Color = card.copy(alpha = if (isLight) 0.22f else 0.32f)

    val CatCustom: Color get() = tone(0xFFBF5AF2, 0xFF8A3FB8)

    /** Under a screenshot with white text on it, dark in both themes. */
    val SpotlightBase = Color(0xFF141416)

    /** The back of a bottom sheet. */
    val BgSheet: Color get() = tone(0xFF0A0A0C, 0xFFF2F2F7)

    // Floating glass surfaces
    val DockBg: Color get() = tone(0xE01C1C1E, 0xEBFFFFFF)
    val GlassFill: Color get() = tone(0xC4222226, 0xD9FFFFFF)
    val GlassRim: Color get() = tone(0x2FFFFFFF, 0x1F000000)
    val GlassBar: Color get() = tone(0x66121212, 0x99FAFAFA)
    val IconWellBorder: Color get() = tone(0x1AFFFFFF, 0x1A000000)

    val LedgerDivider: Color get() = tone(0x14FFFFFF, 0x14000000)
    val SectionRule: Color get() = tone(0x14FFFFFF, 0x14000000)
    val TrustVerifiedRowTint: Color get() = tone(0x0D30D158, 0x121B7F37)
    val KeyHighlight: Color get() = tone(0x24FFFFFF, 0x14000000)
}

object HandsetDimens {
    val KeyRadius = 22.dp
    val CardRadius = 20.dp
    val WellRadius = 14.dp
    val BadgeRadius = 12.dp
    val DockHeight = 58.dp
    val TopBarHeight = 48.dp
    val ScreenPad = 20.dp
    val CardGap = 14.dp
}
