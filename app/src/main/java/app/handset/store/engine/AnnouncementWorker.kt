package app.handset.store.engine

import app.handset.store.HandsetApp
import app.handset.store.data.repo.DevsChat
import app.handset.store.ui.theme.HandsetColors
import androidx.compose.ui.graphics.toArgb
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.handset.store.BuildConfig
import app.handset.store.StoreActivity
import app.handset.store.R
import app.handset.store.data.local.UserPreferences
import app.handset.store.data.remote.CommunityPost
import app.handset.store.data.remote.CommunityRequest
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.remote.MyRequest
import app.handset.store.data.remote.beforeInstall
import app.handset.store.data.remote.installDay
import app.handset.store.data.remote.isLive
import app.handset.store.data.repo.NewsBoard
import app.handset.store.data.repo.Notices
import app.handset.store.data.repo.listedAs
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Looks in the background for new announcements, blog posts and app requests, and for apps this
 * person asked or voted for that have reached the store. Each is notified once.
 */
class AnnouncementWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private val repo by lazy { (applicationContext as HandsetApp).repo }
    private val account by lazy { applicationContext.getSharedPreferences("handset_account", Context.MODE_PRIVATE) }
    private val store by lazy { applicationContext.getSharedPreferences("handset_announcements", Context.MODE_PRIVATE) }

    override suspend fun doWork(): Result {
        // Each on its own, so one server hiccup does not hold back the rest.
        runCatching { announcements() }
        runCatching {
            WeekSummary.take(applicationContext, repo)?.let { notify("handset_week", "Sunday summary", "week".hashCode(), it.title, it.text, it.link) }
        }
        if (HandsetApi.configured) {
            runCatching { devsMessages() }
            runCatching { forThisPerson() }
            // The notices say it all, so none of these ask the server.
            if (repo.hasNewsBoard) runCatching { repo.latestNews() }.getOrNull()?.let { news ->
                val sent = account.getStringSet("sent", emptySet()).orEmpty()
                val voted = account.getStringSet("voted", emptySet()).orEmpty()
                runCatching { blogPosts(news.posts) }
                runCatching { newRequests(news.requests.filter { it.id.toString() !in sent }) }
                runCatching { listedApps(news.listed.filter { it.id.toString() in sent }, news.listed.filter { it.id.toString() in voted }) }
            } else {
                val token = account.getString("token", "").orEmpty()
                val device = account.getString("device", "").orEmpty()
                runCatching { blogPosts(HandsetApi.posts()) }
                runCatching { newRequests(HandsetApi.requests(token, device)) }
                if (device.isNotBlank()) runCatching {
                    val mine = HandsetApi.mine(token, device)
                    listedApps(mine.submitted.filter { it.status == "approved" }, mine.voted.filter { it.status == "approved" })
                }
            }
        }
        return Result.success()
    }

    private suspend fun announcements() {
        val context = applicationContext
        val told = store.getStringSet("notified", emptySet()).orEmpty()
        val live = repo.fetchPrompts()?.prompts.orEmpty().filter { it.isLive(BuildConfig.VERSION_CODE) }
        val handled = UserPreferences(context).handledPromptIds() + beforeInstall(live, context.installDay())
        // Each one once, and only the last few. A new phone is not told about what came before it.
        // The others only add to the count on Profile.
        val new = live.filter { it.popsUp && it.id !in told && it.id !in handled }.takeLast(3)
        if (new.isEmpty()) return
        new.forEach { notify("handset_announcements", "Announcements", it.id.hashCode(), it.title, it.body, link = null) }
        // Only the ids still on the server are kept.
        store.edit().putStringSet("notified", live.map { it.id }.toSet()).apply()
    }

    private suspend fun devsMessages() {
        val chat = DevsChat(applicationContext)
        if (!chat.mayHaveMail) return
        val feed = repo.fetchPrompts() ?: return
        // Nobody has written since the last look.
        if (chat.lastWritten(feed) <= chat.lookedAt) return
        val new = chat.read().filter { !it.mine && it.id > maxOf(chat.seenId, chat.toldId) }
        chat.lookedAt = chat.lastWritten(feed)
        val last = new.lastOrNull() ?: return
        val title = if (new.size == 1) "The devs wrote to you" else "The devs sent you ${new.size} messages"
        notify("handset_devs", "Devs messages", "devs".hashCode(), title, last.body, "handset://messages")
        chat.toldId = last.id
    }

    /** Replies to what they wrote, and thanks for what helped. */
    private suspend fun forThisPerson() {
        val feed = repo.fetchPrompts() ?: return
        Notices(applicationContext).fresh(feed).take(3).forEach {
            notify("handset_replies", "Replies to you", "notice:${it.id}".hashCode(), it.title, it.body, it.link.ifBlank { null })
        }
    }

    private fun blogPosts(posts: List<CommunityPost>) {
        val seen = store.getStringSet("posts", null)
        val me = account.getString("username", "")
        // The first look only takes note, so a new install is not told about old posts. An older post
        // that moves up the list when another is deleted is not new either.
        val oldest = seen?.mapNotNull { it.toLongOrNull() }?.minOrNull() ?: 0
        val new = if (seen == null) emptyList() else posts.filter { it.id.toString() !in seen && it.id > oldest && it.author != me }
        new.maxByOrNull { it.id }?.let { post ->
            val more = if (new.size > 1) " and ${new.size - 1} more" else ""
            val by = "by ${post.authorName.ifBlank { post.author }}$more"
            notify("handset_blogs", "New blogs", "post:${post.id}".hashCode(), post.title, by, "handset://post/${post.id}")
        }
        store.edit().putStringSet("posts", posts.map { it.id.toString() }.toSet()).apply()
    }

    private fun newRequests(requests: List<CommunityRequest>) {
        // Only the highest id is kept: the list is ordered by votes, and old ones must not count as new.
        val last = store.getLong("request_last", -1)
        val new = if (last < 0) emptyList() else requests.filter { it.id > last && !it.mine }
        new.maxByOrNull { it.id }?.let { request ->
            val more = if (new.size > 1) " and ${new.size - 1} more" else ""
            val title = "New app request: ${request.name}$more"
            notify("handset_requests", "New app requests", "request:${request.id}".hashCode(), title, "Vote if you want it in the store.", "handset://requests")
        }
        store.edit().putLong("request_last", maxOf(last, requests.maxOfOrNull { it.id } ?: 0)).apply()
    }

    /** Both lists hold only what was accepted. */
    private suspend fun listedApps(submitted: List<MyRequest>, voted: List<MyRequest>) {
        val accepted = (submitted + voted).distinctBy { it.id }
        val told = store.getStringSet("listed", null)
        if (accepted.isEmpty()) {
            if (told == null) store.edit().putStringSet("listed", emptySet()).apply()
            return
        }
        repo.refreshAccepted()
        val apps = repo.observeAllApps().first()
        // Only what can be opened in the store is announced. The others are tried again next time.
        val arrived = accepted.filter { listedAs(it.url, apps) != null }
        if (told != null) {
            val sent = submitted.map { it.id }.toSet()
            arrived.filter { it.id.toString() !in told }.take(3).forEach { request ->
                val why = if (request.id in sent) "You asked for it." else "You voted for it."
                val link = "handset://listed?url=${Uri.encode(request.url)}"
                notify("handset_listed", "Your apps", "listed:${request.id}".hashCode(), "${request.name} is in the store", why, link)
            }
        }
        store.edit().putStringSet("listed", told.orEmpty() + arrived.map { it.id.toString() }).apply()
    }

    private fun notify(channel: String, channelName: String, id: Int, title: String, text: String, link: String?) {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = Intent(context, StoreActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (link != null) open.data = Uri.parse(link)
        manager.notify(
            id,
            NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification_handset)
                .setColor(HandsetColors.BrandBlue.toArgb())
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        fun schedule(context: Context) {
            // Without the notices every look costs the server several requests, and it has a daily limit.
            val request = PeriodicWorkRequestBuilder<AnnouncementWorker>(if (NewsBoard.configured) 15 else 120, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("handset_announcements", ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
