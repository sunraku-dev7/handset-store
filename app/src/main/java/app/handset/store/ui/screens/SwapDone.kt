package app.handset.store.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.SavingsQuote
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.celebrate
import app.handset.store.ui.components.popIn
import app.handset.store.ui.scanner.QrGenerator
import app.handset.store.ui.scanner.SavingsPicture
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.launch

/** An app that just took the place of another one. */
class SwapDone(
    val name: String,
    /** The app it stands in for, or empty. */
    val original: String,
    val originalHasAds: Boolean,
    val trackers: Int,
    val price: SavingsQuote?,
    /** The person said they pay for [price]. */
    val pays: Boolean,
    val currency: String,
) {
    fun lines(): List<String> = buildList {
        if (price != null) {
            val money = ReceiptEngine.formatMoney(price.amount, currency)
            val cost = if (price.isOneTime) "$money once" else "$money a year"
            add(
                when {
                    pays && !price.isOneTime -> "Once you are happy with it, cancel ${price.service} and keep $cost."
                    else -> "${price.service} costs $cost. This is free."
                },
            )
        }
        if (originalHasAds) add("$original shows ads.")
        if (trackers > 0) add("$original has $trackers tracker${if (trackers == 1) "" else "s"}, small programs that report what you do.")
    }
}

@Composable
fun SwapDoneDialog(done: SwapDone, saved: SavedSoFar?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { open = true }
    HandsetAlertDialog(
        onDismissRequest = onClose,
        icon = { Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = HandsetColors.Lime, modifier = Modifier.celebrate(open).popIn().size(44.dp)) },
        title = {
            Text(
                if (done.original.isEmpty()) "${done.name} is ready" else "${done.name} can replace ${done.original}",
                style = HandsetType.ScreenTitle,
                color = HandsetColors.InkPrimary,
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                done.lines().forEach { Text(it, style = HandsetType.Body, color = HandsetColors.InkPrimary) }
                if (saved != null && saved.worth > 0) {
                    Text("Your free apps now save you ${saved.money} a year.", style = HandsetType.CardTitle, color = HandsetColors.Lime)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done", color = HandsetColors.Accent) } },
        dismissButton = if (saved == null) null else ({
            TextButton(onClick = { scope.launch { runCatching { SavingsPicture.share(context, saved) } } }) { Text("Show a friend", color = HandsetColors.Accent) }
        }),
    )
}

/** A code and a link that open a list of apps on someone else's phone, even one without Handset. */
@Composable
fun FriendPhoneDialog(link: String, onShareList: (() -> Unit)?, onShareLink: () -> Unit, onClose: () -> Unit) {
    val code = remember(link) { QrGenerator.createThermalQrBitmap(link, 480) }
    HandsetAlertDialog(
        onDismissRequest = onClose,
        title = { Text("Set up a friend's phone", style = HandsetType.ScreenTitle, color = HandsetColors.InkPrimary) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    (if (code == null) "Send the link. " else "Let them scan this with their camera, or send the link. ") +
                        "It gets them Handset and these apps.",
                    style = HandsetType.Body,
                    color = HandsetColors.InkSecondary,
                )
                if (code != null) {
                    Image(
                        code.asImageBitmap(),
                        contentDescription = "Code that opens the list of apps",
                        modifier = Modifier.clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.PaperStock).padding(8.dp).size(200.dp),
                    )
                }
                if (onShareList != null) {
                    TextButton(onClick = onShareList, modifier = Modifier.fillMaxWidth()) { Text("Send as a plain list", color = HandsetColors.InkSecondary) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onShareLink) { Text("Send link", color = HandsetColors.Accent) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Close", color = HandsetColors.InkSecondary) } },
    )
}
