package app.handset.store.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.repo.Credit
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.WideButton
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

const val HALL_OF_CREDITS = "Hall of credits"

/** People whose idea is in the app now. Someone who left no name is shown by their phone. */
@Composable
internal fun HallOfCreditsPage(onJoin: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    // The list comes with each version of the app.
    val people = remember {
        context.assets.open("credits.json").use { HttpClientProvider.json.decodeFromString<List<Credit>>(it.readBytes().decodeToString()) }
    }
    FullScreenDialog(onClose) {
        DialogHeader(HALL_OF_CREDITS, onClose)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("intro") {
                Text(
                    "Ideas you sent us that are in Handset now.",
                    style = HandsetType.Body,
                    color = HandsetColors.InkSecondary,
                    modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                )
            }
            items(people) { CreditCard(it) }
        }
        Column(Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton("Join the hall of credits", onClick = onJoin)
            Text(
                "Tell us an idea. When we use it, your name goes here.",
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CreditCard(person: Credit) {
    val named = person.name.isNotBlank()
    IosGroupedCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(if (named) HandsetColors.Accent else HandsetColors.BgElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    if (named) {
                        Text(person.name.take(1).uppercase(), style = HandsetType.CardTitle, color = HandsetColors.OnAccent)
                    } else {
                        Icon(Icons.Rounded.Smartphone, contentDescription = null, tint = HandsetColors.InkSecondary, modifier = Modifier.size(20.dp))
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(person.name.ifBlank { person.device }, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                    if (!named) Text("Didn't leave a name", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                }
            }
            if (person.idea.isNotBlank()) Text(person.idea, style = HandsetType.Body, color = HandsetColors.InkPrimary)
        }
    }
}
