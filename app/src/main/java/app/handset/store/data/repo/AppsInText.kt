package app.handset.store.data.repo

import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.TrustTier

/** Why Play gives an app to nobody but the Play Store itself. The words for them are in the same order in the language file. */
enum class PlayRefusal { PAID, DEVICE, OTHER }

/** An app that only Google Play has, as far as we know. [canInstall] stays false until Play has said so. */
data class PlayApp(
    val packageName: String,
    val name: String,
    val icon: String = "",
    val about: String = "",
    val canInstall: Boolean = false,
    val refusal: PlayRefusal? = null,
    val price: String = "",
    /** It can be installed, but Play would not have offered it here. */
    val caution: PlayRefusal? = null,
)

/** One app a comment, post or web page recommends: ours, or a link to one we do not list. One of the two is always there. */
class FoundApp(
    val app: HandsetAppItem?,
    val link: ReleaseLink?,
    /** Where the match came from or which paid app it swaps, e.g. "GitHub" or "Swap for CamScanner". */
    val via: String = "",
    val play: PlayApp? = null,
) {
    val id: String get() = app?.id ?: link?.id.orEmpty()
    val name: String get() = app?.name?.removeSuffix("*") ?: play?.name ?: link?.name.orEmpty()
    val icon: String get() = app?.iconUrl ?: play?.icon ?: link?.icon.orEmpty()

    /** Empty when only its project is known. */
    val packageName: String get() = app?.packageName ?: play?.packageName.orEmpty()

    fun describedBy(play: PlayApp) = FoundApp(app, link, via, play)

    /** Play refused it, but an open source shelf has the very same app. */
    fun from(shelf: ReleaseLink) = FoundApp(app, shelf, shelf.host.label, play?.copy(canInstall = true, refusal = null))
}

/** Finds the apps named or linked in a comment, a post or a list. */
object AppsInText {
    private const val ARTICLE = 1_500
    private const val BESIDE = 400
    private const val NAMELESS_SWAP = "Google Play swap"

    private val playLink = Regex("""(?:play\.google\.com/store/apps/details\S*?[?&]id=|market://details\?id=)([A-Za-z]\w*(?:\.\w+)+)""")

    /** NewPipe, AntennaPod, K-9: nobody writes these by chance, so their case does not matter. */
    private val coined = Regex("""[A-Za-z]*(?:[a-z][A-Z]|\d)\w*""")

    // App names people also use for the thing itself. Such an app is only found by its link.
    private val everyday = ("blocker box browser bubble buddy calculator calendar camera chess clock coffee commons compass " +
        "compressor contacts conversations currencies delta diary echo edge editor essentials feeder files flow gallery grid " +
        "just keyboard launcher memories messages minus music notes ocr outline pedometer phone photos pi rain rush session " +
        "silence star stash status streak tasks transfer tuner weather whisper").split(' ').toSet()

    // "Aegis" is what people call Aegis Authenticator.
    private val kinds = ("android authenticator browser client keyboard launcher libre mail manager messenger music photos " +
        "player reader store vpn wallet weather").split(' ').toSet()
    private val notAnAlias = ("app audio bitcoin booming cake custom dragon escape fast free grace handset harmony kiss lavender " +
        "local material media mobile network next night oblivion open package password privacy private retro secure simple " +
        "smart task text unexpected universal victoria video voice").split(' ').toSet()

    private val reddit = Regex("""https?://(?:[\w-]+\.)*(?:reddit\.com|redd\.it)(?:/\S*)?(?=\s|$)""", RegexOption.IGNORE_CASE)

    /** Reddit shares a comment's address without its words. [RedditThread] asks for them. */
    fun isFromReddit(text: String): Boolean = reddit.containsMatchIn(text)

    /** Copied words are the comment itself, so a Reddit address in them is no reason to ask again. */
    fun withoutReddit(text: String): String = reddit.replace(text, " ").trim()

