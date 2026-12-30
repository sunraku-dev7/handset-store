package app.handset.store.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

private const val CONNECTIONS = 8
private const val MIN_PIECE = 1L * 1024 * 1024
private const val MAX_PIECE = 8L * 1024 * 1024

/** Small enough that a slow connection never holds the last big part of a file, each as first and last byte. */
internal fun piecesOf(length: Long): List<LongRange> {
    val size = (length / (CONNECTIONS * 8)).coerceIn(MIN_PIECE, MAX_PIECE)
    return (0 until length step size).map { it..minOf(it + size, length) - 1 }
}

/**
 * Fetches a file in pieces over several connections. Whichever connection is free takes the next piece.
 * [client] must not use HTTP/2, which would put all of them on one connection.
 */
internal suspend fun downloadPieces(
    client: OkHttpClient,
    url: String,
    dest: File,
    length: Long,
    onProgress: (Long, Long) -> Unit,
) = coroutineScope {
    RandomAccessFile(dest, "rw").use { it.setLength(length) }
    val pieces = piecesOf(length)
    val next = AtomicInteger(0)
    val received = AtomicLong(0L)
    List(minOf(CONNECTIONS, pieces.size)) {
        async(Dispatchers.IO) {
            val buffer = ByteArray(128 * 1024)
            RandomAccessFile(dest, "rw").use { file ->
                while (true) {
                    val piece = pieces.getOrNull(next.getAndIncrement()) ?: break
                    resumeUntilComplete(piece.last - piece.first + 1) { done, onBytes ->
                        val request = Request.Builder()
                            .url(url)
                            .header("User-Agent", "Handset-Store/1.0")
                            .header("Accept-Encoding", "identity")
                            .header("Range", "bytes=${piece.first + done}-${piece.last}")
                            .build()
                        client.newCall(request).execute().use { response ->
                            if (response.code == 408 || response.code == 429 || response.code >= 500) {
                                throw IOException("HTTP ${response.code} downloading APK")
                            }
                            if (response.code == 403 || response.code == 404 || response.code == 410) {
                                throw ApkDownloadManager.HttpDownloadStatusException(response.code, "HTTP ${response.code} downloading APK")
                            }
                            if (response.code != 206) error("Range request not honoured (HTTP ${response.code})")
                            var left = piece.last - piece.first + 1 - done
                            file.seek(piece.first + done)
                            val input = (response.body ?: error("Empty response body")).byteStream()
                            // Never past its own piece, whatever the server sends.
                            while (left > 0) {
                                ensureActive()
                                val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                                if (read <= 0) break
                                file.write(buffer, 0, read)
                                left -= read
                                onBytes(read)
                                onProgress(received.addAndGet(read.toLong()), length)
                            }
                        }
                    }
                }
            }
        }
    }.awaitAll()
    onProgress(length, length)
}
