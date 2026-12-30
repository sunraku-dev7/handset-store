package app.handset.store.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.ReceiptLine
import app.handset.store.data.repo.ReceiptResult
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.LocalReducedMotion
import app.handset.store.ui.components.WideButton
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.delay

private val ReceiptResult.paidLines: List<ReceiptLine>
    get() = activeLines.filter { (it.yearlySavings ?: 0.0) > 0.0 && (includeUnofficialInTotal || !it.isUnofficial) }.distinctBy { it.fromLabel }

private val HINT_WIDTH = 84.dp

/** The savings card, which a swipe to either side puts away until the app is opened again. */
@Composable
fun SwipeableSavingsCard(receipt: ReceiptResult?, onOpen: () -> Unit, onHide: () -> Unit, takeHint: suspend () -> Boolean) {
    val shown = remember { MutableTransitionState(true) }
    val swipe = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue != SwipeToDismissBoxValue.Settled) shown.targetState = false
    }
    // Slides aside and back, so people see that the card can be swiped.
    val nudge = remember { Animatable(0f) }
    val still = LocalReducedMotion.current
    LaunchedEffect(Unit) {
        delay(1_200)
        if (still || !takeHint()) return@LaunchedEffect
        nudge.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        delay(900)
        nudge.animateTo(0f, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow))
    }
    LaunchedEffect(shown.isIdle, shown.currentState) {
        if (shown.isIdle && !shown.currentState) onHide()
    }
    AnimatedVisibility(shown, exit = shrinkVertically() + fadeOut()) {
        SwipeToDismissBox(
            state = swipe,
            backgroundContent = {
                Box(Modifier.fillMaxSize().padding(end = 20.dp, bottom = 10.dp), contentAlignment = Alignment.CenterEnd) {
                    // The hide action below already tells a screen reader.
                    Text(
                        "Swipe\nto hide",
                        style = HandsetType.BodySmall,
                        color = HandsetColors.InkSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(HINT_WIDTH).graphicsLayer { alpha = nudge.value.coerceIn(0f, 1f) }.clearAndSetSemantics {},
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().semantics { dismiss("Hide") { shown.targetState = false; true } },
        ) {
            PhoneSavingsCard(receipt, onOpen, Modifier.offset { IntOffset(-(HINT_WIDTH * nudge.value).roundToPx(), 0) }.padding(start = 20.dp, end = 20.dp, bottom = 10.dp))
        }
    }
}

/** What the free apps in the store would save on this phone, or an offer to look when nothing is known yet. */
@Composable
private fun PhoneSavingsCard(receipt: ReceiptResult?, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val saved = receipt?.totalSavedYearly ?: 0.0
    IosGroupedCard(modifier) {
        Column(Modifier.padding(20.dp)) {
            if (receipt != null && saved > 0.0) {
                val paid = receipt.paidLines.size
                Text("Your phone could save", style = HandsetType.Body, color = HandsetColors.InkSecondary)
                Text(
                    ReceiptEngine.formatMoney(saved, receipt.currency) + if (receipt.hasOneTimeSavings) " in year one" else " a year",
                    style = HandsetType.HeroTotal,
                    color = HandsetColors.Lime,
                )
                Text(
                    if (paid == 1) "Against 1 paid app you have" else "Against $paid paid apps you have",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp, bottom = 16.dp),
                )
                WideButton("See my receipt", onOpen)
            } else {
                Text("See what your phone could save", style = HandsetType.PostTitle, color = HandsetColors.InkPrimary)
                Text(
                    "Finds free apps for the paid ones you have. The scan stays on this phone.",
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                )
                WideButton("Scan my phone", onOpen)
            }
        }
    }
}
