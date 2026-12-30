package app.handset.store.data.repo

import android.content.Context
import app.handset.store.BuildConfig
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.remote.CommunityPost
import app.handset.store.data.remote.CommunityRequest
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.remote.MyRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** The newest posts, requests and accepted apps in news.json: enough for a notification. */
@Serializable
data class News(
    val posts: List<CommunityPost> = emptyList(),
    val requests: List<CommunityRequest> = emptyList(),
    val listed: List<MyRequest> = emptyList(),
)

/** Someone who suggested something. Without a name, their phone is shown. */
@Serializable
data class Credit(val name: String = "", val device: String = "", val idea: String = "")

/** community.json: what everyone sees in Community, without anyone's own votes and likes. */
@Serializable
data class CommunityLists(
    val at: Long = 0,
    val posts: List<CommunityPost> = emptyList(),
    val requests: List<CommunityRequest> = emptyList(),
) {
    /** With the votes and likes this phone knows of, and without what was reported here. */
    fun markedLike(oldPosts: List<CommunityPost>, oldRequests: List<CommunityRequest>, hidden: Set<String>): CommunityLists {
        val liked = oldPosts.filter { it.liked }.map { it.id }.toSet()
        val known = oldRequests.associateBy { it.id }
        return copy(
            posts = posts.map { it.copy(liked = it.id in liked) },
            requests = requests.filter { it.id.toString() !in hidden }
                .map { it.copy(voted = known[it.id]?.voted == true, mine = known[it.id]?.mine == true) },
        )
    }
}

/** The content of a signed file, or null when it was not written by our server or is a different file. */
internal fun openNotice(text: String, name: String, publicKey: String): JsonObject? = runCatching {
    val envelope = HttpClientProvider.json.parseToJsonElement(text).jsonObject
    val body = envelope.getValue("body").jsonPrimitive.content
    val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)))
    val genuine = Signature.getInstance("SHA256withECDSA").run {
        initVerify(key)
        update(body.toByteArray())
        verify(Base64.getDecoder().decode(envelope.getValue("sig").jsonPrimitive.content))
    }
    if (!genuine) return null
    HttpClientProvider.json.parseToJsonElement(body).jsonObject.takeIf { it["file"]?.jsonPrimitive?.content == name && it.at > 0 }
}.getOrNull()

private val JsonObject.at: Long get() = get("at")?.jsonPrimitive?.long ?: 0

/**
 * Notices the server leaves on GitHub, so checking for something new costs it nothing.
 * The files are signed, so it does not matter who hands them over. See `worker/src/news.js`.
 */
class NewsBoard internal constructor(
    private val folder: File,
    private val publicKey: String,
    private val mirrors: List<String>,
    private val server: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val fetch: suspend (String) -> String,
) {
    private val lock = Mutex()
    private val open = mutableMapOf<String, JsonObject>()
    private val checked = mutableMapOf<String, Long>()
    private val times: MutableMap<String, Long> by lazy {
        runCatching { HttpClientProvider.json.decodeFromString<Map<String, Long>>(timesFile.readText()) }.getOrDefault(emptyMap()).toMutableMap()
    }
    private val timesFile get() = File(folder, "news-times.json")

    /** news.json, at most two minutes old, or the last one seen when there is no connection. */
    suspend fun news(): JsonObject? = lock.withLock { read("news", FRESH_MS) }

    /** One of the larger files. It is only fetched when news.json says it has changed. */
    suspend fun file(name: String): JsonObject? = lock.withLock {
        val stamp = runCatching { read("news", FRESH_MS)?.get("stamps")?.jsonObject?.get(name)?.jsonPrimitive?.long }.getOrNull()
        val kept = kept(name)
        if (kept != null && stamp != null && kept.at >= stamp) kept else read(name, FRESH_MS)
    }

    private fun saved(name: String) = File(folder, "news-$name.json")

    private fun kept(name: String): JsonObject? = open[name]
        ?: runCatching { openNotice(saved(name).readText(), name, publicKey) }.getOrNull()?.also { open[name] = it }

    private suspend fun read(name: String, maxAge: Long): JsonObject? = withContext(Dispatchers.IO) {
        val now = clock()
        val before = kept(name)
        if (now - (checked[name] ?: 0) in 0 until maxAge) return@withContext before
        var found: Pair<String, JsonObject>? = null
        // A host that did not answer goes to the back of the line for a while. Some networks block one of them.
        for (base in mirrors.sortedBy { now - (times[it] ?: 0) in 0 until AVOID_MS }) {
            found = ask(base, name)
            if (found != null) {
                times.remove(base)
                break
            }
            times[base] = now
        }
        // The server itself is asked once a day, in case the public copy has stopped changing.
        val asked = "server:$name"
        if ((name == "news" || found == null) && now - (times[asked] ?: 0) !in 0 until DAY_MS) {
            val direct = ask(server, name)
            times[asked] = if (direct != null) now else now - DAY_MS + RETRY_MS
            if (direct != null && direct.second.at > (found?.second?.at ?: 0)) found = direct
        }
        runCatching { timesFile.writeText(HttpClientProvider.json.encodeToString(times.toMap())) }
        checked[name] = now
        // An older one is a copy that has not caught up yet, or someone replaying it.
        val newer = found?.takeIf { it.second.at > (before?.at ?: 0) } ?: return@withContext before
        runCatching {
            val temp = File(folder, "news-$name.tmp")
            temp.writeText(newer.first)
            temp.renameTo(saved(name))
        }
        open[name] = newer.second
        newer.second
    }

    private suspend fun ask(base: String, name: String): Pair<String, JsonObject>? = try {
        val text = withTimeout(ASK_MS) { fetch("$base$name.json") }
        openNotice(text, name, publicKey)?.let { text to it }
    } catch (_: TimeoutCancellationException) {
        null
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val FRESH_MS = 2 * 60_000L
        private const val ASK_MS = 8_000L
        private const val AVOID_MS = 6 * 60 * 60_000L
        private const val RETRY_MS = 2 * 60 * 60_000L
        private const val DAY_MS = 24 * 60 * 60_000L

        @Volatile
        private var shared: NewsBoard? = null

        val configured: Boolean
            get() = HandsetApi.configured && BuildConfig.HANDSET_NEWS_KEY.isNotBlank() && '/' in BuildConfig.HANDSET_NEWS_REPO

        /** Null in a build without a key. Everything is then read from the server, as before. */
        fun get(context: Context): NewsBoard? {
            if (!configured) return null
            return shared ?: synchronized(this) {
                shared ?: NewsBoard(
                    folder = context.applicationContext.filesDir,
                    publicKey = BuildConfig.HANDSET_NEWS_KEY,
                    mirrors = mirrorsFor(BuildConfig.HANDSET_NEWS_REPO),
                    server = "${HandsetApi.fileBase}news/",
                    fetch = { url -> HttpClientProvider.fetchPublicText(url) },
                ).also { shared = it }
            }
        }

        /** Fastest to change first. jsDelivr can be half a day behind, but works where GitHub is blocked. */
        internal fun mirrorsFor(repo: String): List<String> {
            val (owner, name) = repo.split('/')
            return listOf(
                "https://raw.githubusercontent.com/$repo/main/",
                "https://$owner.github.io/$name/",
                "https://cdn.jsdelivr.net/gh/$repo@main/",
            )
        }
    }
}