    /** In the order they appear, each once. When [swaps] is given, Play Store links to proprietary apps resolve to their best swap. */
    fun find(text: String, apps: List<HandsetAppItem>, swaps: SwapFinder? = null): List<FoundApp> {
        val ours = apps.filter { it.trustTier != TrustTier.UNOFFICIAL && !it.id.startsWith("radar:") }
        val found = mutableListOf<Pair<Int, FoundApp>>()
        ReleaseLink.findAll(text).forEach { (address, link) ->
            val app = link.listedIn(ours)
            found += text.indexOf(address) to FoundApp(app, link.takeIf { app == null }, via = link.host.label)
        }
        // Every Play link has to end up in the list: as our app, as its swap, or else as itself.
        val onPlay = mutableListOf<Pair<Int, FoundApp>>()
        val swapFor = mutableMapOf<String, String>()
        playLink.findAll(text).distinctBy { it.groupValues[1] }.forEach { match ->
            val pkg = match.groupValues[1]
            val at = match.range.first
            val openMatch = ours.firstOrNull { it.packageName == pkg }
            if (openMatch != null) {
                found += at to FoundApp(openMatch, null, via = "Google Play")
                return@forEach
            }
            val origName = swaps?.knownName(pkg).orEmpty()
            val itself = FoundApp(null, ReleaseLink(LinkHost.PLAY, pkg), via = "Google Play", play = PlayApp(pkg, origName.ifBlank { nameFrom(pkg) }))
            val answer = swaps?.find(SharedApp(pkg, origName), apps)
            val best = answer?.patched?.firstOrNull() ?: answer?.others?.firstOrNull()
            onPlay += at to itself
            if (best != null && swapFor.putIfAbsent(best.id, pkg) == null) {
                found += at to FoundApp(best, null, via = if (origName.isNotBlank()) "Instead of $origName" else NAMELESS_SWAP)
            }
        }

        // Blanked with spaces, so a place in the words is still that place in the text.
        var words = " " + ReleaseLink.address.replace(text) { " ".repeat(it.value.length) }.map { if (it.isLetterOrDigit() || it == '+') it else ' ' }.joinToString("") + " "
        for ((name, app) in names(ours)) {
            val at = words.indexOf(" $name ", ignoreCase = coined.matches(name))
            if (at < 0) continue
            found += at to FoundApp(app, null)
            // A longer name is taken first, and its words then belong to it.
            words = words.replaceRange(at + 1, at + 1 + name.length, " ".repeat(name.length))
        }
        // An article lists apps to replace. In a short comment a paid app is mostly the one somebody left.
        if (swaps != null && text.length > ARTICLE) {
            val listed = ours.map { spaced(SwapFinder.shortName(it.name)) + " " }
            for ((name, pkg) in swaps.spokenNames(apps)) {
                if (" $name " !in words || listed.any { it.startsWith("$name ", ignoreCase = true) }) continue
                val at = words.indexOf(" $name ")
                words = words.replaceRange(at + 1, at + 1 + name.length, " ".repeat(name.length))
                val answer = swaps.find(SharedApp(pkg, name), apps)
                val best = answer.patched.firstOrNull() ?: answer.others.firstOrNull() ?: continue
                found += at to FoundApp(best, null, via = "Instead of $name")
            }
        }
        val ordered = found.sortedBy { it.first }
        // Drop redundant Radar entries when the same app is matched by repo or immediately beside its link text,
        // and keep the link's host label (e.g. GitHub, GitLab, F-Droid) when a named app appears next to its URL.
        val viaByAppId = mutableMapOf<String, String>()
        ordered.forEach { (_, item) ->
            if (item.app != null && item.via.isNotBlank()) viaByAppId.putIfAbsent(item.app.id, item.via)
        }
        val deduped = ordered.mapNotNull { (pos, item) ->
            val link = item.link
            if (link == null) {
                pos to item
            } else {
                val linkKey = SwapFinder.plain(link.name)
                val nearby = ordered.firstOrNull { (otherPos, other) ->
                    other.app != null && (
                        other.app.repoSlug.equals(link.project, ignoreCase = true) ||
                            (kotlin.math.abs(otherPos - pos) < 80 &&
                                SwapFinder.plain(SwapFinder.shortName(other.app.name)) == linkKey)
                        )
                }?.second?.app
                if (nearby != null) {
                    viaByAppId.putIfAbsent(nearby.id, link.host.label)
                    null
                } else {
                    pos to item
                }
            }
        }
        val shown = deduped.distinctBy { it.second.id }
        // A swap stands in for one app and says so. Whoever else has that swap gets a row of its own.
        val alone = onPlay.filter { (at, item) ->
            val (pkg, name) = item.play!!
            shown.none { (_, other) -> other.via == "Instead of $name" || other.via == NAMELESS_SWAP && swapFor[other.id] == pkg } &&
                shown.none { (place, other) -> other.link?.project == pkg || kotlin.math.abs(place - at) < BESIDE && !other.via.startsWith("Instead of ") && isSame(other, pkg) }
        }
        return (shown + alone).sortedBy { it.first }.map { (_, item) ->
            if (item.via.isBlank() && item.app != null) {
                val via = viaByAppId[item.app.id].orEmpty()
                if (via.isNotEmpty()) FoundApp(item.app, null, via) else item
            } else {
                item
            }
        }
    }

    /** Whether a project linked right beside a Play button is that same app: "KeePassDX" next to com.kunzisoft.keepass.free. */
    private fun isSame(other: FoundApp, pkg: String): Boolean {
        val name = (other.app?.name ?: other.link?.name).orEmpty().lowercase().split(Regex("[^\\p{L}\\p{N}]+")).firstOrNull { it.length > 3 } ?: return false
        return pkg.lowercase().split('.').drop(2).any { it.length > 3 && (it.startsWith(name) || name.startsWith(it)) }
    }

    /** "com.sonyericsson.weather" is Weather, until Play tells the real name. */
    private fun nameFrom(pkg: String): String =
        (pkg.split('.').drop(1).lastOrNull { it.lowercase() !in setOf("android", "app", "apps", "mobile", "client", "free", "lite", "main") } ?: pkg)
            .replace('_', ' ').replaceFirstChar { it.uppercase() }

    internal fun spaced(name: String) = name.map { if (it.isLetterOrDigit() || it == '+') it else ' ' }.joinToString("").trim()

    private fun names(ours: List<HandsetAppItem>): List<Pair<String, HandsetAppItem>> {
        val full = ours.map { spaced(SwapFinder.shortName(it.name.removeSuffix("*"))) to it }
        val starts = full.groupingBy { it.first.substringBefore(' ').lowercase() }.eachCount()
        val aliases = full.mapNotNull { (name, app) ->
            val parts = name.split(' ')
            val first = parts.first()
            (first to app).takeIf {
                parts.size == 2 && parts[1].lowercase() in kinds && first.length > 3 &&
                    first.lowercase() !in notAnAlias && starts[first.lowercase()] == 1
            }
        }
        return (full + aliases).filter { (name, _) -> name.length > 2 && name.lowercase() !in everyday }
            // Two apps can share a name. The better known one is meant.
            .sortedWith(compareByDescending<Pair<String, HandsetAppItem>> { it.first.length }.thenByDescending { it.second.stars })
            .distinctBy { it.first.lowercase() }
    }
}
