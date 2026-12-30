package app.handset.store.engine

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TreeMap
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Code from another company inside an app, and what that company gets out of it. */
data class Tracker(val name: String, val purpose: String)

/** Something an app may ask for. [new] when the copy on the phone does not ask for it yet. */
data class Ask(val words: String, val personal: Boolean, val new: Boolean)

data class ApkReport(
    val packageName: String,
    val version: String,
    val needsAndroid: Int,
    val madeForAndroid: Int,
    val trackers: List<Tracker>,
    val asks: List<Ask>,
    val builtWith: List<String>,
    /** Empty when the app has no code for one kind of processor and so runs on all of them. */
    val processors: List<String>,
    val fitsThisPhone: Boolean,
    /** False when it breaks on phones with 16 KB memory pages, null when that cannot matter. */
    val largePages: Boolean?,
    /** Largest first. */
    val weight: List<Pair<String, Long>>,
    val signer: String?,
    val testBuild: Boolean,
)

/** Reads an APK on the phone. Nothing is sent anywhere. */
object ApkReader {

    // The package names these companies give their own kits.
    private val trackers: TreeMap<String, Tracker> = TreeMap<String, Tracker>().apply {
        fun kits(purpose: String, vararg names: String) = names.forEach { line ->
            val (name, packages) = line.split(": ")
            packages.split(' ').forEach { put(it.replace('.', '/'), Tracker(name, purpose)) }
        }
        kits(
            "Counts what you do",
            "Adobe: com.adobe.marketing.mobile com.adobe.mobile",
            "Amplitude: com.amplitude",
            "AppMetrica: com.yandex.metrica io.appmetrica",
            "Clarity: com.microsoft.clarity",
            "Comscore: com.comscore",
            "Facebook: com.facebook.appevents",
            "Firebase Analytics: com.google.firebase.analytics com.google.android.gms.measurement",
            "Flurry: com.flurry",
            "Google Analytics: com.google.android.gms.analytics com.google.android.gms.tagmanager",
            "Hotjar: com.hotjar",
            "Matomo: org.matomo",
            "Mixpanel: com.mixpanel",
            "PostHog: com.posthog",
            "Segment: com.segment.analytics",
        )
        kits(
            "Shows ads",
            "Amazon Ads: com.amazon.device.ads",
            "AppLovin: com.applovin",
            "Criteo: com.criteo",
            "Digital Turbine: com.fyber",
            "Google Ads: com.google.android.gms.ads com.google.ads",
            "InMobi: com.inmobi",
            "ironSource: com.ironsource",
            "Meta Ads: com.facebook.ads",
            "Mintegral: com.mbridge",
            "Pangle: com.bytedance.sdk.openadsdk",
            "Smaato: com.smaato",
            "Start.io: com.startapp",
            "Unity Ads: com.unity3d.ads",
            "Vungle: com.vungle",
        )
        kits(
            "Sees which ad brought you",
            "Adjust: com.adjust.sdk",
            "AppsFlyer: com.appsflyer",
            "Branch: io.branch",
            "Kochava: com.kochava",
            "Singular: com.singular.sdk",
            "Tenjin: com.tenjin",
        )
        kits(
            "Reports crashes and speed",
            "Bugsnag: com.bugsnag",
            "Crashlytics: com.google.firebase.crashlytics com.crashlytics",
            "Datadog: com.datadog",
            "Dynatrace: com.dynatrace",
            "Embrace: io.embrace",
            "Firebase Performance: com.google.firebase.perf",
            "Instabug: com.instabug",
            "New Relic: com.newrelic",
            "Sentry: io.sentry",
        )
        kits(
            "Sends you marketing messages",
            "Airship: com.urbanairship",
            "Braze: com.braze com.appboy",
            "CleverTap: com.clevertap",
            "Iterable: com.iterable",
            "MoEngage: com.moengage",
            "OneSignal: com.onesignal",
        )
    }

