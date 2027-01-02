package app.handset.store.data.remote

import android.os.Build
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.JsonPrimitive
import app.handset.store.BuildConfig
import app.handset.store.data.cards.ShareCard
import app.handset.store.data.network.HttpClientProvider
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Serializable
data class Session(val token: String, val username: String, val recoveryKey: String = "")

@Serializable
data class ReviewItem(val id: Long, val name: String = "", val title: String = "", val url: String = "", val status: String = "")

@Serializable
data class CardSummary(val id: String, val title: String)

@Serializable
data class Profile(
    val username: String,
    val submissions: List<ReviewItem> = emptyList(),
    val posts: List<ReviewItem> = emptyList(),
    /** Their posts publish without being checked first. */
    val trusted: Boolean = false,
    val cards: List<CardSummary> = emptyList(),
    val votes: List<String> = emptyList(),
    val displayName: String = "",
    val bio: String = "",
    val link: String = "",
    val avatar: String = "",
    /** Earned by helping: reviews, accepted apps, useful reports and blogs. */
    val points: Int = 0,
    val week: Int = 0,
    val level: String = "",
    /** Chose to be shown in this week's list. */
    val onBoard: Boolean = false,
    /** Weekly goals they helped to reach. */
    val goals: Int = 0,
    /** Projects they say are theirs. */
    val projects: Int = 0,
)

@Serializable
data class CommunityPost(
    val id: Long,
    val title: String,
    val body: String = "",
    val author: String,
    val appIds: List<String> = emptyList(),
    val status: String = "approved",
    val authorName: String = "",
    val authorAvatar: String = "",
    val authorBio: String = "",
    val authorLink: String = "",
    val likes: Int = 0,
    val liked: Boolean = false,
    val comments: Int = 0,
)

/** An app someone asked for, open to votes. */
@Serializable
data class CommunityRequest(
    val id: Long,
    val name: String,
    val url: String = "",
    val category: String = "",
    val description: String = "",
    val icon: String = "",
    val screenshots: List<String> = emptyList(),
    val votes: Int = 0,
    val voted: Boolean = false,
    val comments: Int = 0,
    /** Sent from this account or phone, so it can be taken down here. */
    val mine: Boolean = false,
)

/** Something this person sent in or voted for. It stays here after the decision. */
@Serializable
data class MyRequest(
    val id: Long,
    val name: String,
    val url: String,
    val icon: String = "",
    /** pending, approved, rejected or blocked. */
    val status: String = "pending",
)

@Serializable
data class MyRequests(val submitted: List<MyRequest> = emptyList(), val voted: List<MyRequest> = emptyList())

@Serializable
data class RequestComment(
    val id: Long,
    val body: String,
    val author: String,
    val authorName: String = "",
    val authorAvatar: String = "",
)

/** One message in the private talk with the developers. */
@Serializable
data class DevMessage(val id: Long, val mine: Boolean, val body: String, val about: String = "", val at: Long = 0)

/** [tag] is this talk's name in [PromptFeed.chats]. */
@Serializable
data class DevMessageList(val messages: List<DevMessage> = emptyList(), val tag: String = "")

@Serializable
private data class CommentList(val comments: List<RequestComment> = emptyList())

@Serializable
private data class RequestList(val requests: List<CommunityRequest> = emptyList())

@Serializable
private data class PostList(val posts: List<CommunityPost> = emptyList())

class ApiException(val status: Int, message: String) : Exception(message)

private val technical = Regex("""HTTP \d{3}|Server error|https?://|\bUID \d|INSTALL_|JSON|Exception|\b(java|kotlin|android)\.""")
private val busy = Regex("""(HTTP|Server error) (403|429)""")

/** What a person is told when something fails. Our own sentences pass; codes, addresses and library text do not. */
fun friendlyError(error: Throwable, fallback: String): String {
    val message = error.message.orEmpty()
    return when {
        "ENOSPC" in message || "No space left" in message -> "Your phone is out of storage space."
        busy.containsMatchIn(message) -> "The site is busy. Try again in a few minutes."
        error is java.io.FileNotFoundException -> fallback
        error is java.io.IOException -> "The connection dropped. Check your internet and try again."
        message.isBlank() || technical.containsMatchIn(message) -> fallback
        else -> message
    }
}

/** Client for the Worker in `worker/`. Every call fails fast when no server URL was built in. */
object HandsetApi {
    private val base = BuildConfig.HANDSET_API_URL.trimEnd('/')
    private val json = HttpClientProvider.json

