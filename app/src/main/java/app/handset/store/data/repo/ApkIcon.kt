package app.handset.store.data.repo

import android.content.Context
import android.content.res.Resources
import android.content.res.XmlResourceParser
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.net.Uri
import android.util.TypedValue
import androidx.core.content.res.ResourcesCompat
import app.handset.store.data.network.HttpClientProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The icon inside an APK on the web, for projects that keep no picture of it anywhere else. Only the few
 * files the icon is made of are downloaded. They go into a small APK that Android itself then reads.
 */
object ApkIcon {
    private const val MOST_BYTES = 12L * 1024 * 1024
    private const val SIZE = 384
    private const val SHARPEST = 640

    /** A picture file in the cache, or null when the server hands over whole files only or the icon cannot be drawn. */
    suspend fun read(context: Context, url: String): Uri? = try {
        runInterruptible(Dispatchers.IO) {
            val icon = draw(context, RemoteZip(url)) ?: return@runInterruptible null
            val file = File(context.cacheDir, "apk-icon-${url.hashCode()}.webp")
            @Suppress("DEPRECATION")
            file.outputStream().use { icon.compress(Bitmap.CompressFormat.WEBP, 92, it) }
            Uri.fromFile(file)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun draw(context: Context, apk: RemoteZip): Bitmap? {
        val parts = linkedMapOf<String, ByteArray>()
        for (name in listOf("AndroidManifest.xml", "resources.arsc")) parts[name] = apk.read(name) ?: return null
        val folder = File(context.cacheDir, "apk-icon").apply { deleteRecursively(); mkdirs() }
        try {
            var icon = 0
            var resources: Resources? = null
            // Each round finds files the last ones point to: the icon, its layers, and what those are made of.
            for (round in 0 until 6) {
                val file = File(folder, "$round.apk").apply { writeBytes(zipOf(parts)) }
                val about = context.packageManager.getPackageArchiveInfo(file.path, 0)?.applicationInfo ?: return null
                about.sourceDir = file.path
                about.publicSourceDir = file.path
                icon = about.icon
                if (icon == 0) return null
                resources = context.packageManager.getResourcesForApplication(about)
                val missing = filesOf(resources, icon).filter { it !in parts }
                if (missing.isEmpty()) break
                missing.forEach { parts[it] = apk.read(it) ?: return null }
            }
            val drawable = ResourcesCompat.getDrawableForDensity(resources ?: return null, icon, SHARPEST, null) ?: return null
            val picture = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            // An adaptive icon is drawn half as large again and cut to the middle, as launchers do.
            val spill = if (drawable is AdaptiveIconDrawable) SIZE / 4 else 0
            val canvas = Canvas(picture)
            if (drawable is AdaptiveIconDrawable) {
                listOfNotNull(drawable.background, drawable.foreground).forEach {
                    it.setBounds(-spill, -spill, SIZE + spill, SIZE + spill)
                    it.draw(canvas)
                }
            } else {
                drawable.setBounds(0, 0, SIZE, SIZE)
                drawable.draw(canvas)
            }
            return picture
        } finally {
            folder.deleteRecursively()
        }
    }

    /** The files [id] is made of, as far as the parts at hand can tell. */
    private fun filesOf(resources: Resources, id: Int): Set<String> {
        val files = linkedSetOf<String>()
        val seen = hashSetOf<Int>()
        fun visit(next: Int) {
            // 0x01 is Android's own.
            if (next ushr 24 in 0..1 || !seen.add(next)) return
            val value = TypedValue()
            runCatching { resources.getValueForDensity(next, SHARPEST, value, true) }.getOrElse { return }
            val path = value.string?.toString()?.takeIf { value.type == TypedValue.TYPE_STRING && '/' in it } ?: return
            files += path
            if (!path.endsWith(".xml")) return
            runCatching {
                resources.assets.openXmlResourceParser(value.assetCookie, path).use { xml -> references(xml).forEach(::visit) }
            }
        }
        visit(id)
        return files
    }

    private fun references(xml: XmlResourceParser): List<Int> = buildList {
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType != XmlPullParser.START_TAG) continue
            for (i in 0 until xml.attributeCount) xml.getAttributeResourceValue(i, 0).takeIf { it != 0 }?.let(::add)
        }
    }

