package app.handset.store.ui.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.handset.store.data.local.INSTALL_ROOT
import app.handset.store.data.local.INSTALL_SHIZUKU
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.engine.AppInstallManager
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.ShizukuBridge
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosSectionTitle
import app.handset.store.ui.components.WideButton
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

/** What is left to do before apps install through Shizuku. */
internal enum class WaitStep { GET, START, ALLOW, DONE }

internal fun waitStep(installed: Boolean, running: Boolean, on: Boolean): WaitStep = when {
    on -> WaitStep.DONE
    running -> WaitStep.ALLOW
    installed -> WaitStep.START
    else -> WaitStep.GET
}

/** First in Profile until it is set up. */
@Composable
internal fun SkipWaitCard(onClick: () -> Unit) {
    val ink = HandsetColors.cardInk(HandsetColors.CardGive)
    IosSectionTitle("Emergency")
    IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(HandsetColors.cardFill(HandsetColors.CardGive))
                .clickable(onClick = onClick)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(HandsetColors.cardWell(ink)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.HourglassTop, contentDescription = null, tint = ink, modifier = Modifier.size(26.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Skip the 24-hour wait", style = HandsetType.CardTitle, color = ink)
                Text("Apps install without a question each time, and without the day Android can make you wait.", style = HandsetType.BodySmall, color = ink)
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = ink)
        }
    }
    Spacer(Modifier.height(16.dp))
}

/** Three steps to installs through Shizuku, one button for the next of them. */
@Composable
internal fun SkipWaitPage(
    state: HandsetUiState,
    onInstall: (HandsetAppItem) -> Unit,
    onChoose: (String) -> Unit,
    title: String = "Skip the 24-hour wait",
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val shizuku = state.appsById["shizuku"]
    val packageName = shizuku?.packageName ?: "moe.shizuku.privileged.api"
    var running by remember { mutableStateOf(ShizukuBridge.isAvailable()) }
    // It is started in its own app, so look again on the way back.
    LifecycleResumeEffect(state.installedPackageNames) {
        running = ShizukuBridge.isAvailable()
        onPauseOrDispose {}
    }
    val step = waitStep(packageName in state.installedPackageNames, running, state.useShizuku || state.useRoot)
    val progress = shizuku?.let { state.downloadStates[it.id] }
    val busy = progress != null && (progress.isActiveDownload || progress is AppInstallProgress.Installing)

    FullScreenDialog(onClose) {
        DialogHeader(title, onClose)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item("why") {
                Note(
                    "Android is starting to check who made an app before it installs. If Google does not know the maker, you wait one day. " +
                        "It began in Brazil, Indonesia, Singapore and Thailand, and more countries follow in 2027.",
                )
            }
            item("steps") {
                IosGroupedCard {
                    Step(1, step, "Get Shizuku", "A free app that lets other apps install for you.")
                    Step(
                        2, step, "Start it",
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            "Open Shizuku, choose Wireless debugging and do what it shows. You need Wi-Fi for this."
                        } else {
                            "On your version of Android, Shizuku needs a computer and a cable to start. It shows you how."
                        },
                    )
                    Step(3, step, "Say yes to Handset", "Android asks if Handset may use Shizuku. Tap Allow.")
                }
            }
            item("next") {
                when (step) {
                    WaitStep.GET -> WideButton(
                        if (busy) "Getting Shizuku…" else "Get Shizuku",
                        onClick = { shizuku?.let(onInstall) },
                        enabled = shizuku != null && !busy,
                    )
                    WaitStep.START -> WideButton("Open Shizuku", onClick = { AppInstallManager.openApp(context, packageName) })
                    WaitStep.ALLOW -> WideButton("Allow Handset", onClick = { onChoose(INSTALL_SHIZUKU) })
                    WaitStep.DONE -> WideButton("Done", onClick = onClose)
                }
            }
            state.toastMessage?.let { said -> item("said") { Note(said) } }
            item("know") {
                Note(
                    if (step == WaitStep.DONE) {
                        "All set. Apps from Handset now install without Android's question. You can change this in Profile, under How apps install." +
                            if (state.useShizuku) " After you restart your phone, open Shizuku and tap Start again." else ""
                    } else {
                        "Google says apps installed the way developers do it have no wait, and Shizuku installs that way. " +
                            "Android then stops asking before each install, so only get apps you trust. Play Protect stays on."
                    },
                )
            }
            if (step != WaitStep.DONE) {
                item("root") {
                    IosGroupedCard {
                        Column(Modifier.fillMaxWidth().clickable { onChoose(INSTALL_ROOT) }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("My phone is rooted", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                            Text("Root means you unlocked full control of your phone. If so, tap here and skip the steps above.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, modifier = Modifier.padding(horizontal = 4.dp))

@Composable
private fun Step(number: Int, now: WaitStep, title: String, detail: String) {
    val done = now.ordinal >= number
    val next = now.ordinal == number - 1
    Row(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { stateDescription = if (done) "Done" else if (next) "Next" else "Later" }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val (fill, ink) = when {
            done -> HandsetColors.TileGreen to HandsetColors.OnTile
            next -> HandsetColors.Accent to HandsetColors.OnAccent
            else -> HandsetColors.BgElevated to HandsetColors.InkSecondary
        }
        Box(Modifier.size(32.dp).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
            if (done) Icon(Icons.Rounded.Check, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
            else Text("$number", style = HandsetType.CardTitle, color = ink)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = HandsetType.CardTitle, color = if (done || next) HandsetColors.InkPrimary else HandsetColors.InkSecondary)
            Text(detail, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        }
    }
}
