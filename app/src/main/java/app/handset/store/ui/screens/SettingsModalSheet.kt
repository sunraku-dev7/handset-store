package app.handset.store.ui.screens

import app.handset.store.engine.WeekSummary
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import android.os.Build
import app.handset.store.ui.components.ThemePreview
import app.handset.store.ui.components.themeChoices
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.DarkMode
import app.handset.store.data.model.AppAppearance
import app.handset.store.ui.components.IosSegmentedControl
import app.handset.store.ui.theme.SoundStyle
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.glass.LiquidSlider
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Slider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.PhoneAndroid
import app.handset.store.data.local.CartridgeEntity
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.theme.HandsetDimens
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.handset.store.BuildConfig
import app.handset.store.data.model.AbiChoice
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.data.model.CurrencyCatalog
import app.handset.store.data.model.HandsetStrings
import app.handset.store.data.model.LanguageCatalog
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.components.IosExpandableSheetOverlay
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.components.IosLiquidGlassCircleButton
import app.handset.store.ui.components.IosLiquidSwitch
import app.handset.store.ui.components.IosSectionTitle
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalStrings

private enum class SettingsSubRoute {
    MAIN,
    APPEARANCE,
    SOUND,
    INSTALL,
    DATA,
    ABOUT,
    LANGUAGE,
    CURRENCY,
    THEME,
    ABI,
    FEEDS,
    ;

    /** Where Back goes. */
    val parent: SettingsSubRoute
        get() = when (this) {
            LANGUAGE, CURRENCY, THEME -> APPEARANCE
            ABI -> INSTALL
            FEEDS -> DATA
            else -> MAIN
        }

    val depth: Int get() = if (this == MAIN) 0 else 1 + parent.depth
}

private fun themeLabelFor(style: AppThemeStyle, str: HandsetStrings): String = when (style) {
    else -> themeChoices(str).first { it.first == style }.second
}