    /** Files stored as they are, each starting on a multiple of four, which Android asks of resources.arsc. */
    internal fun zipOf(parts: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            var at = 0
            parts.forEach { (name, bytes) ->
                val start = at + 30 + name.toByteArray().size
                val gap = (4 - start % 4) % 4
                zip.putNextEntry(
                    ZipEntry(name).apply {
                        method = ZipEntry.STORED
                        size = bytes.size.toLong()
                        compressedSize = size
                        crc = CRC32().apply { update(bytes) }.value
                        extra = ByteArray(gap)
                    },
                )
                zip.write(bytes)
                zip.closeEntry()
                at = start + gap + bytes.size
            }
        }
        return out.toByteArray()
    }

    /** A zip file on the web, read piece by piece. */
    internal class RemoteZip(private val size: Long, private val fetch: (from: Long, until: Long) -> ByteArray) {
        constructor(url: String) : this(sizeOf(url), { from, until -> piece(url, from, until) })

        private class Entry(val packed: Boolean, val length: Int, val full: Int, val at: Long)

        private var spent = 0L

        private fun get(from: Long, until: Long): ByteBuffer {
            spent += until - from
            check(spent <= MOST_BYTES) { "Too much to download for an icon" }
            return ByteBuffer.wrap(fetch(from, until)).order(ByteOrder.LITTLE_ENDIAN)
        }

        private val entries: Map<String, Entry> by lazy {
            val tailAt = maxOf(0, size - 66_000)
            val tail = get(tailAt, size)
            val end = (tail.limit() - 22 downTo 0).firstOrNull { tail.getInt(it) == 0x06054b50 } ?: error("Not a zip file")
            val listSize = tail.getInt(end + 12)
            val listAt = tail.getInt(end + 16).toLong() and 0xffffffffL
            check(listSize in 1..(4 * 1024 * 1024) && listAt + listSize <= size) { "Not a zip file" }
            val list = if (listAt >= tailAt) tail.duplicate().order(ByteOrder.LITTLE_ENDIAN).apply { position((listAt - tailAt).toInt()) }.slice().order(ByteOrder.LITTLE_ENDIAN) else get(listAt, listAt + listSize)
            buildMap {
                var at = 0
                while (at + 46 <= listSize && list.getInt(at) == 0x02014b50) {
                    val nameSize = list.getShort(at + 28).toInt() and 0xffff
                    val name = ByteArray(nameSize) { list.get(at + 46 + it) }.decodeToString()
                    put(name, Entry(list.getShort(at + 10).toInt() == 8, list.getInt(at + 20), list.getInt(at + 24), list.getInt(at + 42).toLong() and 0xffffffffL))
                    at += 46 + nameSize + (list.getShort(at + 30).toInt() and 0xffff) + (list.getShort(at + 32).toInt() and 0xffff)
                }
            }
        }

        fun read(name: String): ByteArray? {
            val entry = entries[name] ?: return null
            check(entry.length in 0..MOST_BYTES.toInt() && entry.full in 0..(4 * MOST_BYTES.toInt())) { "Too large for an icon" }
            // How long the heading is stands in the heading itself.
            val head = get(entry.at, entry.at + 30)
            val from = entry.at + 30 + (head.getShort(26).toInt() and 0xffff) + (head.getShort(28).toInt() and 0xffff)
            val bytes = get(from, from + entry.length).array()
            if (!entry.packed) return bytes
            val inflater = Inflater(true)
            return try {
                inflater.setInput(bytes)
                ByteArray(entry.full).also { full ->
                    var done = 0
                    while (done < full.size) {
                        val more = inflater.inflate(full, done, full.size - done)
                        check(more > 0) { "Broken zip file" }
                        done += more
                    }
                }
            } finally {
                inflater.end()
            }
        }
    }

    private fun ask(url: String, from: Long, last: Long) = HttpClientProvider.downloadOkHttpClient.newCall(
        Request.Builder().url(url).header("Range", "bytes=$from-$last").header("Accept-Encoding", "identity").build(),
    ).execute()

    private fun sizeOf(url: String): Long = ask(url, 0, 0).use { answer ->
        check(answer.code == 206) { "Whole files only" }
        answer.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: error("Unknown size")
    }

    private fun piece(url: String, from: Long, until: Long): ByteArray {
        if (from == until) return ByteArray(0)
        return ask(url, from, until - 1).use { answer ->
            check(answer.code == 206) { "Whole files only" }
            answer.body.bytes().also { check(it.size.toLong() == until - from) { "Cut short" } }
        }
    }
}
