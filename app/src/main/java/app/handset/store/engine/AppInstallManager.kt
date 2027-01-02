package app.handset.store.engine

import app.handset.store.data.remote.friendlyError
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

sealed interface InstallEvent {
    val packageName: String
    val appId: String

    data class Success(override val packageName: String, override val appId: String = "") : InstallEvent
    data class PendingUserAction(
        override val packageName: String,
        override val appId: String = "",
        val backgroundNotificationPosted: Boolean = false,
        val promptTransitionSeq: Long? = null,
    ) : InstallEvent

    data class Failure(
        override val packageName: String,
        val message: String,
        override val appId: String = "",
        val statusCode: Int = PackageInstaller.STATUS_FAILURE,
        val needsUnknownSourcesPermission: Boolean = false,
        /** Android's own text, a code such as INSTALL_FAILED_VERSION_DOWNGRADE. Never shown. */
        val detail: String = "",
    ) : InstallEvent {
        val isSignatureConflict: Boolean
            get() = statusCode == PackageInstaller.STATUS_FAILURE_CONFLICT ||
                detail.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE", ignoreCase = true) ||
                detail.contains("INSTALL_FAILED_VERSION_DOWNGRADE", ignoreCase = true) ||
                detail.contains("signatures do not match", ignoreCase = true) ||
                detail.contains("already exists", ignoreCase = true)
    }
}

object InstallEvents {
    private val _events = MutableSharedFlow<InstallEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<InstallEvent> = _events.asSharedFlow()

    fun emit(event: InstallEvent) {
        _events.tryEmit(event)
    }
}

internal data class OpenSession(val id: Int, val packageName: String?, val writing: Boolean)

/**
 * Sessions to abandon before opening another one. Android keeps a session until it is installed,
 * cancelled or abandoned, and refuses new ones past 50 per app.
 */
internal fun sessionsToDrop(open: List<OpenSession>, packageName: String): List<Int> {
    // shortcut: at 20 leftovers all but the ones being written go, including prompts still waiting for a tap.
    val full = open.size >= 20
    return open
        .filter { !it.writing && (full || (packageName.isNotBlank() && it.packageName == packageName)) }
        .map { it.id }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val pkg = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME).orEmpty()
        val appId = intent.getStringExtra(AppInstallManager.EXTRA_APP_ID).orEmpty()
        val appName = intent.getStringExtra(AppInstallManager.EXTRA_APP_NAME).orEmpty().ifBlank { pkg.ifBlank { appId } }
        // Abandoning a committed session reports it as failed, which would mark its replacement failed.
        if (AppInstallManager.dropped.remove(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1))) return
        try {
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    }
                    if (confirmIntent == null) {
                        InstallEvents.emit(
                            InstallEvent.Failure(
                                pkg,
                                "Android didn't open the installer prompt. Tap Install to open it directly.",
                                appId,
                                statusCode = PackageInstaller.STATUS_FAILURE_ABORTED,
                            ),
                        )
                    } else {
                        val promptSeq = AppInstallManager.tryLaunchConfirmPrompt(confirmIntent)
                        if (promptSeq != null) {
                            InstallWatcher.markPrompted(pkg)
                            InstallEvents.emit(
                                InstallEvent.PendingUserAction(
                                    packageName = pkg,
                                    appId = appId,
                                    backgroundNotificationPosted = false,
                                    promptTransitionSeq = promptSeq,
                                ),
                            )
                        } else {
                            DownloadForegroundService.showReadyToInstallNotification(
                                context = context,
                                appId = appId.ifBlank { pkg },
                                appName = appName,
                                versionTag = "",
                                confirmIntent = confirmIntent,
                            )
                            InstallEvents.emit(
                                InstallEvent.PendingUserAction(
                                    packageName = pkg,
                                    appId = appId,
                                    backgroundNotificationPosted = true,
                                    promptTransitionSeq = null,
                                ),
                            )
                        }
                    }
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    InstallWatcher.forget(pkg)
                    DownloadForegroundService.clearReadyNotification(context, appId)
                    InstallEvents.emit(InstallEvent.Success(pkg, appId))
                }
                else -> {
                    val rawMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                        ?.takeIf { it.isNotBlank() }
                    val needsUnknownSources = !AppInstallManager.canRequestPackageInstalls(context)
                    val msg = when {
                        needsUnknownSources ->
                            "Allow \"Install unknown apps\" for Handset Store in Android Settings, then try again."
                        "VERSION_DOWNGRADE" in rawMsg.orEmpty() ->
                            "A newer version is already installed. Uninstall it first to install this one."
                        status == PackageInstaller.STATUS_FAILURE_CONFLICT ->
                            "Signature conflict with the installed app (installed from Play Store or another source). Uninstall the old copy first, then install."
                        status == PackageInstaller.STATUS_FAILURE_BLOCKED ->
                            "Install was blocked by Android or device security. Allow unknown apps for Handset Store in Settings or accept the security prompt."
                        status == PackageInstaller.STATUS_FAILURE_INVALID ->
                            "This file appears damaged or invalid for this device."
                        status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                            "This app is not compatible with your Android version or CPU ABI. Try another ABI in Settings."
                        status == PackageInstaller.STATUS_FAILURE_STORAGE ->
                            "Not enough free storage space to install."
                        status == PackageInstaller.STATUS_FAILURE_ABORTED ->
                            "Installation was cancelled."
                        else -> "Android couldn't install this app. Try again."
                    }
                    InstallEvents.emit(
                        InstallEvent.Failure(
                            pkg,
                            msg,
                            appId,
                            statusCode = status,
                            needsUnknownSourcesPermission = needsUnknownSources,
                            detail = rawMsg.orEmpty(),
                        ),
                    )
                }
            }
        } catch (t: Throwable) {
            InstallEvents.emit(InstallEvent.Failure(pkg, friendlyError(t, "Android couldn't install this app. Try again."), appId))
        }
    }
}

