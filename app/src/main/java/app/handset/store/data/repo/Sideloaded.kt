package app.handset.store.data.repo

import app.handset.store.data.network.HttpClientProvider
import app.handset.store.engine.DeviceScannerEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** An installed app that no store keeps up to date. [signers] are the SHA-256 of the keys it is signed with. */
class FileApp(val packageName: String, val name: String, val version: String, val signers: Set<String>)

/** A page Radar can follow for [app], whose files are signed with the same key as the copy on the phone. */
class UpdateSource(val app: FileApp, val url: String, val latest: String) {
    val place: String get() = ReleaseLink.read(url)?.host?.label.orEmpty()
    val hasUpdate: Boolean get() = DeviceScannerEngine.computeUpdateState(latest, app.version).first
}

/**
 * [unknown] pairs each app nobody was found for with its GitHub project, where F-Droid names one. [inStore] are the
 * ones the store or Radar already looks after. [online] is whether the person asked to look further than the phone.
 */
data class SideloadReport(
    val sources: List<UpdateSource>,
    val unknown: List<Pair<FileApp, String>>,
    val inStore: List<FileApp>,
    val online: Boolean = false,
)

/** What a search says about one app. [Unreached] means nobody answered, so it is worth another try. */
sealed interface Lookup {
    class Found(val source: UpdateSource) : Lookup
    data object None : Lookup
    data object Unreached : Lookup
}

object Sideloaded {
    // Each is two or three web pages. The rest can be asked for with another tap.
    private const val MOST_LOOKUPS = 60
    private const val AT_ONCE = 8
    // GitHub takes at most five ORs and 256 letters in one question.
    private const val NAMES_AT_ONCE = 6
    private const val LETTERS_AT_ONCE = 200

    /**
     * Looks [apps] up in `known_apps.txt` without asking anyone. F-Droid signs most apps with its own key, and those
     * files cannot update a copy that came from the project itself, so the key has to match too.
     */
    fun match(apps: List<FileApp>, listed: Set<String>, known: Sequence<String>): SideloadReport {
        val (inStore, others) = apps.partition { it.packageName in listed }
        val wanted = others.associateBy { it.packageName }
        val lines = known.filter { it.substringBefore('\t') in wanted }.map { it.split('\t') }.filter { it.size == 5 }.groupBy { it[0] }
        val sources = others.mapNotNull { app ->
            lines[app.packageName].orEmpty()
                .firstOrNull { line -> line[3].split(',').any { key -> key.isNotEmpty() && app.signers.any { it.startsWith(key) } } }
                ?.let { UpdateSource(app, (if (it[1] == "z") LinkHost.IZZY else LinkHost.FDROID).address + app.packageName, it[2]) }
        }
        val found = sources.mapTo(HashSet()) { it.app.packageName }
        return SideloadReport(
            sources = sources.sortedWith(compareBy({ !it.hasUpdate }, { it.app.name.lowercase(Locale.ROOT) })),
            unknown = others.filter { it.packageName !in found }.sortedBy { it.name.lowercase(Locale.ROOT) }
                .map { app -> app to lines[app.packageName].orEmpty().firstNotNullOfOrNull { it[4].ifEmpty { null } }.orEmpty() },
            inStore = inStore.sortedBy { it.name.lowercase(Locale.ROOT) },
        )
    }

    /** The apps that `known_apps.txt` says come from one GitHub project. */
    fun packagesOf(project: String, known: Sequence<String>): Set<String> =
        known.filter { it.endsWith("\t$project", ignoreCase = true) }.mapTo(HashSet()) { it.substringBefore('\t') }

