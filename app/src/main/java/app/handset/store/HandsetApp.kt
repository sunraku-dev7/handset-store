package app.handset.store

import app.handset.store.data.repo.PlayFinder
import app.handset.store.data.repo.ReleaseLink
import app.handset.store.data.repo.LinkHost
import app.handset.store.data.remote.PlayStore
import app.handset.store.data.local.HandsetDatabase
import app.handset.store.data.local.UserPreferences
import app.handset.store.data.local.keepSettingsCopy
import app.handset.store.data.model.AbiChoice
import app.handset.store.data.radar.RadarRepository
import kotlinx.coroutines.flow.first
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.engine.AnnouncementWorker
import android.app.Application
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.engine.ApkDownloadManager
import app.handset.store.engine.InstallEvent
import app.handset.store.engine.InstallEvents
import app.handset.store.engine.UpdateCheckWorker
import app.handset.store.engine.WifiQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowHardware
import coil3.request.crossfade
import okio.Path.Companion.toOkioPath

class HandsetApp : Application(), SingletonImageLoader.Factory {

    /** One of each per process: a download carries on after the screen that started it is closed. */
    val repo by lazy { CatalogRepository(this, HandsetDatabase.get(this).dao()) }
    val downloader by lazy { ApkDownloadManager(this, repo) }
    val radar by lazy { RadarRepository(HandsetDatabase.get(this).dao(), play) }
    val play by lazy { PlayStore(this) }
    val wifi by lazy { WifiQueue(this) }

    /** For installs that go on after the page that started them is closed. */
    val work = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val playFinder by lazy { PlayFinder(play, repo, work) }

    /** The store applies these when it opens, but a shared or tapped link can come first. */
    suspend fun applyInstallChoices() {
        val prefs = UserPreferences(this)
        downloader.useShizuku = prefs.useShizukuFlow.first()
        downloader.useRoot = prefs.useRootFlow.first()
        downloader.installerApp = prefs.installerAppFlow.first()
        repo.abiPreference = AbiChoice.fromId(prefs.abiPreferenceFlow.first())
    }

    override fun onCreate() {
        super.onCreate()
        UpdateCheckWorker.schedule(this)
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            // Installed from any screen, it no longer waits.
            InstallEvents.events.collect { done ->
                if (done is InstallEvent.Success) {
                    wifi.remove { it.id == done.appId || it.packageName.isNotEmpty() && it.packageName == done.packageName }
                    // The store never lists these, so Radar is where the person finds it again and gets its updates.
                    if (done.appId.startsWith("radar:play:") && done.packageName.isNotEmpty()) {
                        launch { radar.addOrUpdateRepo(ReleaseLink(LinkHost.PLAY, done.packageName).source) }
                    }
                }
            }
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { runCatching { keepSettingsCopy(this@HandsetApp) } }
        if (HandsetApi.configured) AnnouncementWorker.schedule(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .crossfade(140)
            .allowHardware(true)
            .memoryCache {
                MemoryCache.Builder()
                    // About 180 logos. The rest come back from the phone's storage in a moment.
                    .maxSizeBytes(48L * 1024 * 1024)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_cache").toOkioPath())
                    .maxSizeBytes(128L * 1024 * 1024)
                    .build()
            }
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { HttpClientProvider.imageOkHttpClient }))
            }
            .build()
    }
}
