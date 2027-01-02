package app.handset.store.data.repo

import android.content.Context
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.remote.Notice
import app.handset.store.data.remote.PromptFeed

/** Replies and thanks meant for this person. The public news says when to look, so nothing is asked in vain. */
class Notices(context: Context) {
    private val account = context.getSharedPreferences("handset_account", Context.MODE_PRIVATE)
    private val store = context.getSharedPreferences("handset_notices", Context.MODE_PRIVATE)
    private val token get() = account.getString("token", "").orEmpty()

    // Only someone who has written or sent something can get a reply.
    private val mayHaveSome: Boolean
        get() = HandsetApi.configured && (token.isNotBlank() || store.getBoolean("wrote", false) || account.getStringSet("sent", emptySet()).orEmpty().isNotEmpty())

    private val tag: String
        get() = store.getString("tag", "").orEmpty().takeIf { store.getInt("tag_for", 0) == token.hashCode() }.orEmpty()

    /** Remembers that this phone wrote something, and its name in the news. */
    fun wrote(newTag: String = "") = store.edit().apply {
        putBoolean("wrote", true)
        if (newTag.isNotBlank()) putString("tag", newTag).putInt("tag_for", token.hashCode())
    }.apply()

    suspend fun read(): List<Notice> {
        val found = HandsetApi.notices(token, account.phoneId())
        store.edit().putString("tag", found.tag).putInt("tag_for", token.hashCode()).apply()
        return found.notices
    }

    /** What came since the last look, for a notification each. */
    suspend fun fresh(feed: PromptFeed): List<Notice> {
        val last = noticedAt(tag, feed.notes ?: return emptyList())
        if (!mayHaveSome || last <= store.getLong("looked", 0)) return emptyList()
        val told = store.getLong("told", 0)
        val all = read()
        store.edit().putLong("looked", last).putLong("told", maxOf(told, all.maxOfOrNull { it.id } ?: 0)).apply()
        // A new phone that signs in is not told about last month.
        return all.filter { it.id > told && it.at > System.currentTimeMillis() - 3 * 24 * 60 * 60_000L }
    }
}

/** When something last came for [tag]. Until the tag is known, something for anyone counts. */
internal fun noticedAt(tag: String, notes: Map<String, Long>): Long =
    (if (tag.isBlank()) notes.values.maxOrNull() else notes[tag]) ?: 0
