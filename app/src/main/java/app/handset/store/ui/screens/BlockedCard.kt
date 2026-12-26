package app.handset.store.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.ui.components.reveal
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The patches of one build that remove ads or trackers, written by `catalog-pipeline/nullforge.py`. */
@Serializable
data class BlockList(val ads: List<String> = emptyList(), val trackers: List<String> = emptyList())

private fun counted(count: Int, one: String) = "$count $one${if (count == 1) "" else "s"}"

/** What this build blocks. Shown only for builds whose patch list says so. */
@Composable
fun BlockedCard(app: HandsetAppItem) {
    val context = LocalContext.current
    val list by produceState<BlockList?>(null, app.id) {
        value = withContext(Dispatchers.IO) {
            val all: Map<String, BlockList> =
                Json.decodeFromString(context.assets.open("blocks.json").bufferedReader().use { it.readText() })
            all[app.id]
        }
    }
    val found = list ?: return
    val sections = listOf("ad block" to found.ads, "tracker block" to found.trackers).filter { it.second.isNotEmpty() }
    if (sections.isEmpty()) return
    Column(
        modifier = Modifier
            .reveal(3)
            .fillMaxWidth()
            .padding(horizontal = HandsetDimens.ScreenPad, vertical = 4.dp)
            .clip(RoundedCornerShape(HandsetDimens.CardRadius))
            .background(HandsetColors.BgSurface)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        sections.forEach { (kind, patches) ->
            Text(counted(patches.size, kind) + " built in", style = HandsetType.CardTitle, color = HandsetColors.TrustVerified)
            patches.forEach { Text(it, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary) }
        }
        Text("Counted from this build's patch list.", style = HandsetType.TileLabel, color = HandsetColors.InkSecondary)
    }
}
