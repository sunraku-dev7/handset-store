package app.handset.store.ui.scanner

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.TrustTier
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.ReceiptLine
import app.handset.store.data.repo.ReceiptLineType
import app.handset.store.data.repo.ReceiptOption
import app.handset.store.data.repo.ReceiptResult
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosLiquidSwitch
import app.handset.store.ui.components.RollingNumber
import app.handset.store.ui.components.WideButton
import app.handset.store.ui.screens.BlockList
import app.handset.store.ui.screens.InstalledAppIcon
import app.handset.store.ui.screens.readBlocks
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetHaptics
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.ScrollTickEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the scan found, one card for each app: a switch to replace it or not, and which app takes its place. */
@Composable
fun ScanConfiguratorOverlay(
    draft: ReceiptResult,
    haptics: HandsetHaptics,
    reducedMotion: Boolean,
    onToggleKeep: (String) -> Unit,
    onSelectOption: (String, String) -> Unit,
    onToggleCurrency: () -> Unit,
    onFinalizePrintReceipt: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val picked = draft.activeLines.size
    val list = rememberLazyListState()
    val blocks by produceState(emptyMap<String, BlockList>()) { value = withContext(Dispatchers.IO) { runCatching { readBlocks(context) }.getOrDefault(emptyMap()) } }
    ScrollTickEffect(list)

    Column(Modifier.fillMaxSize().background(HandsetColors.BgChassis).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = HandsetColors.InkPrimary)
            }
            Text(
                "Your scan",
                style = HandsetType.PageTitle,
                color = HandsetColors.InkPrimary,
                modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
            )
            TextButton(onClick = onToggleCurrency, modifier = Modifier.semantics { contentDescription = "Currency: ${draft.currency}" }) {
                Text(draft.currency, style = HandsetType.Body, color = HandsetColors.InkSecondary)
            }
        }
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("sum") { Summary(draft, picked) }
            section(
                draft, ReceiptLineType.MONEY, "Apps people pay for", "Free apps that can take their place.",
                blocks, haptics, reducedMotion, onToggleKeep, onSelectOption,
            )
            section(
                draft, ReceiptLineType.PRIVACY, "Apps with ads or tracking", "Get a cleaned-up copy, or an open source app instead.",
                blocks, haptics, reducedMotion, onToggleKeep, onSelectOption,
            )
            section(
                draft, ReceiptLineType.BLOAT, "More you could swap", "Nothing wrong with these. Switch on the ones you want to replace.",
                blocks, haptics, reducedMotion, onToggleKeep, onSelectOption,
            )
        }
        Column(Modifier.background(HandsetColors.DockBg).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            WideButton(
                if (picked > 0) "See my receipt · $picked app${if (picked == 1) "" else "s"}" else "Keep all my apps",
                onClick = {
                    haptics.heavyClick(reducedMotion)
                    if (picked > 0) onFinalizePrintReceipt() else onDismiss()
                },
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(
    draft: ReceiptResult,
    type: ReceiptLineType,
    title: String,
    about: String,
    blocks: Map<String, BlockList>,
    haptics: HandsetHaptics,
    reducedMotion: Boolean,
    onToggle: (String) -> Unit,
    onPick: (String, String) -> Unit,
) {
    val lines = draft.lines.filter { it.type == type }
    if (lines.isEmpty()) return
    item("title:$type") {
        Column(Modifier.padding(top = 16.dp, bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = HandsetType.PostTitle, color = HandsetColors.InkPrimary, modifier = Modifier.semantics { heading() })
            Text(about, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        }
    }
    items(lines, key = { it.triggerKey }) { line ->
        LineCard(
            line = line,
            currency = draft.currency,
            blocks = blocks,
            onToggle = { onToggle(line.triggerKey) },
            onPick = {
                haptics.tick(reducedMotion)
                onPick(line.triggerKey, it)
            },
        )
    }
}

@Composable
private fun Summary(draft: ReceiptResult, picked: Int) {
    IosGroupedCard {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (draft.lines.isEmpty()) {
                Text("Nothing to replace", style = HandsetType.PostTitle, color = HandsetColors.InkPrimary)
                Text("We found no app on this phone that the store has a better one for.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                return@Column
            }
            Text("Choose what to replace", style = HandsetType.PostTitle, color = HandsetColors.InkPrimary, modifier = Modifier.semantics { heading() })
            if (draft.totalSavedYearly > 0.0) {
                FlowRow {
                    RollingNumber(ReceiptEngine.formatMoney(draft.totalSavedYearly, draft.currency), HandsetType.HeroTotal, HandsetColors.Lime)
                    Text(if (draft.hasOneTimeSavings) " in year one" else " a year", style = HandsetType.HeroTotal, color = HandsetColors.Lime)
                }
                Text("What the paid versions cost. You save it if you pay for them.", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
            }
            Text(
                "$picked of ${draft.lines.size} apps switched on. Nothing changes on your phone until you install something.",
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
            )
        }
    }
}

@Composable
private fun LineCard(line: ReceiptLine, currency: String, blocks: Map<String, BlockList>, onToggle: () -> Unit, onPick: (String) -> Unit) {
    val on = !line.excludedByUser
    var open by rememberSaveable(line.triggerKey) { mutableStateOf(false) }
    val chosen = line.options.firstOrNull { it.appId == line.appId } ?: return
    IosGroupedCard {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            InstalledAppIcon(line.original)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(line.name, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                about(line, currency)?.let { (words, money) ->
                    Text(words, style = HandsetType.BodySmall, color = if (money) HandsetColors.Lime else HandsetColors.InkSecondary)
                }
            }
            IosLiquidSwitch(
                checked = on,
                onCheckedChange = { onToggle() },
                modifier = Modifier.semantics { contentDescription = "Replace ${line.name}" },
            )
        }
        AnimatedVisibility(on) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).selectableGroup()) {
                Text(
                    if (open) "Pick one" else "Replace with",
                    style = HandsetType.TileLabel,
                    color = HandsetColors.InkSecondary,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                if (open) {
                    line.options.forEach { option ->
                        Choice(
                            option, line, blocks[option.appId],
                            Modifier.selectable(option.appId == line.appId, role = Role.RadioButton) {
                                onPick(option.appId)
                                open = false
                            },
                        ) {
                            val selected = option.appId == line.appId
                            Icon(
                                if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (selected) HandsetColors.Accent else HandsetColors.InkSecondary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                } else {
                    val more = line.options.size > 1
                    Choice(
                        chosen, line, blocks[chosen.appId],
                        if (more) Modifier.clickable(role = Role.Button, onClickLabel = "Pick another app") { open = true } else Modifier,
                    ) {
                        if (more) Text("Change", style = HandsetType.Body, color = HandsetColors.Accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun Choice(option: ReceiptOption, line: ReceiptLine, blocks: BlockList?, modifier: Modifier, trailing: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .clip(RoundedCornerShape(HandsetDimens.WellRadius))
            .background(HandsetColors.BgElevated)
            .then(modifier)
            .heightIn(min = 60.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.clip(RoundedCornerShape(9.dp))) { FastRemoteIcon(url = option.app.iconUrl, name = option.label, iconSize = 36.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(option.label, style = HandsetType.Body, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(kindOf(option, line, blocks), style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        }
        trailing()
    }
}

/** What picking this app means, in words anyone knows. */
internal fun kindOf(option: ReceiptOption, line: ReceiptLine, blocks: BlockList?): String {
    val kind = if (option.same) {
        val gone = listOfNotNull("ads".takeIf { blocks?.ads?.isNotEmpty() == true }, "trackers".takeIf { blocks?.trackers?.isNotEmpty() == true })
        "Same app, modified" + if (gone.isEmpty()) "" else ". Fewer ${gone.joinToString(" and ")}"
    } else {
        if (option.app.trustTier == TrustTier.UNOFFICIAL) "Different app, free" else "Different app, open source"
    }
    return when {
        option.partly -> "$kind. Does only part of the job"
        line.type == ReceiptLineType.MONEY && !option.saves -> "$kind. Lacks the paid features"
        else -> kind
    }
}

/** What there is to win for this app, and whether that is money. */
private fun about(line: ReceiptLine, currency: String): Pair<String, Boolean>? {
    val saved = line.yearlySavings ?: 0.0
    val trackers = if (line.trackersAvoided > 0) "${line.trackersAvoided} tracker${if (line.trackersAvoided == 1) "" else "s"} inside" else ""
    return when {
        line.excludedByUser -> "You keep this app" to false
        saved > 0.0 && line.payoffText == ReceiptEngine.COUNTED_ONCE -> "Already counted with a similar app" to false
        saved > 0.0 -> "Saves ${ReceiptEngine.formatMoney(saved, currency)} ${if (line.isOneTime) "once" else "a year"}" to true
        trackers.isNotEmpty() -> trackers to false
        else -> null
    }
}