    /**
     * Looks for the GitHub project of each app, all of them side by side, and tells [onAnswer] as soon as it knows one.
     * A name proves nothing, so a project counts only when its newest file carries the key of the installed copy.
     */
    suspend fun onGithub(
        apps: List<Pair<FileApp, String>>,
        /** The newest version and its file, null when the project has none, or a failure when nobody answered. */
        newest: suspend (url: String) -> Pair<String, String>?,
        signersOf: suspend (file: String) -> Set<String>,
        search: suspend (query: String) -> List<WebApp> = ::ask,
        onAnswer: (FileApp, Lookup) -> Unit,
    ) = coroutineScope {
        val lookups = AtomicInteger(MOST_LOOKUPS)
        val lines = Semaphore(AT_ONCE)

        suspend fun check(app: FileApp, url: String): Lookup = lines.withPermit {
            if (lookups.getAndDecrement() <= 0) return Lookup.Unreached
            try {
                withTimeoutOrNull(20_000) {
                    val (version, file) = newest(url)?.takeIf { it.second.endsWith(".apk", ignoreCase = true) } ?: return@withTimeoutOrNull Lookup.None
                    if (signersOf(file).any(app.signers::contains)) Lookup.Found(UpdateSource(app, url, version)) else Lookup.None
                } ?: Lookup.Unreached
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Lookup.Unreached
            }
        }

        /** The first project that fits. Without one, a project that did not answer may still be it. */
        suspend fun firstOf(app: FileApp, urls: List<String>): Lookup {
            var said: Lookup = Lookup.None
            urls.forEach { url ->
                val answer = check(app, url)
                if (answer is Lookup.Found) return answer
                if (answer == Lookup.Unreached) said = answer
            }
            return said
        }

        questions(apps.map { it.first }).forEach { (query, some) ->
            val answer = async {
                try {
                    if (query.isEmpty()) emptyList() else search(query)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
            some.forEach { app ->
                launch {
                    val tried = candidates(app, apps.first { it.first === app }.second, emptyList())
                    val known = firstOf(app, tried)
                    if (known is Lookup.Found) return@launch onAnswer(app, known)
                    val repos = answer.await()
                    val named = firstOf(app, candidates(app, "", repos.orEmpty()).filter { it !in tried })
                    onAnswer(app, if (named is Lookup.Found || (repos != null && known == Lookup.None)) named else Lookup.Unreached)
                }
            }
        }
    }

    /** As few searches as GitHub's limits allow, each with the apps it asks about. */
    internal fun questions(apps: List<FileApp>): List<Pair<String, List<FileApp>>> {
        val (named, short) = apps.partition { searchable(it.name).length >= 3 }
        val groups = ArrayList<MutableList<FileApp>>()
        var letters = 0
        named.forEach { app ->
            val more = searchable(app.name).length + 6
            if (groups.isEmpty() || groups.last().size == NAMES_AT_ONCE || letters + more > LETTERS_AT_ONCE) {
                groups += mutableListOf<FileApp>()
                letters = 0
            }
            groups.last() += app
            letters += more
        }
        return groups.map { some -> some.joinToString(" OR ") { "\"${searchable(it.name)}\"" } + " in:name" to some } +
            if (short.isEmpty()) emptyList() else listOf("" to short)
    }

    /** The project F-Droid names, then the one a package like `io.github.owner.app` spells out, then the best names. */
    internal fun candidates(app: FileApp, project: String, repos: List<WebApp>): List<String> {
        val parts = app.packageName.split('.')
        val spelled = if (parts.size == 4 && parts[1] == "github" && parts[0] in setOf("com", "io")) "${parts[2]}/${parts[3]}" else ""
        val name = SwapFinder.plain(app.name)
        val pkg = SwapFinder.plain(app.packageName)
        val byName = repos.filter { name.isNotEmpty() && SwapFinder.plain(it.name).startsWith(name) }.sortedWith(
            compareBy<WebApp> { SwapFinder.plain(it.url.removePrefix(LinkHost.GITHUB.address).substringBefore('/')) !in pkg }
                .thenBy { SwapFinder.plain(it.name) != name && "android" !in it.name.lowercase(Locale.ROOT) }
                .thenByDescending { it.stars },
        ).take(2).map { it.url }
        return (listOf(project, spelled).filter { it.isNotEmpty() }.map { LinkHost.GITHUB.address + it } + byName).distinctBy { it.lowercase(Locale.ROOT) }.take(3)
    }

    private fun searchable(name: String) = name.replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim().take(40)

    private suspend fun ask(query: String): List<WebApp> = WebSearch.readGithub(
        HttpClientProvider.fetchAbsoluteText("https://api.github.com/search/repositories?per_page=100&q=" + URLEncoder.encode(query, "UTF-8")),
    )
}
