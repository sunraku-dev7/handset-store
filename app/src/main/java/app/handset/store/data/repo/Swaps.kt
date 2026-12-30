package app.handset.store.data.repo

import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.PriceEntry
import app.handset.store.data.model.TrustTier
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.net.URLDecoder

/**
 * One thing people use an app for, from `jobs.json`. An app that joins the catalog later is matched by its own
 * description, so it gets its place here without anyone adding it.
 */
@Serializable
class SwapJob(
    val job: String,
    /** The paid or tracking app most people know for this, or empty when there is no such app. */
    val instead: String = "",
    /** Optional `prices.json` key credited to non-partial apps that replace this job. */
    val plan: String = "",
    /** Play Store categories such an app is listed under. Empty means any category except games. */
    val genres: List<String> = emptyList(),
    private val apps: String,
    private val play: String,
    /** Package to name of well known apps that do this. */
    val known: Map<String, String> = emptyMap(),
    /** Our own picks, best first. */
    val best: List<String> = emptyList(),
    /** Catalog apps the rule catches by mistake. */
    val skip: List<String> = emptyList(),
    /** Offered as a swap, but they do only part of the job, so their pages never say "instead of". */
    val partly: List<String> = emptyList(),
) {
    // Built at once, so a broken rule in a downloaded file is refused before it is saved.
    @Transient
    private val appRule = Regex(apps, RegexOption.IGNORE_CASE)

    @Transient
    private val playRule = Regex(play, RegexOption.IGNORE_CASE)

    fun describes(text: String) = appRule.containsMatchIn(text)

    fun sells(genre: String, text: String) =
        (if (genres.isEmpty()) !genre.startsWith("GAME") else genre in genres) && playRule.containsMatchIn(text)
}

/** What an app that ours replace says about itself on Google Play, from `originals.json`. */
@Serializable
class Original(
    val name: String,
    val genre: String = "",
    val ads: Boolean = false,
    /** Its developer says it gives data to other companies. */
    val shares: Boolean = false,
)

/** What is known about the app someone shared. Everything but the name may be missing. */
data class SharedApp(
    val packageName: String,
    val name: String,
    val about: String = "",
    val genre: String = "",
    val icon: String = "",
    val ads: Boolean = false,
    val sharesData: Boolean = false,
)

data class SwapAnswer(
    /** The store lists this very app, so there is nothing to swap. */
    val listed: HandsetAppItem? = null,
    /** The same app without its ads or locks. */
    val patched: List<HandsetAppItem> = emptyList(),
    val others: List<HandsetAppItem> = emptyList(),
    val job: SwapJob? = null,
) {
    val isEmpty get() = listed == null && patched.isEmpty() && others.isEmpty()
}

class SwapFinder(private val jobs: List<SwapJob>, private val originals: Map<String, Original> = emptyMap()) {

    /** What a catalog app is for, or null. Our own picks count before any rule, and its name before its description. */
    fun jobOf(id: String, name: String, about: String): SwapJob? =
        jobs.firstOrNull { id in it.best } ?: jobs.filter { id !in it.skip && it.describes("$name. $about") }
            .let { fits -> fits.firstOrNull { it.describes(name) } ?: fits.firstOrNull() }

    fun jobFor(shared: SharedApp): SwapJob? =
        jobs.firstOrNull { shared.packageName in it.known }
            ?: jobs.firstOrNull { shared.packageName.isEmpty() && it.job == shared.name }
            ?: jobs.firstOrNull { it.sells(shared.genre, shared.name) }
            ?: jobs.firstOrNull { it.sells(shared.genre, "${shared.name}. ${shared.about}") }

    fun jobNamed(name: String): SwapJob? = jobs.firstOrNull { it.job == name }

    fun original(packageName: String): Original? = originals[packageName]

    /** Every app something here can take the place of. */
    fun replaceable(prices: Map<String, PriceEntry>, apps: Collection<HandsetAppItem>): Set<String> =
        jobs.flatMapTo(HashSet()) { it.known.keys } + prices.values.map { it.app } +
            apps.filter { it.trustTier == TrustTier.UNOFFICIAL }.map { it.packageName }

