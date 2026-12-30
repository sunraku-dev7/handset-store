package app.handset.store.data.repo

import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.TrustTier

/** What was checked about one build. */
data class Trust(
    /** The first letters of each signer's SHA-256. */
    val signers: Set<String>,
    /** F-Droid or IzzyOnDroid recorded the same signer for this app. */
    val signerOnRecord: Boolean,
    /** F-Droid reviewed the app and found none. */
    val noAds: Boolean,
    val noTrackers: Boolean,
    /** The patches of this build take them out. */
    val adsBlocked: Boolean,
    val trackersBlocked: Boolean,
)

/** `assets/trust.txt`, written by `catalog-pipeline/trust.py`. */
class TrustBook(lines: Sequence<String> = emptySequence()) {
    private val builds: Map<String, Trust> = lines.mapNotNull { line ->
        val (app, maker, signers, marks) = line.split('\t').takeIf { it.size == 4 } ?: return@mapNotNull null
        "$app\t$maker" to Trust(
            signers = signers.split(',').filterTo(HashSet()) { it.isNotEmpty() },
            signerOnRecord = 'v' in marks,
            noAds = 'a' in marks,
            noTrackers = 't' in marks,
            adsBlocked = 'b' in marks,
            trackersBlocked = 'c' in marks,
        )
    }.toMap()

    fun of(app: HandsetAppItem): Trust? = builds["${app.id}\t${app.patchKey.ifEmpty { app.patchChoices.firstOrNull()?.key.orEmpty() }}"]

    /** Every key the builds of [apps] are signed with. */
    fun signersOf(apps: Set<String>): Set<String> = builds.filterKeys { it.substringBefore('\t') in apps }.values.flatMapTo(HashSet()) { it.signers }

    /** Whether Android would take [app] as an update of a copy signed with [phone]. Null when either key is unknown. */
    fun fits(app: HandsetAppItem, phone: Set<String>): Boolean? {
        val build = of(app)?.signers.orEmpty()
        return if (build.isEmpty() || phone.isEmpty()) null else phone.any { key -> build.any(key::startsWith) }
    }
}

/**
 * The build that updates the copy on the phone when the store has several of one app: the one the person set, or else
 * one signed with the same key. A build with another key never is, because Android refuses it.
 */
fun updateSource(builds: List<HandsetAppItem>, chosen: String?, fits: (HandsetAppItem) -> Boolean?): HandsetAppItem? {
    val able = builds.map { it to fits(it) }.filter { it.second != false }
    return (able.firstOrNull { it.first.id == chosen } ?: able.firstOrNull { it.second == true } ?: able.firstOrNull())?.first
}

/** Where the files of [app] come from, in a word. */
fun sourceName(app: HandsetAppItem): String = when {
    app.isFromPlay -> "Google Play"
    app.id.endsWith("-morphe") -> "Morphe"
    app.id.endsWith("-reseam") || app.repoSlug.startsWith("reseam/", ignoreCase = true) -> "Reseam"
    "f-droid.org" in app.downloadUrl -> "F-Droid"
    "gitlab.com" in app.downloadUrl -> "GitLab"
    "codeberg.org" in app.downloadUrl -> "Codeberg"
    "github.com" in app.downloadUrl || app.repoSlug.isNotBlank() -> "GitHub"
    else -> "Website"
}

/** Who patched [app], or empty for an app that is as its developer released it. */
fun builderName(app: HandsetAppItem): String {
    if (app.trustTier != TrustTier.UNOFFICIAL) return ""
    return app.patchChoices.firstOrNull { it.key == app.patchKey }?.by
        ?: app.author.substringAfter('(', "").removeSuffix(")").ifBlank { app.author }
}

/** The source with the maker's name where there is one, such as "Morphe by Piko". */
fun sourceLabel(app: HandsetAppItem): String {
    val maker = builderName(app)
    val source = if (app.id.startsWith("radar:") && !app.isFromPlay) "Radar (${app.repoSlug})" else sourceName(app)
    return if (maker.isEmpty() || maker.equals(source, ignoreCase = true)) source else "$source by $maker"
}