    val configured: Boolean get() = base.startsWith("https://")

    private val githubReleases =
        Regex("""https://api\.github\.com/repos/([^/?]+/[^/?]+/releases(/latest)?)(\?per_page=\d+)?""")

    /** The server's copy of a GitHub release listing, or null for any other address. */
    fun releaseCache(url: String, server: String = base): String? {
        if (!server.startsWith("https://")) return null
        return githubReleases.matchEntire(url)?.let { "$server/gh/${it.groupValues[1]}" }
    }

    /** The web page for a listed app, for sharing outside the store. */
    fun appPage(id: String): String = "$base/a/${android.net.Uri.encode(id)}"

    /** The page that gives a computer the right file of an app. */
    fun computerPage(id: String): String = "$base/pc/${android.net.Uri.encode(id)}"

    /** Where `controls.json` and `prompts.json` are read from. */
    val fileBase: String get() = "$base/"

    fun cardLink(id: String): String = "$base/c/$id"

    /** The page that says what Handset is for, with the download on it. */
    val aboutLink: String get() = "$base/free"

    /** A page with these apps, for someone who may not have Handset yet. Null when none of them is in the store. */
    fun friendLink(appIds: List<String>): String? =
        appIds.filter { id -> id.all { it.isLetterOrDigit() || it == '-' || it == '_' } }.distinct().take(50)
            .takeIf { configured && it.isNotEmpty() }?.let { "$base/s/${it.joinToString(".")}" }

    /** A page with one app. */
    fun appLink(id: String): String = "$base/a/$id"

    /** The same for an app that was only just sent in. It opens the app's page once the app is listed. */
    fun requestLink(id: Long): String = "$base/r/$id"

    /** Works in a README and on a website. */
    fun badgeCode(link: String): String =
        """<a href="$link"><img src="$base/badge.svg" alt="Get it on Handset" height="56"></a>"""

    private suspend fun send(
        method: HttpMethod,
        path: String,
        body: JsonObject? = null,
        token: String = "",
        device: String = "",
        picture: ByteArray? = null,
    ): String {
        check(configured) { "Online features are not set up in this build" }
        val response = HttpClientProvider.client.request(base + path) {
            this.method = method
            if (token.isNotBlank()) header("Authorization", "Bearer $token")
            if (device.isNotBlank()) header("X-Device-Id", device)
            if (body != null) {
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            } else if (picture != null) {
                contentType(ContentType("image", "webp"))
                setBody(picture)
            }
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val message = runCatching {
                json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content
            }.getOrNull()
            throw ApiException(response.status.value, message ?: "Server error ${response.status.value}")
        }
        return text
    }