    /** What this app is used for, when it is one of the well known ones. */
    fun knownJob(packageName: String): SwapJob? = jobs.firstOrNull { packageName in it.known }

    /** Name of a well known app, for when Play has no page for it in this country. */
    fun knownName(packageName: String): String? =
        jobs.firstNotNullOfOrNull { it.known[packageName] } ?: originals[packageName]?.name

    /** The app that [app] takes the place of, as package and facts. */
    fun originalOf(app: HandsetAppItem, job: SwapJob?): Pair<String, Original>? {
        val pkg = when {
            app.trustTier == TrustTier.UNOFFICIAL -> {
                val name = plain(originalName(app))
                app.packageName.takeIf { it in originals } ?: originals.entries.firstOrNull { plain(it.value.name) == name }?.key
            }
            job != null && app.id in job.partly -> null
            else -> app.replaces.firstOrNull { it in originals }
                // Some are named after what is paid for, such as YouTube Premium. The first known app is the one meant.
                ?: job?.takeIf { it.instead.isNotEmpty() }?.known?.let { known ->
                    known.entries.firstOrNull { it.value == job.instead }?.key ?: known.keys.firstOrNull()
                }
        } ?: return null
        return originals[pkg]?.let { pkg to it }
    }

    // An article asks about dozens of apps, and every question looks at the whole catalog.
    private val known = java.util.concurrent.ConcurrentHashMap<Triple<String, String, String>, List<SwapJob>>()
    private fun cachedJob(app: HandsetAppItem): SwapJob? =
        known.getOrPut(Triple(app.id, app.name, app.summary)) { listOfNotNull(jobOf(app.id, app.name, app.summary)) }.firstOrNull()

    fun find(shared: SharedApp, apps: List<HandsetAppItem>): SwapAnswer {
        val pkg = shared.packageName
        val name = plain(shortName(shared.name))
        val patched = apps.filter { app ->
            app.trustTier == TrustTier.UNOFFICIAL && !app.id.endsWith("-reseam") &&
                (pkg.isNotEmpty() && app.packageName == pkg || name.length > 2 && plain(originalName(app)) == name)
        }
        val listed = apps.firstOrNull { it.trustTier == TrustTier.VERIFIED_SOURCE && pkg.isNotEmpty() && it.packageName == pkg }
        val job = jobFor(shared)
        val others = apps.filter { app ->
            app.trustTier != TrustTier.UNOFFICIAL && app.id != listed?.id && (app.packageName != pkg || pkg.isEmpty()) &&
                (pkg.isNotEmpty() && pkg in app.replaces || job != null && cachedJob(app) === job)
        }.sortedWith(
            compareBy<HandsetAppItem> { app -> job?.best?.indexOf(app.id)?.takeIf { it >= 0 } ?: Int.MAX_VALUE }
                .thenByDescending { pkg.isNotEmpty() && pkg in it.replaces }
                .thenByDescending { it.stars },
        )
        return SwapAnswer(listed, patched, others.take(MOST), job)
    }

    private fun names(apps: List<HandsetAppItem>): List<Pair<String, String>> =
        jobs.flatMap { job -> job.known.map { (pkg, name) -> name to pkg } } +
            originals.map { (pkg, facts) -> facts.name to pkg } +
            apps.filter { it.trustTier == TrustTier.UNOFFICIAL }.map { originalName(it) to it.packageName }

    /** Known apps as people write them, longest first. Names that are also plain words are left out. */
    fun spokenNames(apps: List<HandsetAppItem>): List<Pair<String, String>> = names(apps)
        .map { (name, pkg) -> AppsInText.spaced(shortName(name)) to pkg }
        .filter { (name, _) -> name.length > 3 && plain(name) !in everydayWords && plain(name) !in onEveryPage }
        .distinctBy { it.first }.sortedByDescending { it.first.length }

