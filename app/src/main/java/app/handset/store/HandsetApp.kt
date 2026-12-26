package app.handset.store

import app.handset.store.data.local.HandsetDatabase
import app.handset.store.data.remote.HandsetApi
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.engine.AnnouncementWorker
import android.app.Application
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.engine.ApkDownloadManager
import app.handset.store.engine.UpdateCheckWorker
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

    override fun onCreate() {
        super.onCreate()
        UpdateCheckWorker.scheduleDaily(this)
        if (HandsetApi.configured) AnnouncementWorker.schedule(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .crossfade(140)
            .allowHardware(true)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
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