    /** Tells the owner an app would not download or install. */
    suspend fun reportBroken(token: String, appId: String, problem: String, appVersion: String) {
        send(HttpMethod.Post, "/reports", buildJsonObject {
            put("prompt_id", appId.take(60))
            put("message", problem.take(400))
            put("app_version", appVersion)
            put("device_model", "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(80))
            put("android_sdk", Build.VERSION.SDK_INT)
        }, token)
    }

    suspend fun messages(token: String, device: String): DevMessageList =
        json.decodeFromString(send(HttpMethod.Get, "/messages", token = token, device = device))

    /** [about] is the id of the message to everyone this answers, if any. */
    suspend fun writeMessage(token: String, device: String, words: String, about: String, phone: String) {
        send(HttpMethod.Post, "/messages", buildJsonObject {
            put("body", words)
            put("about", about)
            put("phone", phone)
        }, token, device)
    }

    // The phone id goes along so votes made before signing in move to the account.
    private suspend fun session(path: String, body: JsonObject, device: String): Session =
        json.decodeFromString(send(HttpMethod.Post, path, body, device = device))

    suspend fun register(username: String, password: String, device: String): Session = session(
        "/auth/register",
        buildJsonObject {
            put("username", username)
            put("password", password)
        },
        device,
    )

    suspend fun login(username: String, password: String, device: String): Session = session(
        "/auth/login",
        buildJsonObject {
            put("username", username)
            put("password", password)
        },
        device,
    )

    suspend fun recover(username: String, recoveryKey: String, newPassword: String, device: String): Session = session(
        "/auth/recover",
        buildJsonObject {
            put("username", username)
            put("recoveryKey", recoveryKey)
            put("newPassword", newPassword)
        },
        device,
    )

    suspend fun logout(token: String) {
        send(HttpMethod.Post, "/auth/logout", token = token)
    }

    suspend fun profile(token: String): Profile = json.decodeFromString(send(HttpMethod.Get, "/me", token = token))

    /** Returns the request's id, or 0 from a server that does not say. */
    suspend fun submitApp(
        token: String,
        device: String,
        name: String,
        url: String,
        pkg: String,
        category: String,
        note: String,
        description: String,
        screenshots: List<String>,
        icon: String,
    ): Long {
        val body = buildJsonObject {
            put("name", name)
            put("url", url)
            put("packageName", pkg)
            put("category", category)
            put("note", note)
            put("description", description)
            put("icon", icon)
            put("screenshots", buildJsonArray { screenshots.forEach { add(JsonPrimitive(it)) } })
        }
        val reply = send(HttpMethod.Post, "/submissions", body, token, device)
        return json.parseToJsonElement(reply).jsonObject["id"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0
    }

    suspend fun saveProfile(token: String, name: String, bio: String, link: String, avatar: String) {
        val body = buildJsonObject {
            put("displayName", name)
            put("bio", bio)
            put("link", link)
            put("avatar", avatar)
        }
        send(HttpMethod.Put, "/me", body, token)
    }

    /** Saves a new post, or the changes to post [id]. Returns "approved" or "pending". */
    suspend fun savePost(token: String, id: Long?, title: String, text: String, appIds: List<String>): String {
        val body = buildJsonObject {
            put("title", title)
            put("body", text)
            put("appIds", JsonArray(appIds.map { JsonPrimitive(it) }))
        }
        val reply = if (id == null) {
            send(HttpMethod.Post, "/posts", body, token)
        } else {
            send(HttpMethod.Put, "/posts/$id", body, token)
        }
        return json.parseToJsonElement(reply).jsonObject.getValue("status").jsonPrimitive.content
    }

    suspend fun post(token: String, id: Long): CommunityPost =
        json.decodeFromString(send(HttpMethod.Get, "/posts/$id", token = token))

    suspend fun comments(requestId: Long): List<RequestComment> =
        json.decodeFromString<CommentList>(send(HttpMethod.Get, "/requests/$requestId/comments")).comments

    suspend fun addComment(token: String, requestId: Long, text: String) {
        send(HttpMethod.Post, "/requests/$requestId/comments", buildJsonObject { put("body", text) }, token)
    }

    suspend fun deleteComment(token: String, id: Long) {
        send(HttpMethod.Delete, "/comments/$id", token = token)
    }

    suspend fun deletePost(token: String, id: Long) {
        send(HttpMethod.Delete, "/posts/$id", token = token)
    }

    /** Returns the web address of the uploaded picture. */
    /** A screenshot for a request. No account needed. */
    suspend fun uploadShot(device: String, webp: ByteArray): String {
        val reply = send(HttpMethod.Post, "/shots", device = device, picture = webp)
        return json.parseToJsonElement(reply).jsonObject.getValue("url").jsonPrimitive.content
    }

    suspend fun uploadPicture(token: String, webp: ByteArray): String {
        val reply = send(HttpMethod.Post, "/images", token = token, picture = webp)
        return json.parseToJsonElement(reply).jsonObject.getValue("url").jsonPrimitive.content
    }

    /** Signed in, votes belong to the account; otherwise to this phone's random [device] id. */
    suspend fun requests(token: String, device: String): List<CommunityRequest> =
        json.decodeFromString<RequestList>(send(HttpMethod.Get, "/requests", token = token, device = device)).requests

    suspend fun voteRequest(token: String, device: String, id: Long, up: Boolean): Int {
        val reply = send(HttpMethod.Post, "/requests/$id/vote", buildJsonObject { put("vote", up) }, token, device)
        return json.parseToJsonElement(reply).jsonObject.getValue("votes").jsonPrimitive.content.toInt()
    }

    suspend fun reportRequest(device: String, id: Long) {
        send(HttpMethod.Post, "/requests/$id/report", buildJsonObject {}, device = device)
    }

    suspend fun mine(token: String, device: String): MyRequests =
        json.decodeFromString(send(HttpMethod.Get, "/mine", token = token, device = device))

    suspend fun withdraw(token: String, device: String, id: Long) {
        send(HttpMethod.Delete, "/requests/$id", token = token, device = device)
    }

    /** Signed in, likes belong to the account; otherwise to this phone's random [device] id. */
    suspend fun posts(token: String = "", device: String = ""): List<CommunityPost> =
        json.decodeFromString<PostList>(send(HttpMethod.Get, "/posts", token = token, device = device)).posts

    suspend fun likePost(token: String, device: String, id: Long, up: Boolean): Int {
        val reply = send(HttpMethod.Post, "/posts/$id/like", buildJsonObject { put("like", up) }, token, device)
        return json.parseToJsonElement(reply).jsonObject.getValue("likes").jsonPrimitive.content.toInt()
    }

    suspend fun publishCard(token: String, card: ShareCard): String {
        val body = json.parseToJsonElement(json.encodeToString(ShareCard.serializer(), card)).jsonObject
        val reply = send(HttpMethod.Post, "/cards", body, token)
        return json.parseToJsonElement(reply).jsonObject.getValue("id").jsonPrimitive.content
    }

    suspend fun card(id: String): ShareCard =
        json.decodeFromString(send(HttpMethod.Get, "/cards/${id.encodeURLPathPart()}"))

    /** Signed in, votes belong to the account; otherwise to this phone's random [device] id. */
    suspend fun vote(token: String, device: String, appId: String, up: Boolean) {
        send(HttpMethod.Put, "/votes/${appId.encodeURLPathPart()}", buildJsonObject { put("vote", up) }, token, device)
    }

    suspend fun reviews(appId: String): List<AppReview> =
        json.decodeFromString<ReviewList>(send(HttpMethod.Get, "/reviews/${appId.encodeURLPathPart()}")).reviews

    suspend fun writeReview(token: String, device: String, appId: String, stars: Int, words: String, version: String): PostedReview {
        val body = buildJsonObject {
            put("stars", stars)
            put("body", words)
            put("version", version)
        }
        return json.decodeFromString(send(HttpMethod.Put, "/reviews/${appId.encodeURLPathPart()}", body, token, device))
    }

    suspend fun deleteReview(token: String, device: String, appId: String) {
        send(HttpMethod.Delete, "/reviews/${appId.encodeURLPathPart()}", token = token, device = device)
    }

    suspend fun reportReview(device: String, id: Long) {
        send(HttpMethod.Post, "/reviews/$id/report", buildJsonObject {}, device = device)
    }

    suspend fun replyToReview(token: String, id: Long, words: String) {
        send(HttpMethod.Post, "/reviews/$id/reply", buildJsonObject { put("body", words) }, token)
    }

    suspend fun postComments(postId: Long): List<RequestComment> =
        json.decodeFromString<CommentList>(send(HttpMethod.Get, "/posts/$postId/comments")).comments

    suspend fun addPostComment(token: String, postId: Long, text: String) {
        send(HttpMethod.Post, "/posts/$postId/comments", buildJsonObject { put("body", text) }, token)
    }

    suspend fun deletePostComment(token: String, id: Long) {
        send(HttpMethod.Delete, "/posts/comments/$id", token = token)
    }

    suspend fun notices(token: String, device: String): NoticeList =
        json.decodeFromString(send(HttpMethod.Get, "/notices", token = token, device = device))

    suspend fun showOnBoard(token: String, show: Boolean) {
        send(HttpMethod.Put, "/me/board", buildJsonObject { put("show", show) }, token)
    }

    suspend fun devPanel(token: String): DevPanel = json.decodeFromString(send(HttpMethod.Get, "/dev", token = token))

    /** Says an app in the store, or one that was just sent in, is this person's own. */
    suspend fun claimApp(token: String, appId: String = "", requestId: Long = 0): Claim {
        val body = buildJsonObject { if (requestId > 0) put("requestId", requestId) else put("appId", appId) }
        return json.decodeFromString(send(HttpMethod.Post, "/dev/claims", body, token))
    }

    suspend fun checkClaim(token: String, url: String) {
        send(HttpMethod.Post, "/dev/check", buildJsonObject { put("url", url) }, token)
    }

    suspend fun savePage(token: String, appId: String, page: PageDetails) {
        send(HttpMethod.Put, "/dev/apps/${appId.encodeURLPathPart()}", json.encodeToJsonElement(PageDetails.serializer(), page).jsonObject, token)
    }

    suspend fun undoPage(token: String, appId: String) {
        send(HttpMethod.Delete, "/dev/apps/${appId.encodeURLPathPart()}", token = token)
    }

    suspend fun dropClaim(token: String, url: String) {
        send(HttpMethod.Delete, "/dev/claims", buildJsonObject { put("url", url) }, token)
    }
}
