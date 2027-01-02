package app.handset.store.ui.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.rounded.BlurCircular
import androidx.compose.material.icons.rounded.Layers
import app.handset.store.ui.components.ThemePreview
import app.handset.store.ui.components.themeChoices
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import app.handset.store.ui.theme.LocalAppThemeStyle
import app.handset.store.ui.components.glass.liquidPress
import androidx.compose.ui.semantics.selected
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.data.model.CurrencyCatalog
import app.handset.store.data.model.LanguageCatalog
import app.handset.store.ui.components.HandsetMotion
import app.handset.store.ui.components.LocalReducedMotion
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalStrings

private const val STEPS = 3

/** First launch: language, currency, then look. Language and theme apply as they are picked. */
@Composable
fun OnboardingScreen(
    languageTag: String,
    currency: String,
    themeStyle: AppThemeStyle,
    onLanguage: (String) -> Unit,
    onTheme: (AppThemeStyle) -> Unit,
    onDone: (language: String, currency: String, theme: AppThemeStyle) -> Unit,
) {
    val str = LocalStrings.current
    val calm = LocalReducedMotion.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var chosenCurrency by rememberSaveable { mutableStateOf(currency) }
    var query by rememberSaveable { mutableStateOf("") }
    BackHandler(enabled = step > 0) { step-- }

    Column(
        Modifier
            .fillMaxSize()
            .background(HandsetColors.BgChassis)
            // Nothing behind this screen should react to touches.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = HandsetDimens.ScreenPad),
    ) {
        Box(Modifier.fillMaxWidth().height(52.dp)) {
            if (step > 0) {
                IconButton(onClick = { step-- }, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = str.backLabel, tint = HandsetColors.Accent)
                }
            }
            Row(
                Modifier.align(Alignment.Center).semantics { contentDescription = "Step ${step + 1} of $STEPS" },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                repeat(STEPS) { index ->
                    Box(
                        Modifier
                            .animateContentSize()
                            .size(width = if (index == step) 22.dp else 8.dp, height = 8.dp)
                            .clip(CircleShape)
                            .background(if (index == step) HandsetColors.Accent else HandsetColors.BgElevated),
                    )
                }
            }
        }

        AnimatedContent(
            targetState = step,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                val side = if (targetState > initialState) 1 else -1
                (slideInHorizontally(HandsetMotion.defaultSpatial(calm)) { side * it / 4 } + fadeIn(HandsetMotion.fastEffects(calm))) togetherWith
                    (slideOutHorizontally(HandsetMotion.defaultSpatial(calm)) { -side * it / 4 } + fadeOut(HandsetMotion.fastEffects(calm)))
            },
            label = "setupStep",
        ) { page ->
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item("head") {
                    when (page) {
                        0 -> Header(Icons.Rounded.Language, str.welcomeTitle, str.welcomeSubtitle)
                        1 -> Header(Icons.Rounded.CurrencyExchange, str.currencyLabel, "Used to show how much you save.")
                        else -> Header(Icons.Rounded.Palette, str.themeLabel, "You can change this later in Settings.")
                    }
                }
                when (page) {
                    0 -> items(LanguageCatalog.SUPPORTED, key = { "lang:" + it.tag }) { language ->
                        Choice(
                            title = if (language.tag.isBlank()) str.systemDefaultLabel else language.nativeName,
                            detail = if (language.tag.isBlank()) "" else language.englishName,
                            selected = language.tag == languageTag,
                        ) { onLanguage(language.tag) }
                    }
                    1 -> {
                        item("search") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(CircleShape)
                                    .background(HandsetColors.BgSurface)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = null, tint = HandsetColors.InkSecondary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                BasicTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    singleLine = true,
                                    textStyle = HandsetType.Body.copy(color = HandsetColors.InkPrimary),
                                    cursorBrush = SolidColor(HandsetColors.Accent),
                                    modifier = Modifier.weight(1f),
                                    decorationBox = { field ->
                                        Box {
                                            if (query.isEmpty()) Text(str.searchCurrenciesHint, style = HandsetType.Body, color = HandsetColors.InkSecondary)
                                            field()
                                        }
                                    },
                                )
                            }
                        }
                        val q = query.trim()
                        val shown = CurrencyCatalog.orderedForSelection(currency).filter {
                            q.isEmpty() || it.code.contains(q, true) || it.name.contains(q, true) || it.country.contains(q, true)
                        }
                        items(shown, key = { "cur:" + it.code }) { option ->
                            Choice(
                                title = "${option.code}  ${option.symbol.trim()}",
                                detail = option.name,
                                selected = option.code == chosenCurrency,
                            ) { chosenCurrency = option.code }
                        }
                    }
                    else -> {
                        item("preview") { ThemePreview(themeStyle, Modifier.padding(bottom = 8.dp)) }
                        items(themeChoices(str), key = { it.first.id }) { (style, name, description) ->
                            val icon = when (style) {
                                AppThemeStyle.LIQUID_GLASS -> Icons.Rounded.BlurOn
                                AppThemeStyle.FROSTED -> Icons.Rounded.BlurCircular
                                AppThemeStyle.OPAQUE -> Icons.Rounded.Layers
                                AppThemeStyle.MATERIAL -> Icons.Rounded.Widgets
                            }
                            Choice(title = name, detail = description, selected = style == themeStyle, icon = icon) { onTheme(style) }
                        }
                    }
                }
            }
        }

        Button(
            onClick = { if (step < STEPS - 1) step++ else onDone(languageTag, chosenCurrency, themeStyle) },
            colors = ButtonDefaults.buttonColors(containerColor = HandsetColors.Accent, contentColor = HandsetColors.OnAccent),
            shape = RoundedCornerShape(HandsetDimens.CardRadius),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp)
                .height(54.dp)
                .liquidPress(themeStyle != AppThemeStyle.MATERIAL),
        ) {
            Text(str.continueLabel, style = HandsetType.CardTitle)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Header(icon: ImageVector, title: String, subtitle: String, tile: Color? = null) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val calm = LocalReducedMotion.current
        val pop = remember { Animatable(if (calm) 1f else 0.4f) }
        LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 300f)) }
        val material = LocalAppThemeStyle.current == AppThemeStyle.MATERIAL
        val turn = if (material && !calm) {
            rememberInfiniteTransition(label = "badge").animateFloat(0f, 360f, infiniteRepeatable(tween(12000, easing = LinearEasing)), label = "turn")
        } else {
            null
        }
        val badge = if (material) MaterialShapes.Cookie12Sided.toShape() else RoundedCornerShape(HandsetDimens.CardRadius)
        Box(
            Modifier.size(88.dp).graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationZ = turn?.value ?: 0f }
                    .clip(badge)
                    .background(tile ?: HandsetColors.Accent),
            )
            Icon(icon, contentDescription = null, tint = if (tile != null) HandsetColors.OnCard else HandsetColors.OnAccent, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(title, style = HandsetType.ScreenTitle, color = HandsetColors.InkPrimary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = HandsetType.Body, color = HandsetColors.InkSecondary, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Choice(title: String, detail: String, selected: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(HandsetDimens.WellRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(HandsetColors.BgSurface)
            .border(1.5.dp, if (selected) HandsetColors.Accent else HandsetColors.BgSurface, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = HandsetColors.Accent, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
            if (detail.isNotBlank()) Text(detail, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        }
        if (selected) Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = HandsetColors.Accent)
    }
}
