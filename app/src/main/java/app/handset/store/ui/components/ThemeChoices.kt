package app.handset.store.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.data.model.HandsetStrings
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

/** Every look the app offers, with its name and one line about it. */
fun themeChoices(str: HandsetStrings): List<Triple<AppThemeStyle, String, String>> = AppThemeStyle.entries.map {
    when (it) {
        AppThemeStyle.LIQUID_GLASS -> Triple(it, str.themeLiquidGlass, str.themeLiquidGlassDesc)
        AppThemeStyle.FROSTED -> Triple(it, "Frosted glass", "Soft blur, easier on the phone")
        AppThemeStyle.OPAQUE -> Triple(it, "Opaque glass", "Solid bars, best for older phones")
        AppThemeStyle.MATERIAL -> Triple(it, str.themeMaterial, str.themeMaterialDesc)
    }
}

/** A small picture of the tab bar in [style], over something colourful enough to show the difference. */
@Composable
fun ThemePreview(style: AppThemeStyle, modifier: Modifier = Modifier) {
    val backdrop = rememberLayerBackdrop()
    Box(modifier.fillMaxWidth().height(148.dp).clip(RoundedCornerShape(HandsetDimens.CardRadius))) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(HandsetColors.BgSurface)) {
            Box(Modifier.offset(24.dp, 70.dp).size(72.dp).clip(CircleShape).background(HandsetColors.AccentBlue))
            Box(Modifier.offset(150.dp, 40.dp).size(96.dp).clip(CircleShape).background(HandsetColors.TrustUnofficial))
            Box(Modifier.offset(260.dp, 92.dp).size(60.dp).clip(CircleShape).background(HandsetColors.TrustVerified))
            Column(Modifier.padding(16.dp)) {
                Text("Preview", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                Text("The quick brown fox jumps over the lazy dog", style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
            }
        }
        val shape = if (style.isGlass) CircleShape else RoundedCornerShape(8.dp)
        val solid = HandsetColors.BgElevated
        val tint = HandsetColors.GlassBar
        val surface = if (style.usesGlassBlur) {
            Modifier.drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    vibrancy()
                    blur(if (style.usesLens) 3.dp.toPx() else 16.dp.toPx())
                    if (style.usesLens) lens(16.dp.toPx(), 24.dp.toPx(), chromaticAberration = true)
                },
                onDrawSurface = { drawRect(tint) },
            )
        } else {
            Modifier.clip(shape).background(solid)
        }
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(12.dp)
                .fillMaxWidth()
                .height(52.dp)
                .then(surface)
                .then(if (style.isGlass) Modifier.border(0.75.dp, Color.White.copy(alpha = 0.22f), shape) else Modifier),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Home, contentDescription = null, tint = HandsetColors.AccentBlue)
            Icon(Icons.Rounded.Storefront, contentDescription = null, tint = HandsetColors.InkPrimary)
            Icon(Icons.Rounded.Person, contentDescription = null, tint = HandsetColors.InkPrimary)
        }
    }
}
