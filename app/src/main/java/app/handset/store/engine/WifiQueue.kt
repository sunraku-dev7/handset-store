package app.handset.store.engine

import app.handset.store.data.repo.PlayApp
import android.content.Context
import android.net.ConnectivityManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.handset.store.HandsetApp
import app.handset.store.data.local.RadarRepoEntity
import app.handset.store.data.local.UserPreferences
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.radar.ApkMirror
import app.handset.store.data.repo.ReleaseLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.TimeUnit

/** An app someone wants once the phone is on Wi-Fi. */
@Serializable
data class WaitingApp(
    val id: String,
    val name: String,
    val icon: String = "",
    val packageName: String = "",
    /** For a project the catalog does not list. */
    val link: ReleaseLink? = null,
    val version: String = "",
    /** The downloaded file, empty until then. */
    val file: String = "",
) {
    /** Its file, unless Android or the person has cleared it since. */
    fun ready(): File? = file.takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.length() > 0 }

    fun playApp(): PlayApp? = if (link?.host?.byPackage == true) PlayApp(link.project, name, icon, canInstall = true) else null

    companion object {
        fun of(app: HandsetAppItem) = WaitingApp(app.id, app.name.removeSuffix("*"), app.iconUrl, app.packageName)
        fun of(link: ReleaseLink) = WaitingApp(link.id, link.name, link.icon, link = link)
    }
}

/** What to download on the next Wi-Fi. Kept on the phone, so it lasts through a restart. */
class WifiQueue(private val app: HandsetApp) {
    private val prefs = UserPreferences(app)

    val waiting: Flow<List<WaitingApp>> = prefs.wifiQueueFlow.map(::decode)

    suspend fun add(items: List<WaitingApp>) {
        prefs.editWifiQueue { raw -> encode((decode(raw).associateBy { it.id } + items.associateBy { it.id }).values.toList()) }
        val request = OneTimeWorkRequestBuilder<WifiQueueWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        // Appended, so an app added while others download still gets its turn.
        WorkManager.getInstance(app).enqueueUniqueWork("handset_wifi_queue", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** With the app each one needs to run. */
    suspend fun addApps(apps: List<HandsetAppItem>) {
        val installed = DeviceScannerEngine.getInstalledPackagesMap(app).keys
        add(withHelpersFirst(apps, app.repo.observeAllApps().first { it.isNotEmpty() }, installed).map { WaitingApp.of(it) })
    }

    suspend fun remove(gone: (WaitingApp) -> Boolean) = prefs.editWifiQueue { raw -> encode(decode(raw).filterNot(gone)) }

    suspend fun downloaded(id: String, version: String, packageName: String, file: String) = prefs.editWifiQueue { raw ->
        encode(decode(raw).map { if (it.id == id) it.copy(version = version, packageName = packageName, file = file) else it })
    }

    /** Null once the catalog no longer has it. */
    suspend fun itemOf(waiting: WaitingApp): HandsetAppItem? = if (waiting.link == null) {
        app.repo.observeAllApps().first { it.isNotEmpty() }.firstOrNull { it.id == waiting.id }
    } else {
        app.radar.toAppItem(
            RadarRepoEntity(
                id = waiting.id,
                name = waiting.name,
                author = waiting.link.project.substringBefore('/'),
                repoUrl = waiting.link.source,
                packageName = waiting.packageName,
                latestVersion = waiting.version,
                iconUrl = waiting.icon,
            ),
        )
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        internal fun decode(raw: String): List<WaitingApp> =
            if (raw.isEmpty()) emptyList() else runCatching { json.decodeFromString<List<WaitingApp>>(raw) }.getOrDefault(emptyList())

        internal fun encode(items: List<WaitingApp>): String = json.encodeToString(items)

        /** On mobile data, or a Wi-Fi the person marked as limited. */
        fun onMobileData(context: Context): Boolean =
            context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true
    }
}

/** Runs only on Wi-Fi. Android stops it when the phone leaves Wi-Fi, and the download with it. */
class WifiQueueWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as HandsetApp
        app.applyInstallChoices()
        val tried = mutableSetOf<String>()
        var fetched = 0
        while (true) {
            val next = app.wifi.waiting.first().firstOrNull { it.id !in tried && it.ready() == null } ?: break
            tried += next.id
            if (fetch(app, next)) fetched++
        }
        val (ready, missing) = app.wifi.waiting.first().partition { it.ready() != null }
        if (fetched > 0 && ready.isNotEmpty()) DownloadForegroundService.showWaitingReady(app, ready.map { it.name })
        return if (missing.isNotEmpty() && runAttemptCount < 3) Result.retry() else Result.success()
    }

    private suspend fun fetch(app: HandsetApp, waiting: WaitingApp): Boolean {
        var started = ""
        return try {
            val release = waiting.link?.let { app.repo.linkedRelease(it) }
            val item = if (waiting.link == null) app.wifi.itemOf(waiting) else release?.let { app.radar.toAppItem(it.entry) }
            if (item == null || ApkMirror.isApkMirror(item.downloadUrl)) {
                false
            } else {
                started = item.id
                // Shizuku and root need no question, so the app can go straight in.
                val quiet = app.downloader.useRoot || app.downloader.useShizuku && ShizukuBridge.ready()
                app.downloader.startDownloadAndInstall(item, preResolved = release?.files?.first(), install = quiet)
                when (val done = app.downloader.settled(item.id)) {
                    is AppInstallProgress.ReadyToInstall -> {
                        app.wifi.downloaded(waiting.id, done.versionTag.ifEmpty { item.version }, item.packageName, done.filePath)
                        true
                    }
                    is AppInstallProgress.Installed -> {
                        app.wifi.remove { it.id == waiting.id }
                        false
                    }
                    else -> false
                }
            }
        } catch (stopped: CancellationException) {
            app.downloader.cancelDownload(started)
            throw stopped
        } catch (_: Exception) {
            false
        }
    }
}
