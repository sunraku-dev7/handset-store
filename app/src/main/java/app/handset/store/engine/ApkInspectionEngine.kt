package app.handset.store.engine

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipFile

data class SdkMatch(val name: String, val category: String)

data class PermissionAudit(val name: String, val sensitive: Boolean, val added: Boolean)

data class PackageAuditReport(
    val packageName: String,
    val versionName: String,
    val minSdk: Int,
    val targetSdk: Int,
    val toolkits: List<String>,
    val abis: List<String>,
    val runsOnDevice: Boolean,
    /** Null when the APK has no 64-bit native code, so page size does not matter. */
    val pageSizeReady: Boolean?,
    val sdks: List<SdkMatch>,
    val classCount: Int,
    val sizeByKind: List<Pair<String, Long>>,
    val permissions: List<PermissionAudit>,
    val signerSha256: String?,
    val debugKey: Boolean,
    val debuggable: Boolean,
)

/** Reads an APK on the device. Nothing is uploaded. */
object ApkInspectionEngine {

    private const val PAGE_16K = 16 * 1024L
    private const val MAX_DEX_TOTAL = 128L * 1024 * 1024
    private const val ELF_HEAD_BYTES = 16 * 1024
    private val abis64 = setOf("arm64-v8a", "x86_64")
    private val dexName = Regex("""classes\d*\.dex""")

    // Package prefixes of SDKs that collect analytics, show ads or report crashes.
    private val sdkCatalog: Map<String, SdkMatch> = buildMap {
        fun group(category: String, vararg entries: Pair<String, String>) =
            entries.forEach { (prefix, name) -> put(prefix, SdkMatch(name, category)) }

        group(
            "Ads",
            "com/google/android/gms/ads" to "Google AdMob",
            "com/facebook/ads" to "Meta Audience Network",
            "com/applovin" to "AppLovin",
            "com/unity3d/ads" to "Unity Ads",
            "com/ironsource" to "ironSource",
            "com/vungle" to "Vungle",
            "com/bytedance/sdk/openadsdk" to "Pangle",
            "com/inmobi" to "InMobi",
            "com/mbridge" to "Mintegral",
        )
        group(
            "Analytics",
            "com/google/firebase/analytics" to "Firebase Analytics",
            "com/google/android/gms/analytics" to "Google Analytics",
            "com/google/android/gms/tagmanager" to "Google Tag Manager",
            "com/facebook/appevents" to "Meta App Events",
            "com/amplitude" to "Amplitude",
            "com/mixpanel" to "Mixpanel",
            "com/segment/analytics" to "Segment",
            "com/flurry" to "Flurry",
            "com/posthog" to "PostHog",
            "com/yandex/metrica" to "AppMetrica",
            "org/matomo" to "Matomo",
            "com/microsoft/clarity" to "Microsoft Clarity",
        )
        group(
            "Attribution",
            "com/appsflyer" to "AppsFlyer",
            "com/adjust/sdk" to "Adjust",
            "io/branch" to "Branch",
            "com/kochava" to "Kochava",
        )
        group(
            "Crash and performance",
            "com/google/firebase/crashlytics" to "Firebase Crashlytics",
            "com/google/firebase/perf" to "Firebase Performance",
            "io/sentry" to "Sentry",
            "com/bugsnag" to "Bugsnag",
            "com/instabug" to "Instabug",
            "com/newrelic" to "New Relic",
            "com/datadog" to "Datadog",
        )
        group(
            "Messaging",
            "com/onesignal" to "OneSignal",
            "com/braze" to "Braze",
            "com/clevertap" to "CleverTap",
        )
    }

    private val sensitivePermissions = setOf(
        "BIND_DEVICE_ADMIN", "MANAGE_EXTERNAL_STORAGE", "PACKAGE_USAGE_STATS", "QUERY_ALL_PACKAGES",
        "REQUEST_DELETE_PACKAGES", "REQUEST_INSTALL_PACKAGES", "SYSTEM_ALERT_WINDOW", "WRITE_SETTINGS",
    ).mapTo(HashSet()) { "android.permission.$it" }

