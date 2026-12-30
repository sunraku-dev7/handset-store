package app.handset.store.ui.scanner

import android.content.Context
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.engine.ApkDownloadManager
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** The file of [app] that is on the phone already: a finished download, or the installed copy. */
internal fun fileOnPhone(context: Context, app: HandsetAppItem, downloader: ApkDownloadManager): File? =
    downloader.findCachedApk(app.id)
        ?: app.packageName.takeIf { it.isNotBlank() }
            ?.let { runCatching { File(context.packageManager.getApplicationInfo(it, 0).sourceDir) }.getOrNull() }
            ?.takeIf { it.canRead() }

/** The file of [app] to look into. It is downloaded when the phone has none, and [onProgress] says how far that is. */
internal suspend fun fileOf(
    context: Context,
    app: HandsetAppItem,
    repo: CatalogRepository,
    downloader: ApkDownloadManager,
    onProgress: (Float) -> Unit,
): File = withContext(Dispatchers.IO) {
    fileOnPhone(context, app, downloader)?.let { return@withContext it }
    val resolved = repo.resolveBestApk(app).getOrThrow()
    val apkDir = File(context.cacheDir, "apks").apply { mkdirs() }
    val name = ApkDownloadManager.buildCachedFileName(app.id, resolved.versionTag, resolved.abiMatch, resolved.assetName)
    // Not to be found by a later install: the download there also checks who signed the file, and an
    // app that comes in several files is not whole with one.
    val whole = resolved.parts.isEmpty() && app.signingFingerprint.isBlank()
    val dest = File(apkDir, if (whole) name else "inspect_$name")
    // Renamed once whole: a file cut short would be taken for a finished download and installed.
    val part = File(apkDir, "$name.${System.nanoTime()}.seg")
    try {
        HttpClientProvider.downloadClient.prepareGet(resolved.downloadUrl).execute { resp ->
            if (!resp.status.isSuccess()) error("HTTP ${resp.status.value}")
            val total = resp.contentLength() ?: resolved.sizeBytes
            val ch = resp.bodyAsChannel()
            val buf = ByteArray(16 * 1024)
            var got = 0L
            FileOutputStream(part).use { out ->
                while (!ch.isClosedForRead) {
                    val n = ch.readAvailable(buf, 0, buf.size)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    got += n
                    if (total > 0L) onProgress((got.toFloat() / total).coerceIn(0f, 1f))
                }
            }
            check(resp.contentLength().let { it == null || it == got }) { "The download was cut short" }
        }
        check(part.renameTo(dest)) { "Could not save the download" }
    } finally {
        part.delete()
    }
    downloader.refreshLeftoverApkCount()
    dest
}
