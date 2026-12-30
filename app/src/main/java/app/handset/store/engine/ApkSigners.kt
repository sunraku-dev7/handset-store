package app.handset.store.engine

import app.handset.store.data.network.HttpClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.Request
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Who signed an APK on a server, read from the few kilobytes that say so. Android only updates an app with a file
 * signed by the same key, so this tells whether a project's files fit the copy on the phone before anything is offered.
 */
object ApkSigners {
    private const val TAIL = 64 * 1024 + 22
    // Nearly every signing block is smaller than this, so it comes along with its last bytes.
    private const val BLOCK = 16 * 1024
    private const val MOST = 4 * 1024 * 1024
    private const val END = 0x06054b50
    private val magic = "APK Sig Block 42".encodeToByteArray()
    // Signature schemes 2, 3 and 3.1. Their first fields are laid out the same way.
    private val schemes = setOf(0x7109871a, 0xf05368c0.toInt(), 0x1b93ad61)

    /** SHA-256 of each certificate, or nothing when the file cannot be read in parts or carries only the oldest signature. */
    suspend fun of(url: String): Set<String> = runInterruptible(Dispatchers.IO) {
        val start = part(url, 0, 0)
        read(start.size) { first, last -> part(start.address, first, last).bytes }
    }

    internal fun read(size: Long, part: (first: Long, last: Long) -> ByteArray): Set<String> {
        val tailStart = maxOf(0, size - TAIL)
        val tail = part(tailStart, size - 1)
        val directory = directoryStart(tail) ?: return emptySet()
        if (directory < 32 || directory > size) return emptySet()
        // In a small file the block is in the part already read.
        val from = if (directory - BLOCK >= tailStart) tailStart else maxOf(0, directory - BLOCK)
        val before = if (from == tailStart) tail.copyOf((directory - from).toInt()) else part(from, directory - 1)
        // The block ends where the directory starts, with its own length and name last.
        if (before.size < 24) return emptySet()
        val foot = little(before.copyOfRange(before.size - 24, before.size))
        val length = foot.long
        if (!foot.array().copyOfRange(8, 24).contentEquals(magic) || length !in 24..MOST || length > directory) return emptySet()
        return inBlock(if (length <= before.size) before.copyOfRange(before.size - length.toInt(), before.size - 24) else part(directory - length, directory - 25))
    }

    /** [address] is where the link led to, so the next part does not have to follow it again. */
    private class Part(val bytes: ByteArray, val size: Long, val address: String)

    private fun part(url: String, first: Long, last: Long): Part {
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity").header("Range", "bytes=$first-$last").build()
        return HttpClientProvider.downloadOkHttpClient.newCall(request).execute().use { response ->
            check(response.code == 206) { "HTTP ${response.code}" }
            val bytes = ByteArray((last - first + 1).toInt())
            java.io.DataInputStream(response.body.byteStream()).readFully(bytes)
            val size = response.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: error("No file size")
            Part(bytes, size, response.request.url.toString())
        }
    }

    internal fun directoryStart(tail: ByteArray): Long? {
        val data = little(tail)
        val end = (tail.size - 22 downTo 0).firstOrNull { data.getInt(it) == END } ?: return null
        return data.getInt(end + 16).toLong() and 0xffffffffL
    }

    /** [block] is a list of numbered parts, each with its length in front. */
    internal fun inBlock(block: ByteArray): Set<String> {
        val data = little(block)
        val found = HashSet<String>()
        while (data.remaining() >= 12) {
            val length = data.long
            if (length < 4 || length > data.remaining()) break
            val part = data.slice().order(ByteOrder.LITTLE_ENDIAN).apply { limit(length.toInt()) }
            if (part.int in schemes) {
                val signers = next(part)
                while (signers.hasRemaining()) {
                    val signed = next(next(signers))
                    next(signed) // The checksums of the contents.
                    val certificate = next(next(signed))
                    val bytes = ByteArray(certificate.remaining()).also(certificate::get)
                    found += MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                }
            }
            data.position(data.position() + length.toInt())
        }
        return found
    }

    private fun little(bytes: ByteArray): ByteBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    private fun next(from: ByteBuffer): ByteBuffer {
        val length = from.int
        require(length in 0..from.remaining()) { "Damaged signature" }
        val inner = from.slice().order(ByteOrder.LITTLE_ENDIAN).apply { limit(length) }
        from.position(from.position() + length)
        return inner
    }
}