    fun matchSdks(classNames: Sequence<String>): List<SdkMatch> {
        val found = LinkedHashSet<SdkMatch>()
        classNames.forEach { name ->
            var slash = name.indexOf('/')
            while (slash > 0) {
                sdkCatalog[name.substring(0, slash)]?.let(found::add)
                slash = name.indexOf('/', slash + 1)
            }
        }
        return found.sortedWith(compareBy({ it.category }, { it.name }))
    }

    /** Names of the classes defined in a dex file, such as `com/example/Main`. */
    fun definedClasses(dex: ByteArray): List<String> = runCatching {
        if (dex.size < 0x70 || String(dex, 0, 3, Charsets.US_ASCII) != "dex") return emptyList()
        val buffer = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN)
        val stringIds = buffer.getInt(0x3C)
        val typeIds = buffer.getInt(0x44)
        val classCount = buffer.getInt(0x60)
        val classDefs = buffer.getInt(0x64)
        List(classCount) { index ->
            val typeIndex = buffer.getInt(classDefs + index * 32)
            val stringIndex = buffer.getInt(typeIds + typeIndex * 4)
            var at = buffer.getInt(stringIds + stringIndex * 4)
            while (dex[at].toInt() and 0x80 != 0) at++ // ULEB128 length
            val start = at + 1
            var end = start
            while (dex[end] != 0.toByte()) end++
            String(dex, start, end - start, Charsets.UTF_8).removePrefix("L").removeSuffix(";")
        }
    }.getOrDefault(emptyList())

    /** Smallest PT_LOAD alignment in an ELF header block, or null when it cannot be read. */
    fun loadAlignment(head: ByteArray): Long? = runCatching {
        if (head.size < 64 || head[0] != 0x7F.toByte() || String(head, 1, 3, Charsets.US_ASCII) != "ELF") {
            return null
        }
        val wide = head[4].toInt() == 2
        val elf = ByteBuffer.wrap(head)
            .order(if (head[5].toInt() == 2) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
        val tableStart = if (wide) elf.getLong(32).toInt() else elf.getInt(28)
        val rowSize = elf.getShort(if (wide) 54 else 42).toInt()
        val rows = elf.getShort(if (wide) 56 else 44).toInt()
        (0 until rows)
            .map { tableStart + it * rowSize }
            .filter { it + rowSize <= head.size && elf.getInt(it) == 1 }
            .minOfOrNull { row -> if (wide) elf.getLong(row + 48) else elf.getInt(row + 28).toLong() }
    }.getOrNull()

    private fun toolkits(entries: Set<String>, libs: Set<String>, classes: List<String>): List<String> {
        fun lib(vararg names: String) = names.any { "lib$it.so" in libs }
        fun entry(prefix: String) = entries.any { it.startsWith(prefix) }
        fun code(prefix: String) = classes.any { it.startsWith(prefix) }
        return listOfNotNull(
            "Flutter".takeIf { lib("flutter") || entry("assets/flutter_assets/") },
            "React Native".takeIf { lib("reactnative", "reactnativejni") || "assets/index.android.bundle" in entries },
            "Unity".takeIf { lib("unity") },
            "Unreal".takeIf { lib("UE4", "Unreal") },
            "Godot".takeIf { lib("godot_android") },
            ".NET".takeIf { lib("monodroid", "monosgen-2.0") },
            "Qt".takeIf { libs.any { it.startsWith("libQt5Core") || it.startsWith("libQt6Core") } },
            "Capacitor".takeIf { "assets/capacitor.config.json" in entries },
            "Cordova".takeIf { "assets/www/cordova.js" in entries },
            "Go".takeIf { lib("gojni") },
            "Jetpack Compose".takeIf { "META-INF/androidx.compose.runtime_runtime.version" in entries || code("androidx/compose/runtime/") },
            "Kotlin".takeIf { entry("kotlin/") || code("kotlin/") },
        )
    }

    fun analyze(context: Context, apk: File): PackageAuditReport? = runCatching {
        val packages = context.packageManager
        val info = archiveInfo(packages, apk) ?: return null
        val application = info.applicationInfo

        val entries = HashSet<String>()
        val libNames = HashSet<String>()
        val libAbis = LinkedHashSet<String>()
        val classes = ArrayList<String>()
        val sizes = HashMap<String, Long>()
        var pageReady: Boolean? = null
        var dexBytes = 0L

        ZipFile(apk).use { zip ->
            zip.entries().asSequence().filterNot { it.isDirectory }.forEach { item ->
                val path = item.name
                entries += path
                sizes.merge(kindOf(path), item.compressedSize.coerceAtLeast(0), Long::plus)
                if (path.startsWith("lib/") && path.endsWith(".so")) {
                    val abi = path.split('/').getOrElse(1) { "" }
                    libAbis += abi
                    libNames += path.substringAfterLast('/')
                    if (abi in abis64) {
                        val align = zip.getInputStream(item).use { loadAlignment(readHead(it)) }
                        pageReady = (pageReady ?: true) && (align == null || align >= PAGE_16K)
                    }
                } else if (dexName.matches(path) && dexBytes + item.size <= MAX_DEX_TOTAL) {
                    dexBytes += item.size
                    classes += definedClasses(zip.getInputStream(item).use { it.readBytes() })
                }
            }
        }

        val installed = runCatching {
            packages.getPackageInfo(info.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions.orEmpty().toSet()
        }.getOrNull()
        val certificate = signingCertificate(info)

        PackageAuditReport(
            packageName = info.packageName.orEmpty(),
            versionName = info.versionName.orEmpty(),
            minSdk = application?.minSdkVersion ?: 0,
            targetSdk = application?.targetSdkVersion ?: 0,
            toolkits = toolkits(entries, libNames, classes),
            abis = libAbis.sortedByDescending { it in abis64 },
            runsOnDevice = libAbis.isEmpty() || libAbis.any { it in Build.SUPPORTED_ABIS },
            pageSizeReady = pageReady,
            sdks = matchSdks(classes.asSequence()),
            classCount = classes.size,
            sizeByKind = sizes.toList().sortedByDescending { it.second },
            permissions = info.requestedPermissions.orEmpty().distinct()
                .map { name ->
                    PermissionAudit(
                        name = name,
                        sensitive = name in sensitivePermissions || isRuntimePermission(packages, name),
                        added = installed != null && name !in installed,
                    )
                }
                .sortedWith(compareBy({ !it.added }, { !it.sensitive }, { it.name })),
            signerSha256 = certificate?.let { bytes ->
                MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { "%02X".format(it) }
            },
            // The debug keystore subject is stored as plain ASCII inside the DER certificate.
            debugKey = certificate?.let { "Android Debug" in String(it, Charsets.ISO_8859_1) } == true,
            debuggable = application != null && application.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
        )
    }.getOrNull()

    private fun kindOf(path: String) = when {
        path.endsWith(".dex") -> "Code"
        path.startsWith("lib/") -> "Native libraries"
        path.startsWith("res/") || path == "resources.arsc" -> "Resources"
        path.startsWith("assets/") -> "Assets"
        else -> "Other"
    }

    private fun readHead(input: InputStream): ByteArray {
        val head = ByteArray(ELF_HEAD_BYTES)
        var filled = 0
        while (filled < head.size) {
            val read = input.read(head, filled, head.size - filled)
            if (read < 0) break
            filled += read
        }
        return head.copyOf(filled)
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(packages: PackageManager, apk: File): PackageInfo? {
        val signatureFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return packages.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_PERMISSIONS or signatureFlag)
    }

    @Suppress("DEPRECATION")
    private fun signingCertificate(info: PackageInfo): ByteArray? {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        }
        return signatures?.firstOrNull()?.toByteArray()
    }

    private fun isRuntimePermission(packages: PackageManager, name: String): Boolean = runCatching {
        @Suppress("DEPRECATION")
        val level = packages.getPermissionInfo(name, 0).protectionLevel
        level and PermissionInfo.PROTECTION_MASK_BASE == PermissionInfo.PROTECTION_DANGEROUS
    }.getOrDefault(false)

    /** `android.permission.READ_CONTACTS` becomes "Read contacts". */
    fun permissionTitle(name: String): String {
        val words = name.substringAfterLast('.').replace('_', ' ').lowercase()
        return words.replaceFirstChar { it.titlecase() }
    }

    /** Marketing version for an API level. */
    fun releaseName(api: Int): String = when {
        api <= 0 -> "?"
        api < 21 -> "4"
        api < 23 -> "5"
        api < 24 -> "6"
        api < 26 -> "7"
        api < 28 -> "8"
        api < 29 -> "9"
        api < 32 -> "${api - 19}"
        api == 32 -> "12L"
        else -> "${api - 20}"
    }
}
