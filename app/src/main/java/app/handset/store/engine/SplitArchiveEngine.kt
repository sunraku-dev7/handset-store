package app.handset.store.engine

import android.content.Context
import android.os.Build
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipFile

/** Picks and stages the APKs a device needs from .apks, .apkm, .xapk and plain .apk files. */
object SplitArchiveEngine {

    private val densities = mapOf(
        "ldpi" to 120, "mdpi" to 160, "tvdpi" to 213, "hdpi" to 240,
        "xhdpi" to 320, "xxhdpi" to 480, "xxxhdpi" to 640,
    )
    private val abis = setOf("arm64_v8a", "armeabi_v7a", "armeabi", "x86_64", "x86")
    private val localeShape = Regex("""[a-z]{2,3}(_r?([A-Z]{2}|\d{3}))?""")
    private val configName = Regex("""^(.*?)config\.([A-Za-z0-9_-]+)\.apk$""")

    // bundletool .apks: splits/<module>-<qualifier>.apk
    private val bundletoolName = Regex("""^splits/([A-Za-z0-9_]+)-([A-Za-z0-9_-]+)\.apk$""")

    private val packageExtensions = setOf("apk", "xapk", "apkm", "apks", "apkb", "zip")

    fun isSingleApkFile(fileName: String): Boolean =
        fileName.substringAfterLast('.', "").lowercase(Locale.ROOT) == "apk"

    fun isSupportedPackageFile(fileName: String): Boolean =
        fileName.substringAfterLast('.', "").lowercase(Locale.ROOT) in packageExtensions

    private class Split(val entry: String, val module: String, val qualifier: String?)

    private fun parse(entry: String): Split {
        bundletoolName.find(entry)?.let { m ->
            val (module, rawQualifier) = m.destructured
            val qualifier = rawQualifier.replace('-', '_').takeUnless { it.startsWith("master") }
            return Split(entry, module, qualifier)
        }
        configName.find(entry.substringAfterLast('/'))?.let { m ->
            val (module, rawQualifier) = m.destructured
            return Split(entry, module.removeSuffix("."), rawQualifier.replace('-', '_'))
        }
        return Split(entry, entry, null)
    }

    private fun language(tag: String): String = when (val code = tag.substringBefore('_').substringBefore('-')) {
        "iw" -> "he"
        "in" -> "id"
        "ji" -> "yi"
        else -> code
    }

    /**
     * Returns the entries to install, base first. Each module gets one ABI split, one density
     * split and the splits for the device languages (English when none of them is present).
     */
    fun select(entries: List<String>, deviceAbis: List<String>, dpi: Int, languages: List<String>): List<String> {
        var apks = entries.filter { it.endsWith(".apk", ignoreCase = true) }
        if (apks.any { it.startsWith("splits/") }) apks = apks.filter { it.startsWith("splits/") }

        val splits = apks.map(::parse)
        val keep = splits.filter { it.qualifier == null }.toMutableList()
        val wantedAbis = deviceAbis.map { it.replace('-', '_') }
        val wantedLanguages = languages.map { language(it) }.toSet()

        splits.filter { it.qualifier != null }.groupBy { it.module }.forEach { (_, group) ->
            val abiSplits = group.filter { it.qualifier in abis }
            if (abiSplits.isNotEmpty()) {
                keep += wantedAbis.firstNotNullOfOrNull { abi -> abiSplits.find { it.qualifier == abi } }
                    ?: error("This package has no build for ${deviceAbis.firstOrNull()}")
            }
            val dpiSplits = group.filter { it.qualifier in densities }.sortedBy { densities.getValue(it.qualifier!!) }
            if (dpiSplits.isNotEmpty()) {
                keep += dpiSplits.firstOrNull { densities.getValue(it.qualifier!!) >= dpi } ?: dpiSplits.last()
            }
            val others = group - abiSplits.toSet() - dpiSplits.toSet()
            val locales = others.filter { localeShape.matches(it.qualifier!!) }
            val matching = locales.filter { language(it.qualifier!!) in wantedLanguages }
            keep += matching.ifEmpty { locales.filter { language(it.qualifier!!) == "en" } }
            keep += others - locales.toSet()
        }

        return keep.sortedBy { split ->
            val leaf = split.entry.substringAfterLast('/')
            when {
                split.qualifier != null -> 2
                leaf == "base.apk" || leaf.startsWith("base-master") -> 0
                else -> 1
            }
        }.map { it.entry }
    }

    /** Entries listed by an .xapk manifest.json, base first. Null when there is no such list. */
    fun manifestEntries(manifestJson: String): List<String>? = runCatching {
        Json.parseToJsonElement(manifestJson).jsonObject["split_apks"]?.jsonArray
            ?.map { it.jsonObject }
            ?.sortedBy { if (it["id"]?.jsonPrimitive?.content == "base") 0 else 1 }
            ?.mapNotNull { it["file"]?.jsonPrimitive?.content }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /**
     * Runs [block] with the APKs to install. Extracted files live in a temporary session
     * directory that is deleted when the block returns or throws.
     */
    inline fun <T> withApks(context: Context, archive: File, block: (List<File>) -> T): T {
        val session = File(context.cacheDir, "install_sessions/${UUID.randomUUID()}")
        try {
            return block(stage(context, archive, session))
        } finally {
            session.deleteRecursively()
        }
    }

    fun stage(context: Context, archive: File, session: File): List<File> {
        sweepOldSessions(session.parentFile)
        val zip = runCatching { ZipFile(archive) }.getOrNull() ?: return listOf(archive)
        zip.use {
            // A manifest at the root means this is already a single APK, whatever its name is.
            if (zip.getEntry("AndroidManifest.xml") != null) return listOf(archive)

            val listed = zip.getEntry("manifest.json")
                ?.let { entry -> manifestEntries(zip.getInputStream(entry).bufferedReader().readText()) }
            val names = listed ?: zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList()
            val chosen = select(
                entries = names,
                deviceAbis = Build.SUPPORTED_ABIS.toList(),
                dpi = context.resources.displayMetrics.densityDpi,
                languages = context.resources.configuration.locales.toLanguageList(),
            )
            check(chosen.isNotEmpty()) { "No Android APK files found inside ${archive.name}" }

            session.mkdirs()
            return chosen.mapIndexed { index, name ->
                val entry = zip.getEntry(name) ?: error("$name is missing from ${archive.name}")
                // Output names are generated here, so entry names cannot escape the session directory.
                val target = File(session, "$index.apk")
                zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                target
            }
        }
    }

    private fun android.os.LocaleList.toLanguageList(): List<String> =
        (0 until size()).map { get(it).language.lowercase(Locale.ROOT) }

    private fun sweepOldSessions(root: File?) {
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000L
        root?.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
    }
}
