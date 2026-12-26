package app.handset.store.engine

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
import app.handset.store.MainActivity
import app.handset.store.R
import app.handset.store.data.local.HandsetDatabase
import app.handset.store.data.local.UserPreferences
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.remote.beforeInstall
import app.handset.store.data.remote.installDay
import app.handset.store.data.remote.isLive
import app.handset.store.data.repo.CatalogRepository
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

    private val repo by lazy { CatalogRepository(applicationContext, HandsetDatabase.get(applicationContext).dao()) }
    private val store by lazy { applicationContext.getSharedPreferences("handset_announcements", Context.MODE_PRIVATE) }

    override suspend fun doWork(): Result {
        // Each on its own, so one server hiccup does not hold back the rest.
        runCatching { announcements() }
        // shortcut: up to four requests per phone each run; look less often as phones near the server's daily limit.
        if (HandsetApi.configured) {
            runCatching { blogPosts() }
            runCatching { newRequests() }
            runCatching { listedApps() }
        }
        return Result.success()
    }

    private suspend fun announcements() {
        val context = applicationContext
        val told = store.getStringSet("notified", emptySet()).orEmpty()
        val live = repo.fetchPrompts().filter { it.isLive(BuildConfig.VERSION_CODE) }
        val handled = UserPreferences(context).handledPromptIds() + beforeInstall(live, context.installDay())
        // Each one once, and only the last few. A new phone is not told about what came before it.
        val new = live.filter { it.id !in told && it.id !in handled }.takeLast(3)
        if (new.isEmpty()) return
        new.forEach { notify("handset_announcements", "Announcements", it.id.hashCode(), it.title, it.body, link = null) }
        // Only the ids still on the server are kept.
        store.edit().putStringSet("notified", live.map { it.id }.toSet()).apply()
    }

    private suspend fun blogPosts() {
        val posts = HandsetApi.posts()
        val seen = store.getStringSet("posts", null)
        val me = applicationContext.getSharedPreferences("handset_account", Context.MODE_PRIVATE).getString("username", "")
        // The first look only takes note, so a new install is not told about old posts.
        val new = if (seen == null) emptyList() else posts.filter { it.id.toString() !in seen && it.author != me }
        new.maxByOrNull { it.id }?.let { post ->
            val more = if (new.size > 1) " and ${new.size - 1} more" else ""
            val by = "by ${post.authorName.ifBlank { post.author }}$more"
            notify("handset_blogs", "New blogs", "post:${post.id}".hashCode(), post.title, by, "handset://post/${post.id}")
        }
        store.edit().putStringSet("posts", posts.map { it.id.toString() }.toSet()).apply()
    }

    private suspend fun newRequests() {
        val account = applicationContext.getSharedPreferences("handset_account", Context.MODE_PRIVATE)
        val requests = HandsetApi.requests(account.getString("token", "").orEmpty(), account.getString("device", "").orEmpty())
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

    private suspend fun listedApps() {
        val account = applicationContext.getSharedPreferences("handset_account", Context.MODE_PRIVATE)
        val device = account.getString("device", "").orEmpty()
        if (device.isBlank()) return
        val mine = HandsetApi.mine(account.getString("token", "").orEmpty(), device)
        val accepted = (mine.submitted + mine.voted).filter { it.status == "approved" }.distinctBy { it.id }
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
            val sent = mine.submitted.map { it.id }.toSet()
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
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (link != null) open.data = Uri.parse(link)
        manager.notify(
            id,
            NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_announcement)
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
            // 15 minutes is the shortest Android allows.
            val request = PeriodicWorkRequestBuilder<AnnouncementWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("handset_announcements", ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