    /** The kits [classes] come from, by name. Classes are written like `com/example/Main`. */
    fun trackersAmong(classes: Iterable<String>): List<Tracker> = classes.mapNotNullTo(HashSet()) { name ->
        // No kit's package is inside another's, so the nearest name before this one is the only candidate.
        trackers.floorEntry(name)?.takeIf { name.startsWith(it.key + "/") }?.value
    }.sortedWith(compareBy({ it.purpose }, { it.name.lowercase() }))

    /** The kits inside an app on this phone, or null when it cannot be read. */
    fun trackersIn(context: Context, packageName: String): List<Tracker>? = runCatching {
        val app = context.packageManager.getApplicationInfo(packageName, 0)
        trackersAmong((listOf(app.sourceDir) + app.splitSourceDirs.orEmpty()).flatMap { path -> ZipFile(path).use(::classes) })
    }.getOrNull()

    private val dex = Regex("classes[0-9]*\\.dex")

    // shortcut: a dex file is read whole, so one over 64 MB is left out. Read it in pieces if apps start to ship them.
    private const val LARGEST_DEX = 64L * 1024 * 1024

    private fun classes(zip: ZipFile): List<String> = zip.entries().asSequence()
        .filter { it.size <= LARGEST_DEX && dex.matches(it.name) }.toList()
        .flatMap { entry -> definedClasses(zip.getInputStream(entry).use(InputStream::readBytes)) }

    /** Names of the classes in a dex file, following the table its header points to. */
    internal fun definedClasses(file: ByteArray): List<String> = runCatching {
        val data = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        check(file.decodeToString(0, 4) == "dex\n")
        val strings = data.getInt(60)
        val types = data.getInt(68)
        val table = data.getInt(100)
        (0 until data.getInt(96)).map { row ->
            data.position(data.getInt(strings + 4 * data.getInt(types + 4 * data.getInt(table + 32 * row))))
            while (data.get() < 0) Unit // The length in front of the text ends with the first byte below 128.
            val from = data.position()
            val to = (from until file.size).first { file[it] == 0.toByte() }
            file.decodeToString(from, to).removeSurrounding("L", ";")
        }
    }.getOrDefault(emptyList())

    private const val LARGE_PAGE = 16 * 1024L
    private const val ELF = 0x7f454c46
    private const val PART_IN_MEMORY = 1

    /** How finely a native library can be placed in memory, from the start of the file. Null when that is not a library. */
    internal fun placement(start: ByteArray): Long? = runCatching {
        val data = ByteBuffer.wrap(start)
        if (data.getInt(0) != ELF) return null
        if (start[5].toInt() == 1) data.order(ByteOrder.LITTLE_ENDIAN)
        // Only 64-bit libraries are asked about: 32-bit code never runs with large pages.
        val table = data.getLong(32).toInt()
        val row = data.getShort(54).toInt()
        List(data.getShort(56).toInt()) { table + it * row }
            .filter { data.getInt(it) == PART_IN_MEMORY }
            .minOf { data.getLong(it + 48) }
    }.getOrNull()

    /** A file only this toolkit ships, with the name people know it by. */
    private val toolkits = listOf(
        ".NET" to Regex("lib/.+/libmono(droid|sgen-2\\.0)\\.so"),
        "Capacitor" to Regex("assets/capacitor\\.config\\.json"),
        "Compose" to Regex("META-INF/androidx\\.compose\\.runtime_.+\\.version"),
        "Cordova" to Regex("assets/www/cordova\\.js"),
        "Flutter" to Regex("lib/.+/libflutter\\.so"),
        "Godot" to Regex("lib/.+/libgodot_android\\.so"),
        "Kotlin" to Regex("kotlin/.+\\.kotlin_builtins"),
        "Python" to Regex("lib/.+/libpython3.*\\.so"),
        "Qt" to Regex("lib/.+/libQt[56]Core.*\\.so"),
        "React Native" to Regex("lib/.+/libreactnative(jni)?\\.so|assets/index\\.android\\.bundle"),
        "Unity" to Regex("lib/.+/libunity\\.so"),
        "Unreal" to Regex("lib/.+/lib(UE4|Unreal)\\.so"),
    )

    /** What a file in the APK is for. */
    private fun use(path: String): String = when (path.substringBefore('/').substringAfterLast('.')) {
        "dex" -> "App code"
        "lib" -> "Code for the processor"
        "res", "arsc" -> "Pictures and layouts"
        "assets" -> "Files it brings along"
        else -> "Everything else"
    }

