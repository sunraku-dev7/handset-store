package app.handset.store.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.TrustTier
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.data.repo.Trust
import app.handset.store.data.repo.TrustBook
import app.handset.store.data.repo.builderName
import app.handset.store.data.repo.sourceName
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What was checked about each build. Empty until it is read. */
val LocalTrust = compositionLocalOf { TrustBook() }

/** Gives everything in [content] what was checked about the builds. */
@Composable
fun WithTrust(repo: CatalogRepository, content: @Composable () -> Unit) {
    val book by produceState(TrustBook()) { value = withContext(Dispatchers.IO) { repo.trust } }
    CompositionLocalProvider(LocalTrust provides book, content = content)
}

/** The size of the download as the catalog has it, or empty. */
fun knownSize(app: HandsetAppItem): String = app.sizeLabel.trim().takeIf { "MB" in it || "KB" in it || "GB" in it }.orEmpty()

/** The version without the words that stand in for a missing one. */
fun knownVersion(app: HandsetAppItem): String =
    app.version.trim().takeIf { version -> version.any(Char::isDigit) }?.removePrefix("v")?.removePrefix("V").orEmpty()

private val forkWords = Regex("""\b(unofficial|fork|forked|modded|mod)\b""", RegexOption.IGNORE_CASE)

/** Whether a project calls itself a version of somebody else's app. */
private fun isFork(app: HandsetAppItem) = forkWords.containsMatchIn(app.name) || forkWords.containsMatchIn(app.summary)

/** The short words on an app's card, most useful first. Only what was checked is said. */
internal fun badgeWords(app: HandsetAppItem, trust: Trust?): List<String> = buildList {
    add(sourceName(app))
    val maker = builderName(app)
    when {
        app.isFromPlay -> Unit
        maker.isNotEmpty() -> add(if (maker.equals(sourceName(app), ignoreCase = true)) "Community" else "By $maker")
        isFork(app) -> add("Community")
        app.trustTier == TrustTier.VERIFIED_SOURCE && !app.id.startsWith("radar:") -> add("Official")
    }
    if (trust?.adsBlocked == true) add("Ads blocked") else if (trust?.noAds == true) add("No ads")
    if (trust?.trackersBlocked == true) add("Tracking blocked") else if (trust?.noTrackers == true) add("No trackers")
}

/** One line under an app in a list. Badges that do not fit are left out, the app's page has them all. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrustBadges(app: HandsetAppItem, modifier: Modifier = Modifier) {
    val book = LocalTrust.current
    val trust = remember(book, app.id, app.patchKey) { book.of(app) }
    val words = remember(app, trust) { badgeWords(app, trust) }
    val facts = remember(app) { listOf(knownSize(app), knownVersion(app)).filter { it.isNotEmpty() }.joinToString(" · ") }
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        maxLines = 1,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (trust?.signerOnRecord == true) {
            Icon(
                Icons.Rounded.VerifiedUser,
                contentDescription = "Signature verified",
                tint = HandsetColors.TrustVerified,
                modifier = Modifier.size(14.dp),
            )
        }
        if (facts.isNotEmpty()) Badge(facts, filled = false)
        words.forEach { Badge(it) }
    }
}

@Composable
private fun Badge(word: String, filled: Boolean = true) {
    Text(
        word,
        style = HandsetType.Telemetry,
        color = HandsetColors.InkSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = if (filled) {
            Modifier.clip(RoundedCornerShape(6.dp)).background(HandsetColors.InkPrimary.copy(alpha = 0.08f)).padding(horizontal = 6.dp, vertical = 2.dp)
        } else {
            Modifier.padding(vertical = 2.dp)
        },
    )
}

/** The same facts on the app's page, each with where it comes from. */
@Composable
fun TrustCard(app: HandsetAppItem, modifier: Modifier = Modifier) {
    val book = LocalTrust.current
    val trust = remember(book, app.id, app.patchKey) { book.of(app) }
    val maker = builderName(app)
    IosGroupedCard(modifier = modifier, cornerRadius = 18.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val from = sourceName(app)
            FactRow(Icons.Rounded.CloudDownload, "From $from", app.projectUrl.ifBlank { app.downloadUrl }.substringAfter("://").trimEnd('/').takeIf { '.' in it }.orEmpty())
            if (maker.isNotEmpty()) {
                val version = knownVersion(app)
                FactRow(
                    Icons.Rounded.Build,
                    "Community build by $maker",
                    "Not made by the app's developer." + if (version.isEmpty()) "" else " Based on version $version.",
                )
                if (from == "Morphe") {
                    if (app.needs.isEmpty()) FactRow(Icons.Rounded.Key, "Works without MicroG", "Nothing else to install.")
                    else FactRow(Icons.Rounded.Key, "Needs MicroG", "A small helper app it signs in through. Handset offers it when you install.")
                }
            } else if (isFork(app)) {
                FactRow(Icons.Rounded.Build, "Community build", "The project calls itself unofficial, or a fork of another app.")
            } else if (app.trustTier == TrustTier.VERIFIED_SOURCE && !app.id.startsWith("radar:")) {
                FactRow(
                    Icons.Rounded.Build,
                    if (from == "F-Droid") "Built by F-Droid" else "Official build",
                    if (from == "F-Droid") "Made from the app's public code." else "The file comes from the project's own releases.",
                )
            }
            when {
                trust?.adsBlocked == true -> FactRow(Icons.Rounded.Block, "Ads blocked", "By the patches in this build.")
                trust?.noAds == true -> FactRow(Icons.Rounded.Block, "No ads", "F-Droid reviewed the app and lists none.")
            }
            when {
                trust?.trackersBlocked == true -> FactRow(Icons.Rounded.VisibilityOff, "Tracking blocked", "By the patches in this build.")
                trust?.noTrackers == true -> FactRow(Icons.Rounded.VisibilityOff, "No trackers", "F-Droid reviewed the app and lists none.")
            }
            when {
                trust?.signerOnRecord == true ->
                    FactRow(Icons.Rounded.VerifiedUser, "Signature verified", "Signed with the key F-Droid or IzzyOnDroid has on record.", HandsetColors.TrustVerified)
                trust != null && trust.signers.isNotEmpty() ->
                    FactRow(Icons.Rounded.VerifiedUser, "Signed", "Key ${trust.signers.first()}. Android only takes updates with the same one.")
            }
        }
    }
}

@Composable
private fun FactRow(icon: ImageVector, title: String, note: String, tint: androidx.compose.ui.graphics.Color = HandsetColors.InkSecondary) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(top = 1.dp).size(20.dp))
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, style = HandsetType.Body, color = HandsetColors.InkPrimary)
            if (note.isNotEmpty()) Text(note, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
        }
    }
}