/**
 * Supports single APKs, split bundles (XAPK / APKM / APKS / ZIP via Bundles), and optional
 * silent Shizuku installs with clean fallback to system PackageInstaller sessions.
 */
object AppInstallManager {
    const val EXTRA_APP_ID = "app.handset.store.extra.APP_ID"
    const val EXTRA_APP_NAME = "app.handset.store.extra.APP_NAME"
    private const val APK_TYPE = "application/vnd.android.package-archive"

    /** Ids of sessions abandoned here, so their results are ignored. */
    internal val dropped: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    // Android's isActive stays true when the app is killed mid-copy, so track our own writes.
    private val writing = mutableSetOf<Int>()

    @Volatile
    private var foregroundActivityRef: WeakReference<Activity>? = null

    @Volatile
    private var foregroundResumed = false
    private val activityTransitionSeq = AtomicLong(0L)

    fun onActivityResumed(activity: Activity) {
        foregroundActivityRef = WeakReference(activity)
        foregroundResumed = true
        activityTransitionSeq.incrementAndGet()
    }

    fun onActivityPaused(activity: Activity) {
        if (foregroundActivityRef?.get() === activity) {
            foregroundResumed = false
            activityTransitionSeq.incrementAndGet()
        }
    }

    fun isForegroundResumed(): Boolean = foregroundResumed

    fun foregroundTransitionSeq(): Long = activityTransitionSeq.get()

    /**
     * Starts a confirmation sheet from the resumed Activity rather than a BroadcastReceiver so
     * Android 14+ BAL and OEM background-popup guards do not drop it silently. Returns the
     * transition counter sampled right before launch, or null if not foregrounded or launch threw.
     */
    fun tryLaunchConfirmPrompt(confirmIntent: Intent): Long? {
        if (!foregroundResumed) return null
        val act = foregroundActivityRef?.get() ?: return null
        if (act.isFinishing || act.isDestroyed) return null
        val seq = activityTransitionSeq.get()
        return if (runCatching { act.startActivity(confirmIntent) }.isSuccess) seq else null
    }

