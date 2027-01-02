package app.handset.store.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetStrings
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.SavingsQuote
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

/** One thing an app costs its user: money, attention or data. */
class Fact(val icon: ImageVector, val value: String, val note: String)

/** Only what is known. Nothing is said about trackers or cost when nobody could check. */
fun factsOf(
    str: HandsetStrings,
    currency: String,
    cost: SavingsQuote?,
    trackers: Int?,
    ads: Boolean,
    shares: Boolean,
): List<Fact> = listOfNotNull(
    cost?.let { Fact(Icons.Rounded.Payments, ReceiptEngine.formatMoney(it.amount, currency), "${if (it.isOneTime) str.factOnce else str.factAYear} · ${it.service}") },
    trackers?.takeIf { it > 0 }?.let { Fact(Icons.Rounded.Visibility, "$it", if (it == 1) str.factTracker else str.factTrackers) },
    if (ads) Fact(Icons.Rounded.Campaign, str.factAds, str.factAdsNote) else null,
    if (shares) Fact(Icons.Rounded.Share, str.factData, str.factDataNote) else null,
)

/** Two tiles a row. An odd last one takes the whole row. */
@Composable
fun FactTiles(facts: List<Fact>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        facts.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { fact ->
                    Column(
                        Modifier
                            .weight(1f)
                            .reveal()
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(HandsetDimens.WellRadius))
                            .background(HandsetColors.BgElevated)
                            .semantics(mergeDescendants = true) {}
                            .padding(14.dp),
                    ) {
                        Icon(fact.icon, contentDescription = null, tint = HandsetColors.TrustUnofficial, modifier = Modifier.size(20.dp))
                        Text(fact.value, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.padding(top = 8.dp))
                        Text(fact.note, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                    }
                }
            }
        }
    }
}
