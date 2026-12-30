package app.handset.store.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.HandsetStrings
import app.handset.store.data.repo.Original
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.SavingsQuote
import app.handset.store.ui.components.LocalReducedMotion
import app.handset.store.ui.components.reveal
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the patches of one build do, written by `catalog-pipeline/nullforge.py`. */
@Serializable
data class BlockList(
    val ads: List<String> = emptyList(),
    val trackers: List<String> = emptyList(),
    /** A few of the features they add, and how many there are beside those. */
    val extras: List<String> = emptyList(),
    val more: Int = 0,
)

/** Every list of `blocks.json`, by catalog id. */
internal fun readBlocks(context: android.content.Context): Map<String, BlockList> =
    Json.decodeFromString(context.assets.open("blocks.json").bufferedReader().use { it.readText() })

@Composable
fun rememberBlocks(app: HandsetAppItem): BlockList? {
    val context = LocalContext.current
    val list by produceState<BlockList?>(null, app.id) {
        value = withContext(Dispatchers.IO) {
            val all = readBlocks(context)
            all[app.id]
        }
    }
    return list
}

/** What someone gains with an app. [big] holds a `%s` for the money when there is an [amount]. */
data class Saving(val title: String, val amount: Double?, val big: String, val line: String, val chips: List<String>)

private val PATCH_UNLOCK_LABEL = Regex(
    """\b(?:unlock|enable|bypass|restore)\b[^.]{0,30}\b(?:pro|premium|prime|plus|patron|vip|club|full(?:\s+version)?|word|unlimited|all\s+features?)\b|\b(?:pro|premium|prime|patron|vip)\s+(?:unlock|features?|mode)\b|(?:^|[:,]\s*)[A-Za-z0-9 ]{2,25}\b(?:Premium\+?|PRO)\b(?=[.,]|$)""",
    RegexOption.IGNORE_CASE,
)
private val PATCH_ADS_LABEL = Regex("""\b(?:hide|remove|disable|block|skip|mute|strip)\b[^.]{0,24}\bads?\b|\bad[- ]?free\b""", RegexOption.IGNORE_CASE)

/**
 * Money is only claimed for an app that was checked to give what a paid plan sells. For every other app the first
 * thing it gets rid of takes that place. A patched copy only claims what its own patches do.
 */
fun savingOf(
    str: HandsetStrings,
    cost: SavingsQuote?,
    original: Original?,
    trackers: Int?,
    patched: Boolean,
    blocks: BlockList?,
    patchedSummary: String = "",
): Saving? {
    val chips = if (patched) {
        val base = listOfNotNull(
            str.adsGone.takeIf { blocks?.ads?.isNotEmpty() == true || (blocks == null && PATCH_ADS_LABEL.containsMatchIn(patchedSummary)) },
            "Tracking blocked".takeIf { blocks?.trackers?.isNotEmpty() == true },
        ) + blocks?.extras.orEmpty() + listOfNotNull(blocks?.more?.takeIf { it > 0 }?.let { "$it more change${if (it == 1) "" else "s"}" })
        if (cost == null && PATCH_UNLOCK_LABEL.containsMatchIn(patchedSummary)) base + "Pro features unlocked" else base
    } else {
        listOfNotNull(
            str.adsGone.takeIf { original?.ads == true },
            trackers?.takeIf { it > 0 }?.let { str.trackersGone.format(it, if (it == 1) "" else "s") },
            str.dataGone.takeIf { original?.shares == true },
        )
    }
    if (cost != null) {
        val line = str.insteadOf.format(cost.service)
        return if (cost.isOneTime) Saving(str.saveTitle, cost.amount, "%s", "$line, ${str.factOnce}", chips)
        else Saving(str.saveTitle, cost.amount, "%s ${str.factAYear}", line, chips)
    }
    val first = chips.firstOrNull() ?: return null
    return Saving(if (patched) "BUILT IN" else str.insteadOf.format(original?.name.orEmpty()).uppercase(), null, first, "", chips.drop(1))
}

/** The one card every app page uses to say what it saves and what it gets rid of. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SavingsCard(saving: Saving, currency: String) {
    // The figure counts up from zero as the page opens.
    val counted = remember { Animatable(0f) }
    val calm = LocalReducedMotion.current
    LaunchedEffect(saving.amount) {
        if (calm) counted.snapTo(1f) else counted.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    Column(
        modifier = Modifier
            .reveal(2)
            .fillMaxWidth()
            .padding(horizontal = HandsetDimens.ScreenPad, vertical = 4.dp)
            .clip(RoundedCornerShape(HandsetDimens.CardRadius))
            .background(HandsetColors.BgSurface)
            .padding(18.dp),
    ) {
        Text(saving.title, style = HandsetType.Telemetry, color = HandsetColors.InkSecondary)
        Text(
            saving.amount?.let { saving.big.format(ReceiptEngine.formatMoney(it * counted.value, currency)) } ?: saving.big,
            style = HandsetType.HeroTotal,
            color = HandsetColors.Lime,
        )
        if (saving.line.isNotEmpty()) Text(saving.line, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
        if (saving.chips.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                saving.chips.forEach { chip ->
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(HandsetColors.BgElevated)
                            .padding(start = 8.dp, top = 6.dp, end = 12.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = HandsetColors.InkPrimary, modifier = Modifier.size(18.dp))
                        Text(chip, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
                    }
                }
            }
        }
    }
}
