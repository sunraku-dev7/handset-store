package app.handset.store.data.repo

import app.handset.store.data.model.EffortLevel
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.model.TrustTier
import app.handset.store.data.model.UpgradeCategory
import kotlinx.serialization.Serializable
import java.util.Locale

/** One app from `assets/shizuku.json`, built by `catalog-pipeline/build_shizuku.py`. */
@Serializable
data class ShizukuEntry(
    val name: String,
    val repo: String,
    val category: String,
    val summary: String = "",
    val pick: Boolean = false,
    val stars: Int = 0,
    val icon: String = "",
)

private const val OTHER = "Miscellaneous"

// shortcut: list-only apps have no package name, so they never show as installed or get update
// notices. Have build_shizuku.py record package names when that matters.

private fun ShizukuEntry.toApp() = HandsetAppItem(
    id = "sz-" + repo.replace('/', '-').lowercase(Locale.ROOT),
    name = name,
    packageName = "",
    author = repo.substringBefore('/'),
    summary = summary,
    iconUrl = icon,
    category = StoreCategory.fromId("utility"),
    upgradeCategory = UpgradeCategory.fromId("utility"),
    version = "Latest",
    sizeLabel = "Varies",
    repoSlug = repo.lowercase(Locale.ROOT),
    downloadUrl = "#",
    releaseKeyword = "",
    screenshots = emptyList(),
    replaces = emptyList(),
    replacesLabel = "",
    effort = EffortLevel.fromId(""),
    tradeoffGain = "",
    tradeoffLoss = "",
    trustTier = TrustTier.VERIFIED_SOURCE,
    signingFingerprint = "",
    savingsKey = null,
    shortCode = "",
    license = "",
    permissionsNote = "Uses Shizuku, which gives it system access. Handset has not tested it.",
)

/**
 * The list by category, in the order the list gives them, personal picks and stars first.
 * An app the store already has keeps its own entry. [alsoUses] are store apps that use Shizuku.
 */
fun shizukuShelf(
    entries: List<ShizukuEntry>,
    listed: List<HandsetAppItem>,
    alsoUses: List<HandsetAppItem> = emptyList(),
): List<Pair<String, List<HandsetAppItem>>> {
    val byRepo = listed.filter { it.repoSlug.isNotBlank() }.associateBy { it.repoSlug }
    val shelves = LinkedHashMap<String, MutableList<HandsetAppItem>>()
    val seen = mutableSetOf<String>()
    entries.groupBy { it.category }.forEach { (category, apps) ->
        apps.sortedWith(compareByDescending<ShizukuEntry> { it.pick }.thenByDescending { it.stars }).forEach { entry ->
            val app = byRepo[entry.repo.lowercase(Locale.ROOT)] ?: entry.toApp()
            if (seen.add(app.id)) shelves.getOrPut(category) { mutableListOf() }.add(app)
        }
    }
    alsoUses.filter { seen.add(it.id) }.forEach { shelves.getOrPut(OTHER) { mutableListOf() }.add(it) }
    return shelves.map { it.key to it.value }
}
