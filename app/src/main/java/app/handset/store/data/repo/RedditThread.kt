package app.handset.store.data.repo

import app.handset.store.BuildConfig
import app.handset.store.data.network.HttpClientProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/** One post, or one comment under it when [comment] is not empty. */
data class RedditAddress(val path: String, val comment: String)

/** The words behind a shared Reddit address. Reddit may refuse, and then the person copies the text instead. */
object RedditThread {
    private const val MOST_COMMENTS = 20
    private const val MOST_BYTES = 4L * 1024 * 1024
    private val link = Regex("""https?://[^\s<>"')\]]+""")
    private val thread = Regex("""((?:/(?:r|u|user)/[\w-]+)?/comments/[a-z0-9]+(?:/[^/]+(?:/([a-z0-9]+))?)?)/?""")
    private val shortPost = Regex("""/([a-z0-9]+)/?""")
    private val shareLink = Regex("""/(?:r|u|user)/[\w-]+/s/\w+/?""")

    private val web: OkHttpClient by lazy {
        HttpClientProvider.imageOkHttpClient.newBuilder().callTimeout(4, TimeUnit.SECONDS).build()
    }

    /** Null when Reddit did not let us read it, and empty when there was nothing to read. */
    suspend fun read(text: String): String? = try {
        runInterruptible(Dispatchers.IO) {
            val shared = link.findAll(text).map { it.value }.firstOrNull { hostOf(it) != null } ?: return@runInterruptible null
            val address = address(shared) ?: if (isShareLink(shared)) address(landing(shared)) else null
            address?.let { words(HttpClientProvider.json.parseToJsonElement(fetch(it)), it.comment) }
        }
    } catch (stopped: CancellationException) {
        throw stopped
    } catch (_: Exception) {
        null
    }

    /** The post or comment an address names, or null when it is some other page. */
    fun address(url: String): RedditAddress? {
        val host = hostOf(url) ?: return null
        val path = URI(url).path.orEmpty()
        if (host == "redd.it") return shortPost.matchEntire(path)?.let { RedditAddress("/comments/${it.groupValues[1]}", "") }
        val found = thread.matchEntire(path) ?: return null
        return RedditAddress(found.groupValues[1], found.groupValues[2])
    }

    private fun hostOf(url: String): String? = runCatching { URI(url).host.lowercase() }.getOrNull()
        ?.takeIf { it == "reddit.com" || it.endsWith(".reddit.com") || it == "redd.it" }

    private fun isShareLink(url: String) = shareLink.matches(URI(url).path.orEmpty())

    private fun request(url: String) = Request.Builder().url(url)
        .header("User-Agent", "android:${BuildConfig.APPLICATION_ID}:${BuildConfig.VERSION_NAME}").build()

    /** Where the app's short share address leads. */
    private fun landing(url: String): String =
        web.newCall(request("https://www.reddit.com" + URI(url).path)).execute().use { it.request.url.toString() }

    // The only place that talks to Reddit for the text, so an official key can go here one day.
    private fun fetch(address: RedditAddress): String {
        val commentParam = if (address.comment.isNotEmpty()) "&comment=${URI(null, null, address.comment, null).rawPath}" else ""
        val url = "https://www.reddit.com" + URI(null, null, address.path, null).rawPath +
            ".json?raw_json=1&depth=2&limit=$MOST_COMMENTS$commentParam"
        return web.newCall(request(url)).execute().use { response ->
            check(response.isSuccessful) { "Reddit answered ${response.code}" }
            val body = response.body!!.source()
            check(!body.request(MOST_BYTES)) { "Too long" }
            body.readUtf8()
        }
    }

    /** A comment with its direct replies, or a post with its first comments. Null when the comment is not there. */
    internal fun words(page: JsonElement, comment: String): String? {
        val lists = page as? JsonArray ?: return null
        val comments = children(lists.getOrNull(1))
        val parts = if (comment.isNotEmpty()) {
            val meant = find(comments, comment) ?: return null
            listOf(meant.text("body")) + children(meant["replies"]).map { it.text("body") }
        } else {
            val post = children(lists.getOrNull(0)).firstOrNull() ?: return null
            listOf(post.text("title"), post.text("selftext"), post.text("url")) + comments.take(MOST_COMMENTS).map { it.text("body") }
        }
        return AppsInText.withoutReddit(parts.filter { it.isNotBlank() && it != "[deleted]" && it != "[removed]" }.joinToString("\n\n"))
    }

    private fun find(comments: List<JsonObject>, id: String): JsonObject? =
        comments.firstNotNullOfOrNull { if (it.text("id") == id) it else find(children(it["replies"]), id) }

    // Without replies Reddit writes "" where the list would be.
    private fun children(listing: JsonElement?): List<JsonObject> =
        (((listing as? JsonObject)?.get("data") as? JsonObject)?.get("children") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.get("data") as? JsonObject }

    private fun JsonObject.text(key: String): String = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
}