    fun read(context: Context, apk: File): ApkReport? = runCatching {
        val phone = context.packageManager
        val info = phone.getPackageArchiveInfo(apk.path, PackageManager.GET_PERMISSIONS) ?: return null
        val app = info.applicationInfo ?: return null
        val before = runCatching { phone.getPackageInfo(info.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet() }.getOrNull()

        ZipFile(apk).use { zip ->
            val files = zip.entries().asSequence().filterNot(ZipEntry::isDirectory).toList()
            val libraries = files.filter { it.name.startsWith("lib/") && it.name.endsWith(".so") }
            val processors = libraries.map { it.name.split('/')[1] }.distinct().sortedByDescending { "64" in it }
            val placements = libraries.filter { "64" in it.name.split('/')[1] }
                .mapNotNull { entry -> zip.getInputStream(entry).use { placement(it.start()) } }
            ApkReport(
                packageName = info.packageName,
                version = info.versionName.orEmpty(),
                needsAndroid = app.minSdkVersion,
                madeForAndroid = app.targetSdkVersion,
                trackers = trackersAmong(classes(zip)),
                asks = info.requestedPermissions.orEmpty().distinct()
                    .mapNotNull { ask(phone, it, new = before != null && it !in before) }
                    .distinctBy { it.words }
                    .sortedWith(compareByDescending<Ask> { it.new }.thenByDescending { it.personal }.thenBy { it.words }),
                builtWith = toolkits.filter { (_, sign) -> files.any { sign.matches(it.name) } }.map { it.first },
                processors = processors,
                fitsThisPhone = processors.isEmpty() || processors.any(Build.SUPPORTED_ABIS::contains),
                largePages = if (placements.isEmpty()) null else placements.min() >= LARGE_PAGE,
                weight = files.groupingBy { use(it.name) }.fold(0L) { sum, file -> sum + maxOf(0, file.compressedSize) }
                    .toList().sortedByDescending { it.second },
                signer = SignatureVerifier.extractApkSha256(context, apk),
                testBuild = app.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            )
        }
    }.getOrNull()

    /** Enough of a library to hold the table [placement] reads. */
    private fun InputStream.start(): ByteArray = ByteArray(8 * 1024).also { DataInputStream(this).runCatching { readFully(it) } }

    private const val SEES_ALL_APPS = "android.permission.QUERY_ALL_PACKAGES"

    @Suppress("DEPRECATION")
    private fun ask(phone: PackageManager, id: String, new: Boolean): Ask? {
        // Android describes its own permissions, in the phone's language.
        val known = runCatching { phone.getPermissionInfo(id, 0) }.getOrNull()
        // Apps also make up names of their own to talk to each other. Those say nothing to a person.
        if (known == null && !id.startsWith("android.permission.")) return null
        val words = known?.loadLabel(phone)?.toString()?.takeIf { it != id } ?: plain(id)
        val level = known?.protectionLevel ?: PermissionInfo.PROTECTION_NORMAL
        val asksYou = level and PermissionInfo.PROTECTION_MASK_BASE == PermissionInfo.PROTECTION_DANGEROUS
        // Special access, such as drawing over other apps, has its own page in the phone's settings.
        val special = level and PermissionInfo.PROTECTION_FLAG_APPOP != 0
        return Ask(words.replaceFirstChar(Char::titlecase), asksYou || special || id == SEES_ALL_APPS, new)
    }

    /** `com.example.permission.READ_NOTES` becomes "read notes". */
    internal fun plain(id: String): String = id.substringAfterLast('.').split('_').joinToString(" ").lowercase()

    // Android 5.0 is 21. Every number after it is one version, except 12L.
    private val versions = listOf("5.0", "5.1", "6", "7.0", "7.1", "8.0", "8.1", "9", "10", "11", "12", "12L")

    /** The name people know a version of Android by. */
    fun androidVersion(api: Int): String = when {
        api < 21 -> "4"
        else -> versions.getOrNull(api - 21) ?: "${api - 20}"
    }
}
