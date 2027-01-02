package app.handset.store.engine

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import app.handset.store.data.repo.FileApp
import app.handset.store.data.local.EVERY_VERSION
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.TrustTier
import java.security.MessageDigest
import app.handset.store.data.repo.TrustBook
import app.handset.store.data.repo.builderName
import app.handset.store.data.repo.sourceName
import app.handset.store.data.repo.updateSource
import app.handset.store.data.repo.withPatch
import java.util.Locale

data class InstalledAppMatch(
    val app: HandsetAppItem,
    val installedVersion: String,
    val latestVersion: String,
    val hasUpdate: Boolean,
    val isPendingBuild: Boolean = false,
    /** There is an update, but the person skipped it. */
    val heldBack: Boolean = false,
    /** The other store this copy came from, when it is not known to share a key with the store's build. Or empty. */
    val updatedBy: String = "",
    /** Signed with a key none of the store's builds have, so an update means replacing the copy. */
    val otherKey: Boolean = false,
) {
    /** Installs over the copy on the phone without a question about its key. */
    val fitsCopy: Boolean get() = !otherKey && updatedBy.isEmpty()
}

data class DeviceScanReport(
    val oemKey: String,
    val deviceDisplay: String,
    val scannedPackages: List<String>,
    val enabledPackageSet: Set<String>,
    val defaultBrowserPkg: String?,
    val defaultBrowserLabel: String,
    val originals: Set<String>,
    val paidCount: Int = 0,
    val otherCount: Int = 0,
    val alreadyUpgradedCount: Int = 0,
)

/**
 * 100% offline, zero-network diagnostic scanner powered by QUERY_ALL_PACKAGES.
 * Inspects only what apps can be upgraded or replaced (no debloating).
 */
object DeviceScannerEngine {

    /** The apps someone can name by hand, as installed on a phone. */
    val ORIGINAL_PACKAGES: Map<String, String> = mapOf(
        "youtube" to "com.google.android.youtube",
        "yt_music" to "com.google.android.apps.youtube.music",
        "spotify" to "com.spotify.music",
        "netflix" to "com.netflix.mediaclient",
        "hotstar" to "in.startv.hotstar",
        "prime_video" to "com.amazon.avod.thirdpartyclient",
        "chatgpt" to "com.openai.chatgpt",
        "canva" to "com.canva.editor",
        "truecaller" to "com.truecaller",
        "smart_launcher" to "ginlemon.flowerfree",
        "nova_launcher" to "com.teslacoilsw.launcher",
        "solid_explorer" to "pl.solidexplorer2",
        "camscanner" to "com.intsig.camscanner",
        "duolingo" to "com.duolingo",
        "lightroom" to "com.adobe.lrmobile",
        "strava" to "com.strava",
        "ticktick" to "com.ticktick.task",
        "google_photos" to "com.google.android.apps.photos",
        "chrome" to "com.android.chrome",
        "samsung" to "com.sec.android.app.sbrowser",
        "edge" to "com.microsoft.emmx",
    )

    fun detectBrandKey(): String {
        val mfg = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase(Locale.ROOT)
        return when {
            mfg.contains("xiaomi") || mfg.contains("redmi") || mfg.contains("poco") -> "xiaomi"
            mfg.contains("samsung") -> "samsung"
            mfg.contains("google") -> "pixel"
            mfg.contains("oneplus") -> "oneplus"
            mfg.contains("realme") -> "realme"
            mfg.contains("motorola") -> "motorola"
            else -> "other"
        }
    }