    /** Known apps whose name starts with what is being typed. */
    fun suggest(typed: String, apps: List<HandsetAppItem>): List<String> {
        val start = plain(typed)
        if (start.length < 2) return emptyList()
        return (names(apps).map { it.first } + jobs.map { it.job }).filter { plain(it).startsWith(start) }
            .distinctBy(::plain).sortedBy { it.length }.take(4)
    }

    /** The app a link, a page title or a few typed words are about, or else the kind of app they ask for. */
    fun read(text: String, apps: List<HandsetAppItem>): SharedApp? {
        packageIn(text)?.let { pkg ->
            return SharedApp(pkg, knownName(pkg) ?: apps.firstOrNull { it.packageName == pkg }?.let(::originalName).orEmpty())
        }
        val names = names(apps)
        names.firstOrNull { (name, _) -> plain(name) == plain(text) }?.let { (name, pkg) -> return SharedApp(pkg, name) }
        // Forum links carry the title in the address: /comments/1abc/camscanner_alternative/
        val page = (runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)).replace(placesToTalk, " ")
        val words = " ${plainWords(page)} "
        names.filter { (name, _) -> name.length > 3 && plain(name) !in everydayWords && " ${plainWords(name)} " in words }
            .maxByOrNull { it.first.length }
            ?.let { (name, pkg) -> return SharedApp(pkg, name) }
        val job = jobs.firstOrNull { " ${plainWords(it.job)} " in words } ?: jobs.firstOrNull { it.describes(words.trim()) }
            ?: plain(text).takeIf { it.length > 2 }?.let { typed -> jobs.firstOrNull { plain(it.job).startsWith(typed) } }
        return job?.let { SharedApp("", it.job) }
    }

    companion object {
        private const val MOST = 6
        private val packageLink = Regex("""(?:play\.google\.com/store/apps/details\S*?[?&]id=|market://details\?id=|f-droid\.org/(?:[a-z_A-Z]+/)?packages/)([A-Za-z]\w*(?:\.\w+)+)""")

        // A post on Reddit is not about the Reddit app. Any other site's own name may well be the app.
        private val placesToTalk = Regex("""https?://(?:[\w-]+\.)*(?:reddit\.com|redd\.it|x\.com|twitter\.com|facebook\.com|fb\.watch|instagram\.com|threads\.net|youtube\.com|youtu\.be|t\.me|discord\.com|google\.[a-z.]+)(?=[/\s]|$)""", RegexOption.IGNORE_CASE)

        // Apps whose names are common words. In a longer text they are only found by their link.
        private val everydayWords = ("base calm clock forest pocket threads line messenger solitaire sudoku calculator calendar " +
            "contacts messages camera gallery phone notes files weather opal bring screenrecorder").split(' ').toSet()

        // Share buttons, store badges and plain words. In an article they count only when it links to the app.
        private val onEveryPage = ("music medium edge journey kick exodus tapas rumble automate github gitlab fdroid googleplay " +
            "googleplaystore playstore google android facebook twitter instagram reddit linkedin pinterest whatsapp youtube tumblr " +
            "flipboard googlechrome chrome googlenews gmail outlook").split(' ').toSet()

        fun packageIn(text: String): String? = packageLink.find(text)?.groupValues?.get(1)

        /** "Strava: Run, Bike, Walk" is Strava. */
        fun shortName(name: String): String = name.split(Regex("""\s+[-–—|]\s+|:\s|\s*\(""")).first().trim()

        /** What a patched build was made from: "CamScanner Morphe*" is CamScanner. */
        fun originalName(app: HandsetAppItem): String =
            app.name.removeSuffix("*").removeSuffix(" Morphe").removeSuffix(" Reseam").removeSuffix(" ReVanced").trim()

        fun plain(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }

        private fun plainWords(text: String) = text.lowercase().replace(Regex("[^\\p{L}\\p{N}+]+"), " ").trim()
    }
}