    private fun dropStaleSessions(installer: PackageInstaller, packageName: String) {
        val open = installer.mySessions.map { OpenSession(it.sessionId, it.appPackageName, it.sessionId in writing) }
        sessionsToDrop(open, packageName).forEach { id ->
            dropped += id
            runCatching { installer.abandonSession(id) }
        }
    }

    fun isInstalledByThisStore(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return runCatching {
            val pm = context.packageManager
            val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(packageName)
            }
            installer == context.packageName
        }.getOrDefault(false)
    }

    fun isXiaomiFamily(): Boolean {
        val m = Build.MANUFACTURER.orEmpty()
        val b = Build.BRAND.orEmpty()
        return m.equals("Xiaomi", ignoreCase = true) ||
            b.equals("Xiaomi", ignoreCase = true) ||
            b.equals("Redmi", ignoreCase = true) ||
            b.equals("POCO", ignoreCase = true)
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(true)
        } else {
            true
        }

    fun openUnknownSourcesSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val act = foregroundActivityRef?.get()?.takeIf {
            foregroundResumed && !it.isFinishing && !it.isDestroyed
        }
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.fromParts("package", context.packageName, null),
        ).apply {
            if (act == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            (act ?: context).startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Launches Android's standard Package Installer activity via FileProvider for a single APK.
     * Useful when PackageInstaller sessions are suppressed or fail silently on some OEM ROMs.
     * With [installer] the file goes to that app instead, which also takes split archives.
     */
    fun installWithSystemInstaller(
        context: Context,
        apkFile: File,
        appId: String = "",
        knownPackage: String = "",
        installer: String = "",
    ): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0L) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val act = foregroundActivityRef?.get()?.takeIf {
                foregroundResumed && !it.isFinishing && !it.isDestroyed
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, if (SplitArchiveEngine.isSingleApkFile(apkFile.name)) APK_TYPE else "application/octet-stream")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (installer.isNotBlank()) setPackage(installer)
                if (act == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            val packageName = knownPackage.ifBlank {
                context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)?.packageName.orEmpty()
            }
            if (installer.isNotBlank() && intent.resolveActivity(context.packageManager) == null) return false
            InstallWatcher.expect(context, appId, packageName, usedSystemScreen = true)
            (act ?: context).startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /** Apps made to install others. App stores answer the same request, so only the ones named here count. */
    private val INSTALLER_APPS = setOf(
        "com.rosan.installer.x.revived", "app.pwhs.universalinstaller", "dev.zwander.installwithoptions", "dev.sanmer.pi",
        "io.github.vvb2060.packageinstaller", "com.aefyr.sai", "com.aefyr.sai.fdroid",
    )

    /** The installer apps on this phone that take a file from here, by package and name. */
    fun otherInstallers(context: Context): List<Pair<String, String>> = runCatching {
        val pm = context.packageManager
        val asked = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse("content://${context.packageName}.fileprovider/apks/app.apk"), APK_TYPE)
        pm.queryIntentActivities(asked, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo }
            .filter { it.exported && it.packageName in INSTALLER_APPS }
            .distinctBy { it.packageName }
            .map { it.packageName to it.applicationInfo.loadLabel(pm).toString() }
            .sortedBy { it.second.lowercase() }
    }.getOrDefault(emptyList())

    suspend fun installApk(
        context: Context,
        apkFile: File,
        expectedPackage: String,
        useShizuku: Boolean = false,
        useRoot: Boolean = false,
        installerApp: String = "",
        appId: String = "",
        appName: String = "",
        preferSystemUi: Boolean = false,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            SplitArchiveEngine.withApks(context, apkFile) { parts ->
                val resolvedPackage = expectedPackage.ifBlank {
                    runCatching {
                        context.packageManager.getPackageArchiveInfo(parts.first().absolutePath, 0)?.packageName
                    }.getOrNull().orEmpty()
                }
                if (SignatureVerifier.signedByOthers(context, parts, resolvedPackage)) {
                    InstallEvents.emit(
                        InstallEvent.Failure(
                            resolvedPackage,
                            "The copy on your phone was signed by someone else, so Android will not update it with this one. " +
                                "You can keep your copy, or uninstall it and install this one. Uninstalling deletes its data.",
                            appId,
                            statusCode = PackageInstaller.STATUS_FAILURE_CONFLICT,
                        ),
                    )
                    return@runCatching
                }
                if (useShizuku || useRoot) {
                    val shizuku = useShizuku && ShizukuBridge.install(context, parts).isSuccess
                    if (shizuku || (useRoot && RootShell.install(parts).isSuccess)) {
                        DownloadForegroundService.clearReadyNotification(context, appId)
                        if (resolvedPackage.isNotBlank() || appId.isNotBlank()) {
                            InstallEvents.emit(InstallEvent.Success(resolvedPackage, appId))
                        }
                        return@runCatching
                    }
                }

                if (installerApp.isNotBlank()) {
                    // Android opens another app only from a visible one. A tapped notification needs a moment to get there.
                    if (withTimeoutOrNull(1_500) { while (!foregroundResumed) delay(50) } == null) {
                        // The note that the file is ready is already up.
                        InstallEvents.emit(InstallEvent.PendingUserAction(resolvedPackage, appId, backgroundNotificationPosted = true))
                        return@runCatching
                    }
                    if (installWithSystemInstaller(context, apkFile, appId, resolvedPackage, installerApp)) return@runCatching
                }

                if (!canRequestPackageInstalls(context)) {
                    InstallEvents.emit(
                        InstallEvent.Failure(
                            resolvedPackage,
                            "Allow \"Install unknown apps\" for Handset Store in Android Settings, then try again.",
                            appId,
                            statusCode = PackageInstaller.STATUS_FAILURE_BLOCKED,
                            needsUnknownSourcesPermission = true,
                        ),
                    )
                    return@runCatching
                }

                if ((preferSystemUi || isXiaomiFamily()) && parts.size == 1 && SplitArchiveEngine.isSingleApkFile(apkFile.name)) {
                    if (installWithSystemInstaller(context, apkFile, appId, resolvedPackage)) {
                        return@runCatching
                    }
                }

                InstallWatcher.expect(context, appId, resolvedPackage, usedSystemScreen = false)

                val pi = context.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val selfOwned = isInstalledByThisStore(context, resolvedPackage)
                    params.setRequireUserAction(
                        if (selfOwned) {
                            PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED
                        } else {
                            PackageInstaller.SessionParams.USER_ACTION_REQUIRED
                        },
                    )
                }
                if (resolvedPackage.isNotBlank()) {
                    params.setAppPackageName(resolvedPackage)
                }
                params.setSize(parts.sumOf { it.length() })

                val sessionId = synchronized(writing) {
                    dropStaleSessions(pi, resolvedPackage)
                    pi.createSession(params).also { writing += it }
                }
                try {
                    pi.openSession(sessionId).use { session ->
                        parts.forEachIndexed { i, part ->
                            val entryName = if (i == 0) "base.apk" else "split$i.apk"
                            session.openWrite(entryName, 0, part.length()).use { out ->
                                part.inputStream().use { input ->
                                    input.copyTo(out, bufferSize = 64 * 1024)
                                }
                                session.fsync(out)
                            }
                        }

                        val callbackIntent = Intent(context, InstallResultReceiver::class.java).apply {
                            putExtra(EXTRA_APP_ID, appId)
                            putExtra(EXTRA_APP_NAME, appName)
                        }
                        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                        val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)
                        session.commit(pendingIntent.intentSender)
                    }
                } catch (t: Throwable) {
                    // A failed copy or commit would otherwise stay open and count towards the limit.
                    runCatching { pi.abandonSession(sessionId) }
                    throw t
                } finally {
                    synchronized(writing) { writing -= sessionId }
                }
            }
        }
    }

    fun openApp(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: context.packageManager.getLeanbackLaunchIntentForPackage(packageName)
            ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    fun uninstallApp(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openAppSettings(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