@Composable
fun SettingsModalSheet(
    visible: Boolean,
    state: HandsetUiState,
    onDismiss: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onSelectCurrency: (String) -> Unit,
    onSelectThemeStyle: (AppThemeStyle) -> Unit,
    onSelectAbiPreference: (AbiChoice) -> Unit,
    onToggleSound: () -> Unit,
    onToggleReducedMotion: () -> Unit,
    onToggleIncludeUnofficial: () -> Unit,
    onCleanApks: () -> Unit,
    onSetVtKey: (String) -> Unit,
    onOpenFeedback: (() -> Unit)? = null,
    onOpenAnnouncements: (() -> Unit)? = null,
    onOpenGuide: (() -> Unit)? = null,
    onOpenInstalls: () -> Unit = {},
    onSetSoundVolume: (Float) -> Unit = {},
    onToggleSoundRespectSilent: () -> Unit = {},
    onToggleSoundScrollTicks: () -> Unit = {},
    onSelectSoundStyle: (SoundStyle) -> Unit = {},
    onSelectAppearance: (AppAppearance) -> Unit = {},
    onRefreshCatalog: () -> Unit = {},
    onOpenQuiz: () -> Unit = {},
    onExportBackupJson: () -> String = { "" },
    onImportBackupJson: (String) -> Unit = {},
    onAddCartridge: (String) -> Unit = {},
    onToggleCartridge: (CartridgeEntity) -> Unit = {},
    onRemoveCartridge: (CartridgeEntity) -> Unit = {},
) {
    val context = LocalContext.current
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                // A backup is a few kilobytes. Stop before a wrong file fills memory.
                input.bufferedReader().readTextUpTo(1_000_000)
            }
        }.getOrNull()
        onImportBackupJson(text.orEmpty())
    }
    var cartridgeUrl by remember { mutableStateOf("") }
    val str = LocalStrings.current
    var subRoute by rememberSaveable(visible) { mutableStateOf(SettingsSubRoute.MAIN) }
    var showVtDialog by remember { mutableStateOf(false) }
    var showLicenses by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = visible && subRoute != SettingsSubRoute.MAIN) {
        subRoute = subRoute.parent
    }

    val title = when (subRoute) {
        SettingsSubRoute.MAIN -> str.settingsTitle
        SettingsSubRoute.APPEARANCE -> str.appearanceLocaleSection
        SettingsSubRoute.SOUND -> str.soundMotionTitle
        SettingsSubRoute.INSTALL -> str.installerSafetySection
        SettingsSubRoute.DATA -> str.backupCatalogTitle
        SettingsSubRoute.ABOUT -> str.helpAboutTitle
        SettingsSubRoute.LANGUAGE -> str.languageLabel
        SettingsSubRoute.CURRENCY -> str.currencyLabel
        SettingsSubRoute.THEME -> str.themeLabel
        SettingsSubRoute.ABI -> str.abiPreferenceLabel
        SettingsSubRoute.FEEDS -> str.mountJsonFeed
    }

    IosExpandableSheetOverlay(
        visible = visible,
        title = title,
        onDismiss = {
            subRoute = SettingsSubRoute.MAIN
            onDismiss()
        },
        leadingAction = if (subRoute != SettingsSubRoute.MAIN) {
            { backdrop ->
                IosLiquidGlassCircleButton(
                    onClick = { subRoute = subRoute.parent },
                    size = 38.dp,
                    contentDescription = str.backLabel,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null,
                        tint = HandsetColors.InkPrimary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        } else null,
    ) { topPad, bottomPad ->
        AnimatedContent(
            targetState = subRoute,
            transitionSpec = {
                val forward = targetState.depth > initialState.depth
                if (forward) {
                    (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
                } else {
                    (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it / 3 } + fadeOut())
                }
            },
            label = "settingsSubRoute",
        ) { route ->
            when (route) {
                SettingsSubRoute.MAIN -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topPad, bottom = bottomPad, start = 16.dp, end = 16.dp),
                    ) {
                        item("page") {
                            IosGroupedCard {
                                IosGroupedNavigationRow(
                                    title = str.appearanceLocaleSection,
                                    icon = Icons.Rounded.Palette,
                                    onClick = { subRoute = SettingsSubRoute.APPEARANCE },
                                )
                                IosGroupedNavigationRow(
                                    title = str.soundMotionTitle,
                                    valueText = if (state.soundEffects) str.onLabel else str.offLabel,
                                    icon = Icons.Rounded.GraphicEq,
                                    onClick = { subRoute = SettingsSubRoute.SOUND },
                                )
                                IosGroupedNavigationRow(
                                    title = str.installerSafetySection,
                                    valueText = null,
                                    icon = Icons.Rounded.Memory,
                                    onClick = { subRoute = SettingsSubRoute.INSTALL },
                                )
                                IosGroupedNavigationRow(
                                    title = str.backupCatalogTitle,
                                    valueText = null,
                                    icon = Icons.Rounded.CloudDownload,
                                    onClick = { subRoute = SettingsSubRoute.DATA },
                                )
                                IosGroupedNavigationRow(
                                    title = str.helpAboutTitle,
                                    valueText = BuildConfig.VERSION_NAME,
                                    icon = Icons.Rounded.ChatBubbleOutline,
                                    showDivider = false,
                                    onClick = { subRoute = SettingsSubRoute.ABOUT },
                                )
                            }
                        }
                    }
                }

                SettingsSubRoute.APPEARANCE -> {
                    val currencyObj = remember(state.currency) { CurrencyCatalog.find(state.currency) }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topPad, bottom = bottomPad, start = 16.dp, end = 16.dp),
                    ) {
                        item("page") {
                            IosGroupedCard {
                                IosGroupedNavigationRow(
                                    title = str.themeLabel,
                                    valueText = themeLabelFor(state.themeStyle, str),
                                    icon = Icons.Rounded.Palette,
                                    onClick = { subRoute = SettingsSubRoute.THEME },
                                )
                                IosGroupedNavigationRow(
                                    title = str.languageLabel,
                                    valueText = LanguageCatalog.displayName(state.languageTag, str.systemDefaultLabel),
                                    icon = Icons.Rounded.Language,
                                    onClick = { subRoute = SettingsSubRoute.LANGUAGE },
                                )
                                IosGroupedNavigationRow(
                                    title = str.currencyLabel,
                                    valueText = "${currencyObj.code} (${currencyObj.symbol})",
                                    icon = Icons.Rounded.CurrencyExchange,
                                    showDivider = false,
                                    onClick = { subRoute = SettingsSubRoute.CURRENCY },
                                )
                            }
                        }
                    }
                }

                SettingsSubRoute.SOUND -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topPad, bottom = bottomPad, start = 16.dp, end = 16.dp),
                    ) {
                        item("styles") {
                            IosGroupedCard {
                                SoundStyle.entries.forEach { style ->
                                    IosGroupedNavigationRow(
                                        title = style.label,
                                        showChevron = false,
                                        showDivider = style != SoundStyle.entries.last(),
                                        // The row shows either a value or a trailing view, so the hint sits beside the tick.
                                        trailing = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(style.detail, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, maxLines = 1)
                                                Spacer(Modifier.width(8.dp))
                                                if (state.soundStyle == style) {
                                                    Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = HandsetColors.Accent)
                                                } else {
                                                    Spacer(Modifier.width(24.dp))
                                                }
                                            }
                                        },
                                        onClick = { onSelectSoundStyle(style) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                        item("page") {
                            IosGroupedCard {
                                IosGroupedNavigationRow(
                                    title = str.uiSounds,
                                    icon = Icons.Rounded.GraphicEq,
                                    showChevron = false,
                                    trailing = {
                                        IosLiquidSwitch(
                                            checked = state.soundEffects,
                                            onCheckedChange = { onToggleSound() },
                                        )
                                    },
                                )
                                if (state.soundEffects) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(str.volumeLabel, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, modifier = Modifier.width(64.dp))
                                        if (state.themeStyle == AppThemeStyle.MATERIAL) {
                                            Slider(
                                                value = state.soundVolume,
                                                onValueChange = onSetSoundVolume,
                                                valueRange = 0f..1f,
                                                modifier = Modifier.weight(1f),
                                            )
                                        } else {
                                            LiquidSlider(
                                                value = state.soundVolume,
                                                onValueChange = onSetSoundVolume,
                                                valueRange = 0f..1f,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                    IosGroupedNavigationRow(
                                        title = str.listScrollTicks,
                                        showChevron = false,
                                        trailing = {
                                            IosLiquidSwitch(checked = state.soundScrollTicks, onCheckedChange = { onToggleSoundScrollTicks() })
                                        },
                                    )
                                    IosGroupedNavigationRow(
                                        title = str.respectSilentDnd,
                                        showChevron = false,
                                        trailing = {
                                            IosLiquidSwitch(checked = state.soundRespectSilent, onCheckedChange = { onToggleSoundRespectSilent() })
                                        },
                                    )
                                }
                                IosGroupedNavigationRow(
                                    title = str.reduceMotion,
                                    icon = Icons.Rounded.Speed,
                                    showChevron = false,
                                    showDivider = false,
                                    trailing = {
                                        IosLiquidSwitch(
                                            checked = state.reducedMotion,
                                            onCheckedChange = { onToggleReducedMotion() },
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                SettingsSubRoute.INSTALL -> {
                    val recommendedAbi = remember { AbiChoice.recommendedForDevice() }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topPad, bottom = bottomPad, start = 16.dp, end = 16.dp),
                    ) {
                        item("page") {
                            IosGroupedCard {
                                IosGroupedNavigationRow(
                                    title = HOW_APPS_INSTALL,
                                    valueText = installWayLabel(state),
                                    icon = Icons.Rounded.InstallMobile,
                                    onClick = onOpenInstalls,
                                )
                                IosGroupedNavigationRow(
                                    title = str.abiPreferenceLabel,
                                    valueText = if (state.abiPreference == AbiChoice.AUTO) {
                                        "Auto (${recommendedAbi.shortLabel})"
                                    } else {
                                        state.abiPreference.shortLabel
                                    },
                                    icon = Icons.Rounded.Memory,
                                    onClick = { subRoute = SettingsSubRoute.ABI },
                                )
                                IosGroupedNavigationRow(
                                    title = str.includeUnofficialSavings,
                                    icon = Icons.Rounded.Security,
                                    showChevron = false,
                                    trailing = {
                                        IosLiquidSwitch(
                                            checked = state.includeUnofficialInTotal,
                                            onCheckedChange = { onToggleIncludeUnofficial() },
                                        )
                                    },
                                )
                                IosGroupedNavigationRow(
                                    title = str.virusTotalApiKey,
                                    valueText = if (state.virusTotalApiKey.isNotBlank()) str.configuredLabel else str.builtInLabel,
                                    icon = Icons.Rounded.Security,
                                    onClick = { showVtDialog = true },
                                )
                                IosGroupedNavigationRow(
                                    title = str.clearDownloadedApks,
                                    valueText = if (state.leftoverApkCount > 0) "${state.leftoverApkCount} APK" else str.cleanLabel,
                                    valueColor = if (state.leftoverApkCount > 0) HandsetColors.Accent else HandsetColors.InkSecondary,
                                    icon = Icons.Rounded.CleaningServices,
                                    onClick = onCleanApks,
                                )
                                var summary by remember { mutableStateOf(WeekSummary.isOn(context)) }
                                IosGroupedNavigationRow(
                                    title = "Sunday summary",
                                    icon = Icons.Rounded.Summarize,
                                    showChevron = false,
                                    showDivider = false,
                                    trailing = {
                                        IosLiquidSwitch(checked = summary, onCheckedChange = { summary = it; WeekSummary.set(context, it) })
                                    },
                                )
                            }
                        }
                    }
                }

                SettingsSubRoute.DATA -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topPad, bottom = bottomPad, start = 16.dp, end = 16.dp),
                    ) {
                        item("page") {
                            IosGroupedCard {
                                IosGroupedNavigationRow(
                                    title = str.exportBackupJson,
                                    icon = Icons.Rounded.UploadFile,
                                    onClick = {
                                        val send = Intent(Intent.ACTION_SEND).apply {
                                            type = "application/json"
                                            putExtra(Intent.EXTRA_TEXT, onExportBackupJson())
                                        }
                                        context.startActivity(Intent.createChooser(send, str.exportBackupJson))
                                    },
                                )
                                IosGroupedNavigationRow(
                                    title = str.restoreBackup,
                                    icon = Icons.Rounded.SettingsBackupRestore,
                                    onClick = { pickBackup.launch(arrayOf("application/*", "text/*")) },
                                )
                                IosGroupedNavigationRow(
                                    title = str.refreshCatalogIndex,
                                    valueText = if (state.isSyncing) str.syncingLabel else null,
                                    icon = Icons.Rounded.CloudDownload,
                                    iconBg = HandsetColors.TrustVerified,
                                    onClick = onRefreshCatalog,
                                )
                                IosGroupedNavigationRow(
                                    title = str.mountJsonFeed,
                                    valueText = if (state.cartridges.isNotEmpty()) "${state.cartridges.size}" else null,
                                    icon = Icons.Rounded.Extension,
                                    iconBg = HandsetColors.CatCustom,
                                    onClick = { subRoute = SettingsSubRoute.FEEDS },
                                )
                                IosGroupedNavigationRow(
                                    title = str.simulatePhoneAudit,
                                    icon = Icons.Rounded.PhoneAndroid,
                                    showDivider = false,
                                    onClick = {
                                        onDismiss()
                                        onOpenQuiz()
                                    },
                                )
                            }
                        }
                    }
                }

                SettingsSubRoute.ABOUT -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topPad, bottom = bottomPad, start = 16.dp, end = 16.dp),
                    ) {
                        item("page") {
                            IosGroupedCard {
                                if (onOpenGuide != null) {
                                    IosGroupedNavigationRow(
                                        title = str.quickGuideLabel,
                                        icon = Icons.Rounded.Search,
                                        onClick = {
                                            onDismiss()
                                            onOpenGuide()
                                        },
                                    )
                                }
                                if (onOpenFeedback != null) {
                                    IosGroupedNavigationRow(
                                        title = str.sendFeedback,
                                        icon = Icons.Rounded.ChatBubbleOutline,
                                        onClick = {
                                            onDismiss()
                                            onOpenFeedback()
                                        },
                                    )
                                }
                                if (onOpenAnnouncements != null) {
                                    IosGroupedNavigationRow(
                                        title = str.announcementsTitle,
                                        icon = Icons.Rounded.Campaign,
                                        onClick = {
                                            onDismiss()
                                            onOpenAnnouncements()
                                        },
                                    )
                                }
                                IosGroupedNavigationRow(
                                    title = str.storeVersionLabel,
                                    valueText = BuildConfig.VERSION_NAME,
                                    showChevron = false,
                                    showDivider = false,
                                )
                            }
                        }
                        item("credits_header") {
                            Spacer(Modifier.height(16.dp))
                            IosSectionTitle(str.creditsTitle)
                        }
                        item("credits") {
                            val uriHandler = LocalUriHandler.current
                            val credits = listOf(
                                Triple("Handset Store license", "GPL-3.0 · sunraku-dev7", "https://github.com/sunraku-dev7/handset-store"),
                                Triple("Liquid Glass & Backdrop", "Kyant (AndroidLiquidGlass, Backdrop) · Apache-2.0", "https://github.com/Kyant0/AndroidLiquidGlass"),
                                Triple("Blur engine", "Chris Banes (Haze) · Apache-2.0", "https://github.com/chrisbanes/haze"),
                                Triple("Shizuku API & icon", "RikkaApps · API MIT, icon Apache-2.0", "https://github.com/RikkaApps/Shizuku"),
                                Triple("Google Play downloads", "Aurora OSS (gplayapi) · GPL-3.0", "https://gitlab.com/AuroraOSS/gplayapi"),
                                Triple("Shizuku app directory", "timschneeb (awesome-shizuku) · CC BY-SA 3.0", "https://github.com/timschneeb/awesome-shizuku"),
                                Triple("Open source app directory", "f3ffo (AndroidFossApps) · GPL-3.0", "https://github.com/f3ffo/AndroidFossApps"),
                                Triple("Debloat safety tiers", "Universal Android Debloater Next Gen (UAD-ng) · GPL-3.0", "https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation"),
                                Triple("Tracker reports", "Exodus Privacy", "https://reports.exodus-privacy.eu.org"),
                                Triple("Patch & build catalog (NullForge)", "nullcpy · GPL-3.0", "https://github.com/nullcpy/nullcpy.github.io"),
                                Triple("Non-root builds (Reseam)", "FiorenMas · GPL-3.0", "https://github.com/FiorenMas/Revanced-And-Revanced-Extended-Non-Root"),
                                Triple("Other upstream app sources", "F-Droid, IzzyOnDroid, Morphe, MicroG-RE", ""),
                                Triple("Bundled fonts", "JetBrains Mono, Plus Jakarta Sans, Space Grotesk · SIL OFL-1.1", ""),
                                Triple("Core libraries", "AndroidX, Jetpack Compose, Room, Ktor, OkHttp, Coil, ZXing · Apache-2.0", ""),
                                Triple("Smaller libraries", "Protobuf (Google) · BSD-3, SLF4J (QOS.ch) · MIT", ""),
                                Triple("Catalog data up to 2.0.3 (retired)", "Orion Store & Orion-Data (RookieEnough) · GPL-3.0", "https://github.com/RookieEnough/Orion-Store"),
                            )
                            IosGroupedCard {
                                IosGroupedNavigationRow(title = "Read the full licenses", onClick = { showLicenses = true })
                                credits.forEachIndexed { idx, (title, detail, url) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (url.isNotBlank()) {
                                                    Modifier.clickable(onClickLabel = "Open in browser") { runCatching { uriHandler.openUri(url) } }
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = title,
                                                style = HandsetType.CardTitle,
                                                color = HandsetColors.InkPrimary,
                                            )
                                            Text(
                                                text = detail,
                                                style = HandsetType.BodySmall,
                                                color = HandsetColors.InkSecondary,
                                            )
                                            if (url.isNotBlank()) {
                                                Text(
                                                    text = url,
                                                    style = HandsetType.BodySmall,
                                                    color = HandsetColors.Accent,
                                                )
                                            }
                                        }
                                        if (url.isNotBlank()) {
                                            Icon(
                                                Icons.AutoMirrored.Rounded.OpenInNew,
                                                contentDescription = null,
                                                tint = HandsetColors.InkSecondary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                    if (idx < credits.lastIndex) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 16.dp)
                                                .height(0.5.dp)
                                                .background(HandsetColors.InkPrimary.copy(alpha = 0.08f)),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSubRoute.LANGUAGE -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topPad, bottom = bottomPad, start = 16.dp, end = 16.dp),
                    ) {
                        item("lang_card") {
                            IosGroupedCard {
                                LanguageCatalog.SUPPORTED.forEachIndexed { idx, opt ->
                                    val selected = opt.tag == state.languageTag
                                    IosGroupedNavigationRow(
                                        title = if (opt.tag.isBlank()) str.systemDefaultLabel else "${opt.nativeName} · ${opt.englishName}",
                                        showChevron = false,
                                        showDivider = idx < LanguageCatalog.SUPPORTED.lastIndex,
                                        onClick = {
                                            onSelectLanguage(opt.tag)
                                            subRoute = SettingsSubRoute.APPEARANCE
                                        },
                                        trailing = {
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = HandsetColors.Accent,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsSubRoute.CURRENCY -> {
                    var currencyFilter by remember { mutableStateOf("") }
                    val orderedBase = remember(state.currency) {
                        CurrencyCatalog.orderedForSelection(state.currency)
                    }
                    val filtered = remember(currencyFilter, orderedBase) {
                        val q = currencyFilter.trim().lowercase()
                        if (q.isEmpty()) orderedBase
                        else orderedBase.filter {
                            it.code.lowercase().contains(q) || it.name.lowercase().contains(q) || it.symbol.lowercase().contains(q)
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topPad, bottom = bottomPad, start = 16.dp, end = 16.dp),
                    ) {
                        item("curr_search") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp)
                                    .height(40.dp)
                                    .clip(CircleShape)
                                    .background(HandsetColors.BgSurface)
                                    .border(0.5.dp, HandsetColors.InkPrimary.copy(alpha = 0.12f), CircleShape)
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = null, tint = HandsetColors.InkSecondary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                BasicTextField(
                                    value = currencyFilter,
                                    onValueChange = { currencyFilter = it },
                                    singleLine = true,
                                    textStyle = HandsetType.BodySmall.copy(fontSize = 15.sp, color = HandsetColors.InkPrimary),
                                    cursorBrush = SolidColor(HandsetColors.Accent),
                                    modifier = Modifier.weight(1f),
                                    decorationBox = { inner ->
                                        Box(contentAlignment = Alignment.CenterStart) {
                                            if (currencyFilter.isEmpty()) {
                                                Text(str.searchCurrenciesHint, color = HandsetColors.InkSecondary, fontSize = 15.sp)
                                            }
                                            inner()
                                        }
                                    },
                                )
                            }
                        }
                        item("curr_card") {
                            IosGroupedCard {
                                filtered.forEachIndexed { idx, opt ->
                                    val selected = opt.code.equals(state.currency, ignoreCase = true)
                                    IosGroupedNavigationRow(
                                        title = "${opt.code} · ${opt.symbol} · ${opt.name}",
                                        showChevron = false,
                                        showDivider = idx < filtered.lastIndex,
                                        onClick = {
                                            onSelectCurrency(opt.code)
                                            subRoute = SettingsSubRoute.APPEARANCE
                                        },
                                        trailing = {
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = HandsetColors.Accent,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsSubRoute.THEME -> {
                    val themeOptions = remember(str) { themeChoices(str) }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topPad, bottom = bottomPad, start = 16.dp, end = 16.dp),
                    ) {
                        item("appearance") {
                            IosSegmentedControl(
                                options = listOf(str.appearanceAuto, str.appearanceLight, str.appearanceDark),
                                selectedIndex = state.appearance.ordinal,
                                onSelect = { onSelectAppearance(AppAppearance.entries[it]) },
                                icons = listOf(Icons.Rounded.BrightnessAuto, Icons.Rounded.LightMode, Icons.Rounded.DarkMode),
                            )
                            Spacer(Modifier.height(16.dp))
                        }
                        item("preview") {
                            ThemePreview(state.themeStyle)
                            Text(
                                themeOptions.first { it.first == state.themeStyle }.third,
                                style = HandsetType.BodySmall,
                                color = HandsetColors.InkSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                            )
                        }
                        item("app_icon") {
                            Text(
                                str.appIconTitle,
                                style = HandsetType.CardTitle,
                                color = HandsetColors.InkPrimary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                            )
                            IosGroupedCard { AppIconPicker(Modifier.padding(vertical = 8.dp)) }
                            Spacer(Modifier.height(16.dp))
                        }
                        item("theme_card") {
                            IosGroupedCard {
                                themeOptions.forEachIndexed { idx, (style, name, desc) ->
                                    val selected = state.themeStyle == style
                                    IosGroupedNavigationRow(
                                        title = name,
                                        showChevron = false,
                                        showDivider = idx < themeOptions.lastIndex,
                                        // Stays on this page, so the preview shows the choice.
                                        onClick = { onSelectThemeStyle(style) },
                                        trailing = {
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = HandsetColors.Accent,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsSubRoute.FEEDS -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topPad, bottom = bottomPad, start = 16.dp, end = 16.dp),
                    ) {
                        item("feed_add") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clip(RoundedCornerShape(HandsetDimens.BadgeRadius))
                                        .background(HandsetColors.BgSurface)
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (cartridgeUrl.isEmpty()) {
                                        Text("https://example.org/store.json", style = HandsetType.BodySmall, color = HandsetColors.InkTelemetry)
                                    }
                                    BasicTextField(
                                        value = cartridgeUrl,
                                        onValueChange = { cartridgeUrl = it },
                                        singleLine = true,
                                        textStyle = HandsetType.MonoData.copy(color = HandsetColors.InkPrimary),
                                        cursorBrush = SolidColor(HandsetColors.Accent),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                IosAppActionPill(
                                    label = str.addLabel,
                                    variant = ActionPillVariant.PRIMARY,
                                    enabled = cartridgeUrl.startsWith("https://"),
                                    onClick = {
                                        if (cartridgeUrl.startsWith("https://")) {
                                            onAddCartridge(cartridgeUrl)
                                            cartridgeUrl = ""
                                        }
                                    },
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                        if (state.cartridges.isNotEmpty()) {
                            item("feed_list") {
                                IosGroupedCard {
                                    state.cartridges.forEachIndexed { index, feed ->
                                        IosGroupedNavigationRow(
                                            title = "${feed.title} (${feed.appCount})",
                                            showChevron = false,
                                            showDivider = index < state.cartridges.lastIndex,
                                            trailing = {
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    IosLiquidSwitch(checked = feed.enabled, onCheckedChange = { onToggleCartridge(feed) })
                                                    IosAppActionPill(label = "✕", variant = ActionPillVariant.MUTED, onClick = { onRemoveCartridge(feed) })
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSubRoute.ABI -> {
                    val recommendedAbi = remember { AbiChoice.recommendedForDevice() }
                    val deviceAbisText = remember { android.os.Build.SUPPORTED_ABIS.joinToString(", ") }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topPad, bottom = bottomPad, start = 16.dp, end = 16.dp),
                    ) {
                        item("abi_device_info") {
                            Text(
                                text = "${str.abiRecommendedBadge}: ${recommendedAbi.label} ($deviceAbisText)",
                                color = HandsetColors.TrustVerified,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                            )
                        }
                        item("abi_card") {
                            IosGroupedCard {
                                AbiChoice.entries.forEachIndexed { idx, abi ->
                                    val selected = state.abiPreference == abi
                                    val isBest = abi == AbiChoice.AUTO || abi == recommendedAbi
                                    IosGroupedNavigationRow(
                                        title = abi.label,
                                        valueText = if (isBest) str.abiRecommendedBadge else null,
                                        valueColor = HandsetColors.TrustVerified,
                                        showChevron = false,
                                        showDivider = idx < AbiChoice.entries.lastIndex,
                                        onClick = {
                                            onSelectAbiPreference(abi)
                                            subRoute = SettingsSubRoute.INSTALL
                                        },
                                        trailing = {
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = HandsetColors.Accent,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLicenses) LicensesPage { showLicenses = false }

    if (showVtDialog) {
        var keyDraft by remember(showVtDialog) { mutableStateOf(state.virusTotalApiKey) }
        HandsetAlertDialog(
            onDismissRequest = { showVtDialog = false },
            containerColor = HandsetColors.BgSurface,
            shape = RoundedCornerShape(22.dp),
            title = { Text(str.virusTotalApiKey, color = HandsetColors.InkPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        str.virusTotalHint,
                        color = HandsetColors.InkSecondary,
                        fontSize = 13.5.sp,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(HandsetColors.BgElevated)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (keyDraft.isEmpty()) {
                            Text(str.pasteVtKeyHint, color = HandsetColors.InkTelemetry, fontSize = 14.sp)
                        }
                        BasicTextField(
                            value = keyDraft,
                            onValueChange = { keyDraft = it },
                            singleLine = true,
                            textStyle = HandsetType.MonoData.copy(color = HandsetColors.InkPrimary),
                            cursorBrush = SolidColor(HandsetColors.Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSetVtKey(keyDraft.trim())
                    showVtDialog = false
                }) {
                    Text(str.saveLabel, color = HandsetColors.Accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showVtDialog = false }) {
                    Text(str.cancelLabel, color = HandsetColors.InkSecondary)
                }
            },
        )
    }
}

private fun java.io.Reader.readTextUpTo(limit: Int): String {
    val buffer = CharArray(8 * 1024)
    val text = StringBuilder()
    while (text.length <= limit) {
        val read = read(buffer)
        if (read < 0) return text.toString()
        text.appendRange(buffer, 0, read)
    }
    error("File is too large")
}
