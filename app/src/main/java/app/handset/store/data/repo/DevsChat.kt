package app.handset.store.data.repo

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import app.handset.store.BuildConfig
import app.handset.store.data.remote.ApiException
import app.handset.store.data.remote.DevMessage
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.remote.Prompt
import app.handset.store.data.remote.PromptFeed
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** This phone's random id, made the first time it is needed. */
fun SharedPreferences.phoneId(): String = getString("device", "").orEmpty().ifBlank {
    UUID.randomUUID().toString().also { edit().putString("device", it).apply() }
}

/** The private talk between this person and the people who make Handset. Needs no account. */
class DevsChat(context: Context) {
    private val account = context.getSharedPreferences("handset_account", Context.MODE_PRIVATE)
    private val store = context.getSharedPreferences("handset_devs_chat", Context.MODE_PRIVATE)

    /** Without an account, nobody can write to a phone that has not written first. */
    val mayHaveMail: Boolean
        get() = HandsetApi.configured && (account.getString("token", "").orEmpty().isNotBlank() || store.getBoolean("wrote", false))

    /** The newest message that has been on screen. */
    var seenId: Long
        get() = store.getLong("seen", 0)
        set(id) = store.edit().putLong("seen", id).apply()

    /** The newest message there was a notification for. */
    var toldId: Long
        get() = store.getLong("told", 0)
        set(id) = store.edit().putLong("told", id).apply()

    /** Up to when the background check has looked for messages. */
    var lookedAt: Long
        get() = store.getLong("looked", 0)
        set(at) = store.edit().putLong("looked", at).apply()

    // The talk belongs to the account when signed in and to the phone otherwise, and each has its own tag.
    private val tag: String
        get() = store.getString("tag", "").orEmpty().takeIf { store.getInt("tag_for", 0) == account.getString("token", "").orEmpty().hashCode() }.orEmpty()

    /** When a developer last wrote to this person. Until the tag is known, a message to anyone counts. */
    fun lastWritten(feed: PromptFeed): Long = writtenTo(tag, feed)

    suspend fun read(): List<DevMessage> = signedInOrNot { token ->
        val talk = HandsetApi.messages(token, account.phoneId())
        if (talk.tag.isNotBlank()) store.edit().putString("tag", talk.tag).putInt("tag_for", token.hashCode()).apply()
        talk.messages
    }

    suspend fun write(words: String, about: String) {
        val phone = "${BuildConfig.VERSION_NAME} · ${Build.MANUFACTURER} ${Build.MODEL}".take(120)
        signedInOrNot { token -> HandsetApi.writeMessage(token, account.phoneId(), words, about, phone) }
        store.edit().putBoolean("wrote", true).apply()
    }

    // A sign-in that has run out must not stop anyone from writing.
    private suspend fun <T> signedInOrNot(ask: suspend (String) -> T): T {
        val token = account.getString("token", "").orEmpty()
        return try {
            ask(token)
        } catch (error: ApiException) {
            if (error.status == 401 && token.isNotBlank()) ask("") else throw error
        }
    }
}

internal fun writtenTo(tag: String, feed: PromptFeed): Long {
    val chats = feed.chats
    return if (chats == null || tag.isBlank()) feed.chatAt else chats[tag] ?: 0
}

/** One line of the talk: something private, or something sent to everyone. */
data class ChatLine(val at: Long, val message: DevMessage? = null, val news: Prompt? = null)

fun chatLines(messages: List<DevMessage>, news: List<Prompt>, zone: ZoneId = ZoneId.systemDefault()): List<ChatLine> =
    (news.map { ChatLine(it.sentTime(zone), news = it) } + messages.map { ChatLine(it.at, message = it) }).sortedBy { it.at }

// Older ones only know their day.
private fun Prompt.sentTime(zone: ZoneId): Long = sentAt.takeIf { it > 0 }
    ?: runCatching { LocalDate.parse(createdAt).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrDefault(0)
