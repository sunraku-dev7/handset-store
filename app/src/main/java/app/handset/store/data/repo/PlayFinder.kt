package app.handset.store.data.repo

import android.os.SystemClock
import app.handset.store.data.local.RadarRepoEntity
import app.handset.store.data.remote.PlayStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** What can be installed for one package. Without an [entry], [refusal] says why, and [failed] that nobody answered. */
class PlayFind(
    val entry: RadarRepoEntity? = null,
    val refusal: PlayRefusal? = null,
    val name: String = "",
    val icon: String = "",
    val failed: Boolean = false,
)

/** Asks for an app the store does not list as soon as its package is known. Every card about it shares that one answer. */
class PlayFinder(private val play: PlayStore, private val repo: CatalogRepository, private val scope: CoroutineScope) {
    private class Look(val at: Long, val find: Deferred<PlayFind>)

    private val looks = ConcurrentHashMap<String, Look>()

    /** Google's hello takes a moment, so it starts while the page is still opening. */
    fun warmUp() {
        scope.launch(Dispatchers.IO) { runCatching { play.connect() } }
    }

    @Synchronized
    fun look(packageName: String): Deferred<PlayFind> {
        val now = SystemClock.elapsedRealtime()
        looks[packageName]?.takeIf { now - it.at < KEPT }?.let { return it.find }
        return scope.async(Dispatchers.IO) { ask(packageName) }.also { looks[packageName] = Look(now, it) }
    }

    private suspend fun ask(packageName: String): PlayFind = try {
        val offer = play.offers(listOf(packageName)).firstOrNull()
        // The same app from an open store, for those Google keeps back.
        val shelf = offer?.takeIf { !it.canInstall || it.caution != null }?.let { repo.onOpenShelf(packageName) }
        val entry = shelf?.let { repo.linkedRelease(it) }?.entry ?: offer?.takeIf { it.canInstall }?.entry
        PlayFind(entry, if (entry == null) offer?.refusal else offer?.caution, offer?.name.orEmpty(), offer?.icon.orEmpty())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        looks.remove(packageName)
        PlayFind(failed = true)
    }

    private companion object {
        const val KEPT = 5 * 60_000L
    }
}
