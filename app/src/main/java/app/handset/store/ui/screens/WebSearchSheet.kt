package app.handset.store.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.data.repo.WebApp
import app.handset.store.data.repo.WebSearch
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.CancellationException

/** Apps from GitHub and F-Droid that the store does not list. Following one puts it in Radar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebSearchSheet(query: String, onFollow: (String) -> Unit, onDismiss: () -> Unit) {
    var found by remember(query) { mutableStateOf<List<WebApp>?>(null) }
    var failed by remember(query) { mutableStateOf(false) }
    LaunchedEffect(query) {
        try {
            found = WebSearch.find(query)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = HandsetColors.BgSurface) {
        val results = found
        val note = when {
            failed -> "Could not search. Check your connection, or wait a minute and try again."
            results == null -> "Searching..."
            results.isEmpty() -> "Nothing found on GitHub or F-Droid."
            else -> "Nobody at Handset has checked these. Add one to follow it in Radar and install it from there."
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text("\"$query\" on GitHub and F-Droid", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                Text(note, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, modifier = Modifier.padding(top = 4.dp))
            }
            items(results.orEmpty(), key = { it.url }) { app ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FastRemoteIcon(url = app.icon, name = app.name, iconSize = 44.dp)
                    Column(Modifier.weight(1f)) {
                        Text(app.name, style = HandsetType.Body, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val place = if (app.stars > 0) "GitHub · ${shortCount(app.stars)} stars" else if ("github.com" in app.url) "GitHub" else "F-Droid"
                        Text(place, style = HandsetType.BodySmall, color = HandsetColors.Accent, maxLines = 1)
                        Text(app.about, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IosAppActionPill(label = "Add", variant = ActionPillVariant.SECONDARY_GRAY, onClick = { onFollow(app.url) })
                }
            }
        }
    }
}
