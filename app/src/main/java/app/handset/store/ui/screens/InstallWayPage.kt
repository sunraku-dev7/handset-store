package app.handset.store.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.handset.store.data.local.INSTALL_ROOT
import app.handset.store.data.local.INSTALL_SHIZUKU
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.engine.AppInstallManager
import app.handset.store.engine.ShizukuBridge
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

internal const val HOW_APPS_INSTALL = "How apps install"

/** The chosen way in a word, for the rows that lead to [InstallWayPage]. */
@Composable
internal fun installWayLabel(state: HandsetUiState): String {
    val context = LocalContext.current
    return when (val way = state.installWay) {
        "" -> "Android asks"
        INSTALL_SHIZUKU -> "Shizuku"
        INSTALL_ROOT -> "Root"
        else -> remember(way, state.installedPackageNames) {
            AppInstallManager.otherInstallers(context).firstOrNull { it.first == way }?.second ?: "Android asks"
        }
    }
}

/** One choice for every install: Android's question, none at all, or another installer app. */
@Composable
internal fun InstallWayPage(
    state: HandsetUiState,
    onInstall: (HandsetAppItem) -> Unit,
    onOpenDetail: (HandsetAppItem) -> Unit,
    onChoose: (String) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val visit by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var setUp by rememberSaveable { mutableStateOf(false) }
    if (setUp) return SkipWaitPage(state, onInstall, onChoose, "Set up Shizuku") { setUp = false }

    val others = remember(visit, state.installedPackageNames) { AppInstallManager.otherInstallers(context) }
    val shizukuReady = remember(visit) { ShizukuBridge.hasPermission() }
    // An installer that was removed leaves Android's own.
    val way = state.installWay.takeIf { it == INSTALL_SHIZUKU || it == INSTALL_ROOT || others.any { app -> app.first == it } }.orEmpty()
    val suggested = state.appsById["installerx-revived"]?.takeIf { others.none { app -> app.first.startsWith("com.rosan.installer") } }

    FullScreenDialog(onClose) {
        DialogHeader(HOW_APPS_INSTALL, onClose)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 8.dp, bottom = 24.dp),
        ) {
            item("ways") {
                IosGroupedCard {
                    Way("Android asks each time", "Works on every phone. Nothing to set up.", way.isEmpty()) { onChoose("") }
                    Way(
                        "No questions, with Shizuku",
                        if (shizukuReady || way == INSTALL_SHIZUKU) "Apps install and update by themselves." else "Apps install and update by themselves. Shizuku is a free app, and we show you how to set it up.",
                        way == INSTALL_SHIZUKU,
                    ) { if (shizukuReady) onChoose(INSTALL_SHIZUKU) else setUp = true }
                    Way("No questions, with root", "Only for a phone you have rooted, which means you unlocked full control of it.", way == INSTALL_ROOT) { onChoose(INSTALL_ROOT) }
                }
                val asleep = way == INSTALL_SHIZUKU && !shizukuReady
                Caption(
                    state.toastMessage ?: when {
                        asleep -> "Shizuku is not running, so Android still asks. Open Shizuku and tap Start. A phone restart stops it."
                        way == INSTALL_SHIZUKU || way == INSTALL_ROOT -> "Android no longer asks before an install, so only get apps you trust."
                        else -> "You can change this any time."
                    },
                )
            }
            if (others.isNotEmpty() || suggested != null) {
                item("others") {
                    PageSection("Another installer app", "Handset downloads the app, and the installer you pick does the rest.")
                    IosGroupedCard {
                        others.forEach { (packageName, name) ->
                            Way(name, "Opens after each download.", way == packageName) { onChoose(packageName) }
                        }
                        if (suggested != null) {
                            IosGroupedNavigationRow(
                                title = "Get InstallerX",
                                valueText = "Free",
                                showDivider = false,
                                onClick = { onOpenDetail(suggested) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Way(title: String, detail: String, chosen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
            Text(detail, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        }
        Icon(
            if (chosen) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (chosen) HandsetColors.Accent else HandsetColors.InkSecondary,
            modifier = Modifier.size(24.dp),
        )
    }
}
