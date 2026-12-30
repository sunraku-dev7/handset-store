package app.handset.store.data.catalog

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest
import java.util.TreeMap

/**
 * Keeps the phone's copy of the catalog current. `catalog-pipeline/FORMAT.md` describes the files.
 *
 * `now.json` names the catalog by its SHA-256. A phone that already holds that hash is done. One that is a
 * little behind takes only the steps in between, and anything else takes the whole file. Whatever arrives must
 * hash to the promised name before it replaces what the phone has.
 */
class Shelf(
    private val folder: File,
    private val json: Json,
    private val bundled: () -> ByteArray,
    private val read: suspend (path: String) -> ByteArray,
) {
    @Serializable
    data class Now(
        val format: Int,
        val made: String,
        val hash: String,
        val bytes: Long = 0L,
        val steps: List<Step> = emptyList(),
    )

    @Serializable
    data class Step(val from: String, val to: String, val bytes: Long = 0L)

    private val bodyFile get() = File(folder, "shelf.json")
    private val madeFile get() = File(folder, "shelf.made")

    /** False until a published catalog has arrived. Whatever list the app shows before that came from somewhere else. */
    val started: Boolean get() = bodyFile.isFile && madeFile.isFile

    /** What the phone holds now, which is the catalog shipped with the app until one has arrived. */
    fun copy(): ByteArray = held().first

    suspend fun refresh(): ByteArray = lock.withLock {
        val (held, made) = held()
        val now = json.decodeFromString<Now>(read("shelf/now.json").decodeToString())
        check(now.format == FORMAT) { "Catalog format ${now.format} needs a newer app" }
        val hash = sha256(held)
        // A mirror that lags behind must not take the phone back in time.
        if (now.hash == hash || now.made <= made) return@withLock held
        val fresh = runCatching { follow(held, hash, now) }.getOrNull()
            ?: read("shelf/all-${now.hash.take(NAME)}.json").also {
                check(sha256(it) == now.hash) { "The downloaded catalog is damaged" }
            }
        save(fresh, now.made)
        fresh
    }

    private fun held(): Pair<ByteArray, String> = runCatching { bodyFile.readBytes() to madeFile.readText() }
        .getOrNull()?.takeIf { it.first.isNotEmpty() } ?: (bundled() to "")

    private suspend fun follow(held: ByteArray, hash: String, now: Now): ByteArray? {
        val first = now.steps.indexOfFirst { it.from == hash }
        if (first < 0) return null
        val steps = now.steps.drop(first)
        if (steps.sumOf { it.bytes } >= now.bytes) return null
        var records = json.parseToJsonElement(held.decodeToString()).jsonArray
        for (step in steps) {
            val change = read("shelf/step-${step.from.take(NAME)}-${step.to.take(NAME)}.json").decodeToString()
            records = apply(records, json.parseToJsonElement(change).jsonObject)
        }
        return records.toString().encodeToByteArray().takeIf { sha256(it) == now.hash }
    }

    private fun save(body: ByteArray, made: String) {
        // Without its date the copy counts as unread, so a write cut short is simply fetched again.
        madeFile.delete()
        val temp = File(folder, "shelf.tmp")
        temp.writeBytes(body)
        if (!temp.renameTo(bodyFile)) bodyFile.writeBytes(body)
        madeFile.writeText(made)
    }

    companion object {
        const val FORMAT = 1
        private const val NAME = 16

        // The background check and the open app share the same files.
        private val lock = Mutex()

        /** Same order and spacing as `shelf_text` in build_catalog.py, so both sides get the same hash. */
        internal fun apply(records: JsonArray, step: JsonObject): JsonArray {
            val gone = step.getValue("gone").jsonArray.mapTo(HashSet()) { it.jsonPrimitive.content }
            val apps = TreeMap<String, JsonElement>()
            for (record in records) {
                val id = record.jsonObject.getValue("id").jsonPrimitive.content
                if (id !in gone) apps[id] = record
            }
            for ((id, fields) in step.getValue("set").jsonObject) {
                val merged = TreeMap<String, JsonElement>(apps[id]?.jsonObject.orEmpty())
                for ((name, value) in fields.jsonObject) if (value is JsonNull) merged.remove(name) else merged[name] = value
                apps[id] = JsonObject(merged)
            }
            return JsonArray(apps.values.toList())
        }

        internal fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