    fun getInstalledPackagesInfo(context: Context): List<PackageInfo> {
        return runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
        }.getOrDefault(emptyList())
    }

    fun getInstalledPackagesMap(context: Context): Map<String, String> =
        getInstalledPackagesInfo(context)
            .filter { it.applicationInfo?.enabled != false }
            .associate { it.packageName to (it.versionName ?: "") }

    private fun resolveDefaultBrowserPackage(context: Context): String? {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            info?.activityInfo?.packageName?.takeIf { it != "android" }
        }.getOrNull()
    }

    /** [originals] are the apps still as their maker released them, from [originalsOnPhone]. */
    fun scanDevice(context: Context, originals: Set<String>): DeviceScanReport {
        val oemKey = detectBrandKey()
        val mfgLabel = oemKey.uppercase(Locale.ROOT)
        val deviceDisplay = "$mfgLabel · ANDROID ${Build.VERSION.RELEASE}"

        val allInfos = getInstalledPackagesInfo(context)
        val enabledInfos = allInfos.filter { it.applicationInfo?.enabled == true }
        val enabledSet = enabledInfos.mapTo(HashSet()) { it.packageName }

        val telemetryNames = enabledInfos
            .map { it.packageName }
            .sortedBy { if (it.startsWith("com.android")) 1 else 0 }

        val defaultBrowser = resolveDefaultBrowserPackage(context)
        val defaultBrowserLabel = when (defaultBrowser) {
            "com.android.chrome" -> "Google Chrome"
            "com.sec.android.app.sbrowser" -> "Samsung Internet"
            "com.microsoft.emmx" -> "Microsoft Edge"
            "com.opera.browser", "com.opera.mini.native" -> "Opera"
            "com.UCMobile.intl" -> "UC Browser"
            "com.brave.browser", "com.brave.browser_nightly" -> "Brave (Private)"
            "org.cromite.cromite" -> "Cromite (Private)"
            "org.mozilla.firefox", "org.mozilla.fennec_fdroid" -> "Firefox"
            "com.duckduckgo.mobile.android" -> "DuckDuckGo (Private)"
            "org.ironfoxoss.ironfox" -> "IronFox (Private)"
            else -> defaultBrowser?.substringAfterLast('.')?.replaceFirstChar { it.uppercase() } ?: "Chrome / System"
        }
        return DeviceScanReport(
            oemKey = oemKey,
            deviceDisplay = deviceDisplay,
            scannedPackages = telemetryNames,
            enabledPackageSet = enabledSet,
            defaultBrowserPkg = defaultBrowser,
            defaultBrowserLabel = defaultBrowserLabel,
            originals = originals,
        )
    }

    private val STOCK_STORE_INSTALLERS = setOf(
        "com.android.vending",
        "com.xiaomi.mipicks",
        "com.xiaomi.market",
        "com.sec.android.app.samsungapps",
        "com.heytap.market",
        "com.oppo.market",
        "com.bbk.appstore",
        "com.vivo.appstore",
        "com.huawei.appmarket",
        "com.amazon.venezia",
    )

    /** Stores and managers that bring updates themselves. Anything else, a browser or a chat for one, only opened a file. */
    private val KEEP_UP_TO_DATE = STOCK_STORE_INSTALLERS + setOf(
        "org.fdroid.fdroid", "org.fdroid.basic", "com.machiav3lli.fdroid", "com.looker.droidify", "com.aurora.store",
        "dev.imranr.obtainium", "dev.imranr.obtainium.fdroid", "app.accrescent.client", "app.morphe.manager", "app.handset.store",
    )

    /** The apps people installed from a file, which nothing on the phone updates. */
    fun fromFiles(context: Context): List<FileApp> {
        val pm = context.packageManager
        return getInstalledPackagesInfo(context).mapNotNull { info ->
            val app = info.applicationInfo ?: return@mapNotNull null
            if (!app.enabled || app.flags and ApplicationInfo.FLAG_SYSTEM != 0 || getInstallerPkg(pm, info.packageName) in KEEP_UP_TO_DATE) return@mapNotNull null
            FileApp(info.packageName, app.loadLabel(pm).toString(), info.versionName.orEmpty(), SignatureVerifier.onPhone(context, info.packageName))
        }
    }

    private val KNOWN_STOCK_PLAY_SIGNATURES = setOf(
        // Meta (Instagram / Facebook / Messenger) & major stock Play Store apps
        "c54e023c6c106024607d2f2b7aa0cb22f684c14e9a623f4ee1f8665f199f22ab",
        "3582d06d0ef6f1bc9d1d12606798f8c26b9a57072f8f85a6f7f563d86728c5c8",
        "e4b0a5e8f8b2d2b0b34136270e89365b0bc0310f8680183c8d45c63ed93c3d59",
    )

    fun isPendingBuildVersion(version: String): Boolean {
        val clean = version.trim().lowercase(Locale.ROOT)
        return clean.isEmpty() ||
            clean == "queued" ||
            clean == "pending" ||
            clean == "building" ||
            clean == "latest"
    }

    private val preRelease = Regex("""-(alpha|beta|rc|dev|pre|preview|nightly|snapshot|canary)""", RegexOption.IGNORE_CASE)

    private val dated = Regex("""(20\d\d)-(\d\d)-(\d\d)""")

    private fun isBuildNumber(number: List<Long>, other: List<Long>): Boolean =
        number.size == 1 && other.size > 1 && number[0] >= 100 && number[0] > other[0] * 2

    private fun parseNumericParts(version: String): List<Long>? {
        val trimmed = version.trim()
        if (trimmed.isEmpty()) return null
        dated.find(trimmed)?.let { date ->
            return date.groupValues.drop(1).map { it.toLong() }
        }
        val dotted = Regex("""(\d+(?:\.\d+)+)""").find(trimmed)?.groupValues?.get(1)
        if (dotted != null) {
            return dotted.split('.').mapNotNull { it.toLongOrNull() }.takeIf { it.isNotEmpty() }
        }
        val clean = trimmed.removePrefix("v").removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .substringBefore(' ')
        if (clean.isEmpty() || !clean.all(Char::isDigit)) return null
        return listOfNotNull(clean.toLongOrNull()).takeIf { it.isNotEmpty() }
    }

    /** Returns Pair(hasUpdate, isPendingBuild). Never marks unresolved builds or older cached tags as updatable. */
    fun computeUpdateState(latestVersion: String, installedVersion: String): Pair<Boolean, Boolean> {
        if (isPendingBuildVersion(latestVersion)) return false to true
        val normLatest = latestVersion.trim().removePrefix("v").removePrefix("V")
        val normInst = installedVersion.trim().removePrefix("v").removePrefix("V")
        if (normLatest.equals(normInst, ignoreCase = true)) return false to false

        val latestNums = parseNumericParts(normLatest)
        val instNums = parseNumericParts(normInst)
        if (latestNums != null && instNums != null) {
            // A build number or date (580, 260804) cannot be compared with a dotted version.
            if (isBuildNumber(latestNums, instNums) || isBuildNumber(instNums, latestNums)) return false to false
            // Do not move a stable install to a pre-release.
            if (preRelease.containsMatchIn(normLatest) && !preRelease.containsMatchIn(normInst)) return false to false
            val maxLen = maxOf(latestNums.size, instNums.size)
            for (i in 0 until maxLen) {
                val a = latestNums.getOrElse(i) { 0L }
                val b = instNums.getOrElse(i) { 0L }
                if (a != b) return (a > b) to false
            }
            // Equal numeric prefix (e.g. "2.7.0" vs "2.7.0-dev.7" where release drops suffix)
            // "-foss" and similar flavor names are not pre-releases.
            val instHasPre = preRelease.containsMatchIn(normInst)
            val latestHasPre = preRelease.containsMatchIn(normLatest)
            return (instHasPre && !latestHasPre) to false
        }

        val alnumLatest = normLatest.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        val alnumInst = normInst.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        if (alnumLatest.isNotEmpty() && alnumLatest == alnumInst) return false to false
        return (latestNums != null) to false
    }

    /**
     * Prevents Play Store / OEM stock apps that share a package name with Morphe/Piko builds
     * (e.g. Instagram, Reddit, Truecaller, Nova, Smart Launcher) from showing false matches.
     */
    fun isStockAppCollisionForMod(
        trustTier: TrustTier,
        isSystemApp: Boolean,
        installerPackage: String?,
        certSha256: String?,
        pinnedSha256: String,
    ): Boolean {
        if (trustTier != TrustTier.UNOFFICIAL) return false
        if (isSystemApp) return true
        if (!installerPackage.isNullOrBlank() && installerPackage in STOCK_STORE_INSTALLERS) return true
        val sig = certSha256?.lowercase(Locale.ROOT)
        if (sig != null && sig in KNOWN_STOCK_PLAY_SIGNATURES) return true
        if (pinnedSha256.isNotBlank() && sig != null && !sig.equals(pinnedSha256.trim(), ignoreCase = true)) {
            return true
        }
        return false
    }

    @Suppress("DEPRECATION")
    private fun getInstalledCertSha256(pm: PackageManager, pkg: String): String? = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageInfo(pkg, flags)
        }
        val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pi.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            pi.signatures?.firstOrNull()?.toByteArray()
        } ?: return@runCatching null
        MessageDigest.getInstance("SHA-256").digest(sigBytes).joinToString("") { "%02x".format(it) }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun getInstallerPkg(pm: PackageManager, pkg: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(pkg).installingPackageName
        } else {
            pm.getInstallerPackageName(pkg)
        }
    }.getOrNull()

    /** Whether the phone came with this app, updated since or not. */
    fun isBuiltIn(context: Context, packageName: String): Boolean = runCatching {
        context.packageManager.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    }.getOrDefault(false)

    /** Apps with an icon that were on the phone when it was sold. */
    fun cameWith(context: Context): List<String> = runCatching {
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.applicationInfo }
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .map { it.packageName }.distinct()
    }.getOrDefault(emptyList())

    /** Whether this app came from a file or a tool, and not from an app store or with the phone. */
    fun isFromFile(context: Context, packageName: String): Boolean =
        !isBuiltIn(context, packageName) && getInstallerPkg(context.packageManager, packageName) !in STOCK_STORE_INSTALLERS

    /** Packages the store lists a patched build of, while the phone has the app as its maker released it. */
    fun originalsOnPhone(context: Context, catalogApps: List<HandsetAppItem>, trust: TrustBook): Set<String> {
        val pm = context.packageManager
        val patched = catalogApps.filter { it.trustTier == TrustTier.UNOFFICIAL }
        val patchers = trust.signersOf(patched.mapTo(HashSet()) { it.id })
        val infos = getInstalledPackagesInfo(context).associateBy { it.packageName }
        return patched.distinctBy { it.packageName }.filter { item ->
            val info = infos[item.packageName] ?: return@filter false
            val isSys = ((info.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) != 0
            val installer = getInstallerPkg(pm, item.packageName)
            isOriginal(
                packageName = item.packageName,
                phone = SignatureVerifier.onPhone(context, item.packageName),
                patchers = patchers,
                installer = installer,
                stock = isStockAppCollisionForMod(item.trustTier, isSys, installer, getInstalledCertSha256(pm, item.packageName), item.signingFingerprint),
            )
        }.mapTo(HashSet()) { it.packageName }
    }

    // The key that comes with Android's source code. Many patching tools sign with it, and no maker releases with it.
    private const val TEST_KEY = "a40da80a59d170caa950cf15c18c454d47a39b26989d8b640ecd745ba71bf5dc"

    // Names patchers give a copy so that it installs beside the original, which therefore never has them.
    private val RENAMED = Regex("morphe|reseam|revanced|anddea|hush|piko|larry", RegexOption.IGNORE_CASE)

    /**
     * Whether an installed copy is the maker's own. Only the key can tell, because a patched app may keep the name.
     * One with a key nobody knows is taken for the original, so that the store never calls it patched by mistake.
     */
    fun isOriginal(packageName: String, phone: Set<String>, patchers: Set<String>, installer: String?, stock: Boolean): Boolean = when {
        phone.any { key -> key == TEST_KEY || patchers.any(key::startsWith) } -> false
        stock -> true
        installer == "app.morphe.manager" || RENAMED.containsMatchIn(packageName) -> false
        else -> phone.isNotEmpty() && patchers.isNotEmpty()
    }

    fun matchInstalledCatalogApps(
        context: Context,
        catalogApps: List<HandsetAppItem>,
        latestVersions: Map<String, String>,
        satisfiedUpdates: Map<String, String> = emptyMap(),
        heldUpdates: Map<String, String> = emptyMap(),
        sources: Map<String, String> = emptyMap(),
        trust: TrustBook = TrustBook(),
        originals: Set<String> = originalsOnPhone(context, catalogApps, trust),
    ): List<InstalledAppMatch> {
        val pm = context.packageManager
        val allInfos = getInstalledPackagesInfo(context)
            .filter { it.applicationInfo?.enabled != false }
            .associateBy { it.packageName }

        val listed = catalogApps.filter { item ->
            item.packageName in allInfos && !(item.trustTier == TrustTier.UNOFFICIAL && item.packageName in originals)
        }
        val keys = listed.mapTo(HashSet()) { it.packageName }.associateWith { SignatureVerifier.onPhone(context, it) }
        // The maker on the app's page can be another one than the maker of the copy, and only the key tells.
        val moved = HashSet<String>()
        val mine = listed.map { item ->
            val phone = keys.getValue(item.packageName)
            if (item.patchChoices.size < 2 || trust.fits(item, phone) != false) return@map item
            item.patchChoices.map(item::withPatch).firstOrNull { it.packageName == item.packageName && trust.fits(it, phone) == true }
                ?.also { moved += it.id } ?: item
        }
        val builds = mine.groupBy { it.packageName }
        fun newest(item: HandsetAppItem) = latestVersions[item.id]?.takeIf { it.isNotBlank() && item.id !in moved } ?: item.version
        val source = builds.mapValues { (pkg, same) ->
            val phone = keys.getValue(pkg)
            // A project the person follows was chosen by them, so it goes before the catalog where nothing else decides.
            updateSource(same.sortedByDescending { it.id.startsWith("radar:") }, sources[pkg]) { trust.fits(it, phone) }
        }
        return mine.mapNotNull { item ->
            val picked = source[item.packageName]
            val same = builds.getValue(item.packageName)
            val installed = allInfos.getValue(item.packageName).versionName.orEmpty()
            val row = picked ?: replacement(same, installed, ::newest) ?: same.first()
            val followed = item.id.startsWith("radar:")
            // One row for each app on the phone. What the person follows keeps its own.
            if (item !== row && !followed) return@mapNotNull null
            val (newer, pendingBuild) = computeUpdateState(newest(item), installed)
            val own = newer && item === row && (picked != null || replacement(listOf(item), installed, ::newest) != null)
            val other = if (own || pendingBuild || item !== row) {
                null
            } else {
                newerMaker(if (picked != null) listOf(picked) else same, item.packageName, installed) { trust.fits(it, keys.getValue(item.packageName)) }
            }
            val rawLatest = other?.version ?: newest(item)
            val rawHasUpdate = own || other != null
            val satisfiedTag = satisfiedUpdates[item.packageName]
            val alreadySatisfied = !satisfiedTag.isNullOrBlank() &&
                satisfiedTag.trim().removePrefix("v").removePrefix("V")
                    .equals(rawLatest.trim().removePrefix("v").removePrefix("V"), ignoreCase = true)
            val held = isHeld(heldUpdates[item.packageName], rawLatest)
            val mayInstallOver = trust.fits(item, keys.getValue(item.packageName)) == true || sources[item.packageName] == item.id
            val otherStore = when {
                other != null -> builderName(other)
                picked != null && item !== picked -> sourceName(picked)
                (newer || picked == null) && !mayInstallOver -> otherStore(getInstallerPkg(pm, item.packageName), item.downloadUrl)
                else -> ""
            }
            InstalledAppMatch(
                app = other ?: item,
                installedVersion = installed.ifBlank { "installed" },
                latestVersion = if (pendingBuild) "Building" else rawLatest,
                hasUpdate = rawHasUpdate && !alreadySatisfied && !held,
                isPendingBuild = pendingBuild,
                heldBack = rawHasUpdate && !alreadySatisfied && held,
                updatedBy = otherStore,
                otherKey = picked == null || other != null,
            )
        }
    }

    /**
     * The build to offer in place of a copy no build can be installed over: the first with a newer version. A patched
     * one never is, because the copy may be the app as its maker released it.
     */
    fun replacement(builds: List<HandsetAppItem>, installed: String, newest: (HandsetAppItem) -> String): HandsetAppItem? =
        builds.firstOrNull {
            val latest = newest(it)
            it.trustTier != TrustTier.UNOFFICIAL && dated.containsMatchIn(latest) == dated.containsMatchIn(installed) &&
                computeUpdateState(latest, installed).first
        }

    /**
     * A newer build by another maker, for a patched copy whose own maker stopped or is unknown. The store's usual pick
     * comes first. Only builds with another key count: where the key fits, the maker was the person's own choice.
     */
    fun newerMaker(builds: List<HandsetAppItem>, packageName: String, installed: String, fits: (HandsetAppItem) -> Boolean?): HandsetAppItem? =
        builds.filter { it.trustTier == TrustTier.UNOFFICIAL }
            .flatMap { build -> build.patchChoices.map(build::withPatch).ifEmpty { listOf(build) } }
            .firstOrNull {
                it.packageName == packageName && fits(it) == false &&
                    dated.containsMatchIn(it.version) == dated.containsMatchIn(installed) &&
                    computeUpdateState(it.version, installed).first
            }

    /** A skipped version stays hidden until a newer one appears. */
    fun isHeld(held: String?, latest: String): Boolean =
        held == EVERY_VERSION || (!held.isNullOrBlank() && held.equals(latest, ignoreCase = true))

    /**
     * The store this copy came from. Its files are often signed with another key than the project's
     * own release, and Android refuses to install one over the other.
     */
    fun otherStore(installer: String?, link: String): String = when (installer) {
        "com.android.vending" -> "Google Play"
        "org.fdroid.fdroid", "org.fdroid.basic", "com.machiav3lli.fdroid", "com.looker.droidify" ->
            if ("f-droid.org" in link) "" else "F-Droid"
        "app.morphe.manager" -> "Morphe"
        else -> ""
    }
}

/** The app that provides the package [app] needs, when the phone does not have it and the store does. */
fun missingHelper(app: HandsetAppItem, listed: List<HandsetAppItem>, installed: Set<String>): HandsetAppItem? =
    if (app.needs.isBlank() || app.needs in installed) null else listed.firstOrNull { it.packageName == app.needs && it.id != app.id }

/** [apps] to install one after the other, starting with what they need and the phone lacks, such as MicroG. */
fun withHelpersFirst(apps: List<HandsetAppItem>, listed: List<HandsetAppItem>, installed: Set<String>): List<HandsetAppItem> =
    (apps.mapNotNull { missingHelper(it, listed, installed) } + apps).distinctBy { it.id }
