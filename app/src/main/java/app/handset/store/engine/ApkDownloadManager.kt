package app.handset.store.engine

import java.util.concurrent.atomic.AtomicLongArray
import kotlinx.coroutines.sync.Semaphore
import java.security.MessageDigest
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import java.util.zip.Deflater
import app.handset.store.data.repo.InstalledAs
import app.handset.store.data.remote.FdroidPage
import app.handset.store.data.model.ApkPart
import app.handset.store.data.remote.friendlyError
import android.content.Context
import app.handset.store.data.radar.ApkMirror
import android.net.Uri
import android.content.Intent
import app.handset.store.data.model.AbiChoice
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.ResolvedReleaseAsset
import app.handset.store.data.model.TrustTier
import app.handset.store.data.network.BackupDns
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.repo.CatalogRepository
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

sealed interface AppInstallProgress {
    data object Idle : AppInstallProgress
    data object Resolving : AppInstallProgress
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : AppInstallProgress {
        val fraction: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data object VerifyingSignature : AppInstallProgress
    data class ReadyToInstall(val versionTag: String, val filePath: String) : AppInstallProgress
    data object Installing : AppInstallProgress
    data object Installed : AppInstallProgress
    data class Failed(val reason: String) : AppInstallProgress

    val isActiveDownload: Boolean
        get() = this is Resolving || this is Downloading || this is VerifyingSignature
}

class ApkDownloadManager(
    private val context: Context,
    private val repo: CatalogRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _states = MutableStateFlow<Map<String, AppInstallProgress>>(emptyMap())
    val states: StateFlow<Map<String, AppInstallProgress>> = _states.asStateFlow()

    private val _leftoverApkCount = MutableStateFlow(0)
    val leftoverApkCount: StateFlow<Int> = _leftoverApkCount.asStateFlow()

    data class CompletedApk(
        val appId: String,
        val appName: String,
        val file: File,
        val versionTag: String = "",
    )

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeFiles = ConcurrentHashMap<String, File>()
    private val activeAppNames = ConcurrentHashMap<String, String>()
    private val completedApkFiles = ConcurrentHashMap<String, CompletedApk>()
    private val pkgToAppId = ConcurrentHashMap<String, String>()
    private val installWatchdogs = ConcurrentHashMap<String, Job>()
    @Volatile
    private var lastForegroundPushMs: Long = 0L

    init {
        // Left behind when the app was closed in the middle of a parallel download.
        apksDir().listFiles()?.filter { it.name.endsWith(".seg") }?.forEach { it.delete() }
        refreshLeftoverApkCount()
        scope.launch {
            DownloadServiceControlBus.stopAll.collect {
                cancelAllDownloads()
            }
        }
        scope.launch {
            InstallEvents.events.collect { ev ->
                val id = ev.appId.ifBlank { pkgToAppId[ev.packageName].orEmpty() }
                if (id.isNotBlank()) installWatchdogs.remove(id)?.cancel()
                when (ev) {
                    is InstallEvent.Success -> {
                        InstalledAs.learn(context, id, ev.packageName)
                        updateStateByEvent(ev.appId, ev.packageName, AppInstallProgress.Installed)
                    }
                    is InstallEvent.PendingUserAction -> {
                        if (ev.backgroundNotificationPosted) {
                            fallbackToReadyOrIdle(id)
                        } else if (id.isNotBlank()) {
                            armPromptVerifyWatchdog(id, ev.promptTransitionSeq)
                        }
                    }
                    is InstallEvent.Failure -> {
                        // Keep the cached APK on disk so users can tap Install/Retry without re-downloading.
                        updateStateByEvent(ev.appId, ev.packageName, AppInstallProgress.Failed(ev.message))
                    }
                }
                refreshLeftoverApkCount()
            }
        }
    }

    private fun apksDir(): File = File(context.cacheDir, "apks")

    companion object {
        private val unsafeFileChars = Regex("[^A-Za-z0-9._-]")
        private const val PROMPT_VERIFY_DELAY_MS = 7_000L
        private const val PROMPT_MISSING_TIMEOUT_MS = 8_000L
        private const val SELF_OWNED_STALL_TIMEOUT_MS = 25_000L
        private const val INSTALL_CALLBACK_TIMEOUT_MS = 5 * 60 * 1000L

        // Catalog and Radar IDs can contain '/' or ':', which would split the cache path into folders.
        fun cacheKey(appId: String): String = appId.replace(unsafeFileChars, "_")

        fun sanitizeToken(raw: String): String =
            raw.trim().replace(unsafeFileChars, "_").take(32)

        fun buildCachedFileName(appId: String, versionTag: String, abiId: String, assetName: String): String {
            val safeVer = sanitizeToken(versionTag).ifBlank { "latest" }
            val safeAbi = sanitizeToken(abiId).ifBlank { "auto" }
            val safeAsset = assetName.replace(unsafeFileChars, "_").ifBlank { "app.apk" }
            return "${cacheKey(appId)}__v_${safeVer}__abi_${safeAbi}__$safeAsset"
        }

        fun matchesCachedFileName(
            fileName: String,
            appId: String,
            expectedVersion: String = "",
            expectedAbi: String = "",
        ): Boolean {
            if (!SplitArchiveEngine.isSupportedPackageFile(fileName)) return false
            // The whole separator, or the files of "a.b_c" would pass for those of "a.b".
            val prefix = "${cacheKey(appId)}__v_"
            if (!fileName.startsWith(prefix)) return false
            val expVer = sanitizeToken(expectedVersion)
            if (expVer.isNotBlank() && !fileName.contains("__v_${expVer}__")) return false
            val expAbi = sanitizeToken(expectedAbi)
            if (expAbi.isNotBlank() && expAbi != "auto" && fileName.contains("__abi_") && !fileName.contains("__abi_${expAbi}__")) {
                return false
            }
            return true
        }
    }

    @Volatile
    var useShizuku: Boolean = false

    @Volatile
    var useRoot: Boolean = false

    /** Package of the installer app the user picked instead of Android's own. */
    @Volatile
    var installerApp: String = ""

    fun findCachedApk(
        appId: String,
        expectedVersion: String = "",
        expectedAbi: String = repo.abiPreference.id,
    ): File? {
        val activePaths = activeFiles.values.mapTo(HashSet()) { it.absolutePath }
        return apksDir().listFiles()
            ?.filter {
                it.isFile &&
                    it.length() > 0L &&
                    it.absolutePath !in activePaths &&
                    matchesCachedFileName(it.name, appId, expectedVersion, expectedAbi)
            }
            ?.maxByOrNull { it.lastModified() }
    }

    fun refreshLeftoverApkCount() {
        val activePaths = activeFiles.values.mapTo(HashSet()) { it.absolutePath }
        val count = apksDir().listFiles()
            ?.count { it.isFile && SplitArchiveEngine.isSupportedPackageFile(it.name) && it.absolutePath !in activePaths }
            ?: 0
        _leftoverApkCount.value = count
    }

    fun deleteAllLeftoverApks(): Pair<Int, Long> {
        val activePaths = activeFiles.values.mapTo(HashSet()) { it.absolutePath }
        val files = apksDir().listFiles()
            ?.filter { it.isFile && SplitArchiveEngine.isSupportedPackageFile(it.name) && it.absolutePath !in activePaths }
            .orEmpty()
        var deleted = 0
        var freedBytes = 0L
        files.forEach { file ->
            val len = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) {
                deleted++
                freedBytes += len
            }
        }
        completedApkFiles.clear()
        refreshLeftoverApkCount()
        return deleted to freedBytes
    }

    fun takeCompletedApk(pkg: String): CompletedApk? = completedApkFiles.remove(pkg)

    private fun setState(appId: String, state: AppInstallProgress) {
        _states.update { it + (appId to state) }
    }

    private fun updateStateByEvent(appId: String, pkg: String, state: AppInstallProgress) {
        val id = appId.ifBlank { pkgToAppId[pkg] } ?: return
        setState(id, state)
    }

    private fun fallbackToReadyOrIdle(appId: String) {
        if (appId.isBlank()) return
        val cached = findCachedApk(appId)
        setState(
            appId,
            if (cached != null) {
                AppInstallProgress.ReadyToInstall(versionTag = "", filePath = cached.absolutePath)
            } else {
                AppInstallProgress.Idle
            },
        )
    }

    /**
     * Checks shortly after opening the PackageInstaller prompt from the foreground activity.
     * If the OS silently dropped the prompt without pausing our activity, fall back to ACTION_VIEW
     * or ReadyToInstall instead of stalling at 98%.
     */
    private fun armPromptVerifyWatchdog(appId: String, promptTransitionSeq: Long?) {
        installWatchdogs.remove(appId)?.cancel()
        installWatchdogs[appId] = scope.launch {
            delay(PROMPT_VERIFY_DELAY_MS)
            InstallWatcher.check(context)
            if (_states.value[appId] != AppInstallProgress.Installing) {
                installWatchdogs.remove(appId)
                return@launch
            }
            if (promptTransitionSeq != null &&
                AppInstallManager.isForegroundResumed() &&
                AppInstallManager.foregroundTransitionSeq() == promptTransitionSeq
            ) {
                val cached = findCachedApk(appId)
                val seqBeforeSystem = AppInstallManager.foregroundTransitionSeq()
                val launchedSystemUi = cached != null &&
                    SplitArchiveEngine.isSingleApkFile(cached.name) &&
                    AppInstallManager.installWithSystemInstaller(context, cached, appId)
                if (launchedSystemUi) {
                    delay(PROMPT_VERIFY_DELAY_MS)
                    InstallWatcher.check(context)
                    if (_states.value[appId] == AppInstallProgress.Installing &&
                        AppInstallManager.isForegroundResumed() &&
                        AppInstallManager.foregroundTransitionSeq() == seqBeforeSystem
                    ) {
                        fallbackToReadyOrIdle(appId)
                    } else if (_states.value[appId] == AppInstallProgress.Installing) {
                        delay(INSTALL_CALLBACK_TIMEOUT_MS)
                        InstallWatcher.check(context)
                        if (_states.value[appId] == AppInstallProgress.Installing) {
                            fallbackToReadyOrIdle(appId)
                        }
                    }
                } else {
                    fallbackToReadyOrIdle(appId)
                }
            } else {
                delay(INSTALL_CALLBACK_TIMEOUT_MS)
                InstallWatcher.check(context)
                if (_states.value[appId] == AppInstallProgress.Installing) {
                    fallbackToReadyOrIdle(appId)
                }
            }
            installWatchdogs.remove(appId)
        }
    }

    // If the system installer never sends a result, recover into ACTION_VIEW or ReadyToInstall instead of hanging at 98%.
    private fun armInstallWatchdog(appId: String, allowQuickPromptFallback: Boolean) {
        installWatchdogs.remove(appId)?.cancel()
        installWatchdogs[appId] = scope.launch {
            val stallDelay = if (allowQuickPromptFallback) PROMPT_MISSING_TIMEOUT_MS else SELF_OWNED_STALL_TIMEOUT_MS
            val seqBefore = AppInstallManager.foregroundTransitionSeq()
            delay(stallDelay)
            InstallWatcher.check(context)
            if (_states.value[appId] != AppInstallProgress.Installing) {
                installWatchdogs.remove(appId)
                return@launch
            }
            if (AppInstallManager.isForegroundResumed() && AppInstallManager.foregroundTransitionSeq() == seqBefore) {
                val cached = findCachedApk(appId)
                val launchedSystemUi = allowQuickPromptFallback &&
                    cached != null &&
                    SplitArchiveEngine.isSingleApkFile(cached.name) &&
                    AppInstallManager.installWithSystemInstaller(context, cached, appId)
                if (!launchedSystemUi) {
                    fallbackToReadyOrIdle(appId)
                    installWatchdogs.remove(appId)
                    return@launch
                }
                delay(INSTALL_CALLBACK_TIMEOUT_MS - stallDelay)
            } else {
                delay(INSTALL_CALLBACK_TIMEOUT_MS - stallDelay)
            }
            InstallWatcher.check(context)
            if (_states.value[appId] == AppInstallProgress.Installing) {
                setState(
                    appId,
                    AppInstallProgress.Failed("Android didn't confirm the install. Check the app drawer, then try again."),
                )
            }
            installWatchdogs.remove(appId)
        }
    }

    /** Confirms finished installs after the user comes back from another screen. */
    fun checkPendingInstalls(userReturned: Boolean) {
        scope.launch {
            // The installer can still be writing the package when our activity resumes.
            if (userReturned) delay(1500)
            val unfinished = InstallWatcher.check(context)
            if (!userReturned) return@launch
            unfinished.forEach { item ->
                if (_states.value[item.appId] != AppInstallProgress.Installing) return@forEach
                installWatchdogs.remove(item.appId)?.cancel()
                val cached = findCachedApk(item.appId)
                setState(
                    item.appId,
                    if (cached != null) {
                        AppInstallProgress.ReadyToInstall(versionTag = "", filePath = cached.absolutePath)
                    } else {
                        AppInstallProgress.Idle
                    },
                )
            }
        }
    }

    fun cancelDownload(appId: String) {
        installWatchdogs.remove(appId)?.cancel()
        activeJobs.remove(appId)?.cancel()
        activeFiles.remove(appId)?.delete()
        activeAppNames.remove(appId)
        setState(appId, AppInstallProgress.Idle)
        syncForegroundNotification(force = true)
        refreshLeftoverApkCount()
    }

    fun cancelAllDownloads() {
        val ids = activeJobs.keys.toList()
        ids.forEach { id ->
            installWatchdogs.remove(id)?.cancel()
            activeJobs.remove(id)?.cancel()
            activeFiles.remove(id)?.delete()
            activeAppNames.remove(id)
            setState(id, AppInstallProgress.Idle)
        }
        installWatchdogs.clear()
        _states.update { current ->
            current.mapValues { (_, st) ->
                if (st.isActiveDownload || st is AppInstallProgress.Installing) AppInstallProgress.Idle else st
            }
        }
        DownloadForegroundService.stop(context)
        refreshLeftoverApkCount()
    }

    private fun syncForegroundNotification(force: Boolean = false) {
        val snapshot = _states.value
        val activeEntries = snapshot.entries.filter { it.value.isActiveDownload }
        if (activeEntries.isEmpty()) {
            DownloadForegroundService.stop(context)
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastForegroundPushMs < 650L) return
        lastForegroundPushMs = now

        val primary = activeEntries.firstOrNull { it.value is AppInstallProgress.Downloading } ?: activeEntries.first()
        val appName = activeAppNames[primary.key] ?: primary.key
        val (done, total) = when (val st = primary.value) {
            is AppInstallProgress.Downloading -> st.downloadedBytes to st.totalBytes
            else -> 0L to 0L
        }
        DownloadForegroundService.updateProgress(
            context = context,
            appName = appName,
            downloadedBytes = done,
            totalBytes = total,
            activeCount = activeEntries.size,
        )
    }

    /** Waits until Android has reported an outcome for [appId], or it needs the user. */
    suspend fun settled(appId: String): AppInstallProgress? = states.first { states ->
        val state = states[appId]
        state != null && !state.isActiveDownload && state !is AppInstallProgress.Installing
    }[appId]

    // Three at a time. More would only split the same internet connection further.
    private val ahead = Semaphore(3)

    /** Only downloads, and waits for its turn and for the end. Lets a list load while Android asks about the first apps. */
    suspend fun fetch(
        app: HandsetAppItem,
        preferFreshRelease: Boolean = false,
        expectedVersion: String = "",
        preResolved: ResolvedReleaseAsset? = null,
    ): AppInstallProgress? {
        try {
            ahead.acquire()
        } catch (cancelled: CancellationException) {
            clearResolving(app.id)
            throw cancelled
        }
        return try {
            startDownloadAndInstall(
                app,
                preferFreshRelease = preferFreshRelease,
                expectedVersion = expectedVersion,
                preResolved = preResolved,
                install = false,
            )
            activeJobs[app.id]?.join()
            states.value[app.id]
        } finally {
            ahead.release()
        }
    }

    fun setResolving(appId: String) {
        setState(appId, AppInstallProgress.Resolving)
    }

    fun clearResolving(appId: String) {
        _states.update { current ->
            if (current[appId] == AppInstallProgress.Resolving) current + (appId to AppInstallProgress.Idle) else current
        }
    }

    fun openCachedApkWithSystemInstaller(app: HandsetAppItem, expectedVersion: String = ""): Boolean {
        val file = findCachedApk(
            appId = app.id,
            expectedVersion = expectedVersion.ifBlank { app.version },
            expectedAbi = repo.abiPreference.id,
        ) ?: findCachedApk(app.id) ?: return false
        if (!SplitArchiveEngine.isSingleApkFile(file.name)) return false
        return AppInstallManager.installWithSystemInstaller(context, file, app.id, app.packageName)
    }

    /** Installs an already-staged local APK or split bundle (.xapk, .apkm, .apks, .zip). */
    fun installLocalPackageFile(importId: String, displayName: String, file: File) {
        scope.launch {
            activeAppNames[importId] = displayName
            val archivePkg = runCatching {
                if (SplitArchiveEngine.isSingleApkFile(file.name)) {
                    context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)?.packageName
                } else null
            }.getOrNull().orEmpty()
            if (archivePkg.isNotBlank()) {
                pkgToAppId[archivePkg] = importId
            }
            setState(importId, AppInstallProgress.Installing)
            val result = AppInstallManager.installApk(
                context = context,
                apkFile = file,
                expectedPackage = archivePkg,
                useShizuku = false,
                appId = importId,
                appName = displayName,
            )
            result.onFailure { t ->
                setState(importId, AppInstallProgress.Failed(friendlyError(t, "Could not install $displayName")))
                InstallEvents.emit(
                    InstallEvent.Failure(
                        packageName = archivePkg,
                        message = friendlyError(t, "Could not install $displayName"),
                        appId = importId,
                    ),
                )
            }
            if (result.isSuccess && _states.value[importId] == AppInstallProgress.Installing) {
                armInstallWatchdog(importId, allowQuickPromptFallback = true)
            }
        }
    }

    fun startDownloadAndInstall(
        app: HandsetAppItem,
        forceRedownload: Boolean = false,
        preferFreshRelease: Boolean = false,
        expectedVersion: String = "",
        preferSystemUi: Boolean = false,
        preResolved: ResolvedReleaseAsset? = null,
        /** False only downloads, for an install the person starts later. */
        install: Boolean = true,
        /** A file fetched earlier that way. */
        downloaded: File? = null,
    ) {
        // A second tap while the first is still working would write the same file twice.
        if (activeJobs[app.id]?.isActive == true) return
        // APKMirror blocks direct downloads, so the person picks the file on its page.
        if (ApkMirror.isApkMirror(app.downloadUrl)) {
            val page = Intent(Intent.ACTION_VIEW, Uri.parse(app.downloadUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val opened = runCatching { context.startActivity(page) }.isSuccess
            setState(
                app.id,
                if (opened) AppInstallProgress.Idle else AppInstallProgress.Failed("No browser to open APKMirror"),
            )
            return
        }
        if (app.packageName.isNotBlank()) {
            pkgToAppId[app.packageName] = app.id
        }
        val cleanName = app.name.removeSuffix("*")
        activeAppNames[app.id] = cleanName
        val targetVer = expectedVersion.ifBlank { preResolved?.versionTag.orEmpty() }.ifBlank { app.version }
        setState(app.id, AppInstallProgress.Resolving)

        val job = scope.launch(start = CoroutineStart.LAZY) {
            var partFile: File? = null
            try {
                val cachedFile = downloaded ?: if (!forceRedownload && preResolved == null) {
                    findCachedApk(
                        appId = app.id,
                        expectedVersion = targetVer,
                        expectedAbi = repo.abiPreference.id,
                    )
                } else {
                    null
                }

                val finalApkFile: File
                val resolvedVersionTag: String
                if (cachedFile != null && cachedFile.exists() && cachedFile.length() > 0L) {
                    finalApkFile = cachedFile
                    resolvedVersionTag = targetVer
                } else {
                    syncForegroundNotification(force = true)
                    var resolved = preResolved ?: repo.resolveBestApk(
                        app = app,
                        preferFreshRelease = preferFreshRelease,
                    ).getOrThrow()

                    val apkDir = apksDir().apply { mkdirs() }
                    val effectiveAbi = preResolved?.abiMatch?.ifBlank { repo.abiPreference.id } ?: repo.abiPreference.id
                    var finalName = buildCachedFileName(
                        appId = app.id,
                        versionTag = resolved.versionTag.ifBlank { targetVer },
                        abiId = effectiveAbi,
                        assetName = resolved.assetName,
                    )
                    var finalTarget = File(apkDir, finalName)
                    partFile = File(apkDir, "$finalName.part")
                    activeFiles[app.id] = partFile

                    suspend fun streamWithThrottledUi(url: String, dest: File, sizeHint: Long, parts: List<ApkPart> = emptyList()) {
                        val lastUiMs = longArrayOf(0L)
                        val report: (Long, Long) -> Unit = { done, total ->
                            coroutineContext.ensureActive()
                            val now = System.currentTimeMillis()
                            val atEnd = total > 0L && done >= total
                            if (atEnd || now - lastUiMs[0] >= 150L) {
                                lastUiMs[0] = now
                                setState(app.id, AppInstallProgress.Downloading(done, total))
                                syncForegroundNotification(force = false)
                            }
                        }
                        if (parts.isEmpty()) downloadStreaming(url, dest, sizeHint, report) else downloadParts(parts, dest, report)
                    }

                    setState(app.id, AppInstallProgress.Downloading(0L, resolved.sizeBytes))
                    syncForegroundNotification(force = true)
                    try {
                        streamWithThrottledUi(resolved.downloadUrl, partFile, resolved.sizeBytes, resolved.parts)
                    } catch (primaryErr: Throwable) {
                        if (primaryErr is CancellationException) throw primaryErr
                        partFile.delete()

                        val fallbackUrl = resolved.fallbackDownloadUrl.ifBlank { FdroidPage.mirrorOf(resolved.downloadUrl) }
                        val triedFallback = if (fallbackUrl.isNotBlank() && fallbackUrl != resolved.downloadUrl) {
                            runCatching {
                                setState(app.id, AppInstallProgress.Downloading(0L, resolved.sizeBytes))
                                syncForegroundNotification(force = true)
                                streamWithThrottledUi(fallbackUrl, partFile, resolved.sizeBytes)
                            }.onFailure { if (it is CancellationException) throw it }.isSuccess
                        } else {
                            false
                        }

                        if (!triedFallback) {
                            // Self-heal stale 404/403 URLs (common when Tier 3 or catalog.json tag was rotated upstream)
                            val canHeal = !resolved.older &&
                                (preResolved != null || !preferFreshRelease || primaryErr is HttpDownloadStatusException)
                            if (!canHeal) throw primaryErr

                            setState(app.id, AppInstallProgress.Resolving)
                            val abiOverride = preResolved?.abiMatch
                                ?.takeIf { it.isNotBlank() && it != "other-abi" }
                                ?.let { AbiChoice.fromId(it) }
                            val refreshed = runCatching {
                                repo.resolveBestApk(
                                    app = app,
                                    preferFreshRelease = true,
                                    abiOverride = abiOverride,
                                ).getOrThrow()
                            }.getOrNull() ?: throw primaryErr

                            if (refreshed.downloadUrl == resolved.downloadUrl && refreshed.fallbackDownloadUrl.isBlank()) {
                                throw primaryErr
                            }
                            resolved = refreshed
                            finalName = buildCachedFileName(
                                appId = app.id,
                                versionTag = resolved.versionTag.ifBlank { targetVer },
                                abiId = resolved.abiMatch.ifBlank { effectiveAbi },
                                assetName = resolved.assetName,
                            )
                            finalTarget = File(apkDir, finalName)
                            val newPart = File(apkDir, "$finalName.part")
                            partFile = newPart
                            activeFiles[app.id] = newPart
                            setState(app.id, AppInstallProgress.Downloading(0L, resolved.sizeBytes))
                            syncForegroundNotification(force = true)
                            streamWithThrottledUi(resolved.downloadUrl, newPart, resolved.sizeBytes, resolved.parts)
                        }
                    }

                    resolvedVersionTag = resolved.versionTag.ifBlank { targetVer }
                    val completedPart = partFile ?: error("Missing downloaded file")

                    coroutineContext.ensureActive()
                    setState(app.id, AppInstallProgress.VerifyingSignature)
                    syncForegroundNotification(force = true)
                    if (app.signingFingerprint.isNotBlank() &&
                        !SignatureVerifier.verify(context, completedPart, app.signingFingerprint).matchesExpected
                    ) {
                        error("This file is not signed by the developer of $cleanName, so it was not installed.")
                    }

                    // Remove older cached APK versions for this appId once the new file is complete & verified.
                    val keyPrefix = "${cacheKey(app.id)}__v_"
                    apkDir.listFiles()?.forEach { existing ->
                        if (existing.isFile &&
                            existing.name.startsWith(keyPrefix) &&
                            SplitArchiveEngine.isSupportedPackageFile(existing.name) &&
                            existing.absolutePath != finalTarget.absolutePath
                        ) {
                            existing.delete()
                        }
                    }
                    if (finalTarget.exists()) finalTarget.delete()
                    if (!completedPart.renameTo(finalTarget)) {
                        completedPart.copyTo(finalTarget, overwrite = true)
                        completedPart.delete()
                    }
                    partFile = null
                    finalApkFile = finalTarget
                }

                coroutineContext.ensureActive()
                if (!install) {
                    setState(app.id, AppInstallProgress.ReadyToInstall(resolvedVersionTag, finalApkFile.absolutePath))
                    return@launch
                }
                val archivePackage = runCatching {
                    context.packageManager.getPackageArchiveInfo(finalApkFile.absolutePath, 0)?.packageName
                }.getOrNull().orEmpty()
                val effectivePackage = archivePackage.ifBlank { app.packageName }
                if (effectivePackage.isNotBlank()) {
                    pkgToAppId[effectivePackage] = app.id
                }

                completedApkFiles[effectivePackage.ifBlank { app.id }] = CompletedApk(
                    appId = app.id,
                    appName = cleanName,
                    file = finalApkFile,
                    versionTag = resolvedVersionTag,
                )

                // Notify the user so even if they're in another app they can tap "Ready to install".
                DownloadForegroundService.showReadyToInstallNotification(
                    context = context,
                    appId = app.id,
                    appName = cleanName,
                    versionTag = resolvedVersionTag,
                    apkPath = finalApkFile.absolutePath,
                )

                val allowQuickFallback = !preferSystemUi &&
                    !AppInstallManager.isInstalledByThisStore(context, effectivePackage)
                setState(app.id, AppInstallProgress.Installing)
                AppInstallManager.installApk(
                    context = context,
                    apkFile = finalApkFile,
                    expectedPackage = effectivePackage,
                    useShizuku = useShizuku,
                    useRoot = useRoot,
                    installerApp = installerApp,
                    appId = app.id,
                    appName = cleanName,
                    preferSystemUi = preferSystemUi,
                ).getOrThrow()
                if (_states.value[app.id] == AppInstallProgress.Installing) {
                    armInstallWatchdog(app.id, allowQuickFallback)
                }
            } catch (ce: CancellationException) {
                // After Cancel the files and state are already reset, and may belong to a newer download.
                if (activeJobs[app.id] === coroutineContext.job) {
                    partFile?.delete()
                    setState(app.id, AppInstallProgress.Idle)
                }
                throw ce
            } catch (t: Throwable) {
                partFile?.delete()
                setState(app.id, AppInstallProgress.Failed(friendlyError(t, "Download failed")))
            } finally {
                if (activeJobs.remove(app.id, coroutineContext.job)) {
                    activeFiles.remove(app.id)
                    activeAppNames.remove(app.id)
                }
                syncForegroundNotification(force = true)
                refreshLeftoverApkCount()
            }
        }
        activeJobs[app.id] = job
        job.start()
    }

    internal class HttpDownloadStatusException(val statusCode: Int, message: String) : IllegalStateException(message)

    private fun isRetryableDownloadFailure(t: Throwable): Boolean = when (t) {
        is CancellationException -> false
        is HttpDownloadStatusException -> t.statusCode == 408 || t.statusCode == 429 || t.statusCode >= 500
        else -> true
    }

    /** Puts an app's files into one .apks, which the install step already knows how to take apart. */
    private suspend fun downloadParts(parts: List<ApkPart>, dest: File, onProgress: (Long, Long) -> Unit) {
        val total = parts.sumOf { it.sizeBytes }
        val received = AtomicLongArray(parts.size)
        // A name of its own, so a cancelled try cannot delete the files of the next one.
        val stamp = System.nanoTime()
        // Names that are cleared at the next start if the app is closed midway.
        val pieces = parts.indices.map { File("${dest.path}.$stamp.$it.seg") }
        try {
            coroutineScope {
                parts.forEachIndexed { index, part ->
                    launch(Dispatchers.IO) {
                        downloadStreaming(part.url, pieces[index], part.sizeBytes) { done, _ ->
                            received.set(index, done)
                            onProgress(parts.indices.sumOf(received::get), total)
                        }
                        check(part.sha256.isEmpty() || pieces[index].sha256().equals(part.sha256, ignoreCase = true)) {
                            "A downloaded file was damaged. Try again."
                        }
                    }
                }
            }
            ZipOutputStream(dest.outputStream().buffered()).use { zip ->
                zip.setLevel(Deflater.NO_COMPRESSION)
                parts.forEachIndexed { index, part ->
                    zip.putNextEntry(ZipEntry(part.name))
                    pieces[index].inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    pieces[index].delete()
                }
            }
        } finally {
            pieces.forEach { it.delete() }
        }
    }

    private suspend fun downloadStreaming(
        url: String,
        dest: File,
        knownSize: Long,
        onProgress: (Long, Long) -> Unit,
    ) {
        val maxAttempts = 3
        var lastError: Throwable? = null
        for (attempt in 1..maxAttempts) {
            coroutineContext.ensureActive()
            if (attempt > 1) {
                BackupDns.forget()
                delay(1_200L)
            }
            try {
                downloadAttempt(url, dest, knownSize, onProgress)
                return
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                if (attempt >= maxAttempts || !isRetryableDownloadFailure(t)) {
                    throw t
                }
            }
        }
        throw lastError ?: IllegalStateException("Download failed")
    }

    private suspend fun downloadAttempt(
        url: String,
        dest: File,
        knownSize: Long,
        onProgress: (Long, Long) -> Unit,
    ) {
        val existingBytes = if (dest.exists()) dest.length() else 0L
        if (knownSize > 0L && existingBytes == knownSize) {
            onProgress(existingBytes, knownSize)
            return
        }
        val requestOffset = if (existingBytes > 0L && (knownSize <= 0L || existingBytes < knownSize)) {
            existingBytes
        } else {
            if (existingBytes > 0L) dest.delete()
            0L
        }

        // In pieces, over several connections, when the file is large enough and the server allows it.
        if (requestOffset == 0L && (knownSize == 0L || knownSize >= 3L * 1024L * 1024L)) {
            val probe = probeRangeSupport(url)
            if (probe != null && probe.acceptsRanges && probe.totalLength >= 3L * 1024L * 1024L) {
                val multiRes = runCatching {
                    downloadMultiSegment(
                        url = probe.finalUrl,
                        dest = dest,
                        totalLength = probe.totalLength,
                        onProgress = onProgress,
                    )
                }
                if (multiRes.isSuccess) return
                val err = multiRes.exceptionOrNull()
                if (err is CancellationException) throw err
                dest.delete()
            }
        }

        downloadSingleStream(
            url = url,
            dest = dest,
            knownSize = knownSize,
            requestOffset = requestOffset,
            onProgress = onProgress,
        )
    }

    private data class RangeProbe(
        val finalUrl: String,
        val totalLength: Long,
        val acceptsRanges: Boolean,
    )

    // Asks for one byte. Some servers send a HEAD request nowhere, but this one follows the same way as the download.
    private fun probeRangeSupport(url: String): RangeProbe? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Handset-Store/1.0")
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=0-0")
            .build()
        HttpClientProvider.apkOkHttpClient.newCall(req).execute().use { resp ->
            if (resp.code == 403 || resp.code == 404 || resp.code == 410) {
                throw HttpDownloadStatusException(resp.code, "HTTP ${resp.code} downloading APK")
            }
            if (!resp.isSuccessful) return@use null
            val length = resp.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: 0L
            RangeProbe(resp.request.url.toString(), length, resp.code == 206)
        }
    }.getOrElse { err ->
        if (err is HttpDownloadStatusException) throw err
        null
    }

    private suspend fun downloadMultiSegment(
        url: String,
        dest: File,
        totalLength: Long,
        onProgress: (Long, Long) -> Unit,
    ) {
        dest.parentFile?.mkdirs()
        // Written aside: a .part must only hold bytes received in order, or a resume would take
        // the holes of an interrupted parallel download for a finished file.
        // Named per try, so a cancelled one cannot delete the file of the next.
        val work = File("${dest.path}.${System.nanoTime()}.seg")
        try {
            downloadPieces(HttpClientProvider.apkOkHttpClient, url, work, totalLength, onProgress)
            check(work.renameTo(dest)) { "Could not save the download" }
        } finally {
            work.delete()
        }
    }

    private suspend fun downloadSingleStream(
        url: String,
        dest: File,
        knownSize: Long,
        requestOffset: Long,
        onProgress: (Long, Long) -> Unit,
    ) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Handset-Store/1.0")
            .header("Accept-Encoding", "identity")
            .apply {
                if (requestOffset > 0L) {
                    header("Range", "bytes=$requestOffset-")
                }
            }
            .build()

        HttpClientProvider.apkOkHttpClient.newCall(req).execute().use { resp ->
            if (resp.code == 416) {
                dest.delete()
                throw HttpDownloadStatusException(416, "Range reset needed (HTTP 416)")
            }
            if (!resp.isSuccessful) {
                throw HttpDownloadStatusException(
                    resp.code,
                    "HTTP ${resp.code} downloading APK",
                )
            }
            val resuming = resp.code == 206 && requestOffset > 0L
            val startBytes = if (resuming) requestOffset else 0L
            val remainingLength = resp.body?.contentLength()?.takeIf { it > 0L } ?: 0L
            val total = when {
                resuming && remainingLength > 0L -> startBytes + remainingLength
                !resuming && remainingLength > 0L -> remainingLength
                else -> knownSize
            }
            val body = resp.body ?: error("Empty response body")
            val buffer = ByteArray(256 * 1024)
            var downloaded = startBytes
            if (downloaded > 0L) {
                onProgress(downloaded, total)
            }
            // Opening the file empties it, and after Cancel it may belong to a newer download.
            coroutineContext.ensureActive()
            BufferedOutputStream(FileOutputStream(dest, resuming), 256 * 1024).use { out ->
                body.byteStream().use { input ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                    out.flush()
                }
            }
            onProgress(downloaded, total)
        }
    }
}

/**
 * Calls [readFrom] until [length] bytes have arrived, each time asking from where the last try stopped,
 * so a dropped connection costs one part of a download and not all of it. Gives up after [attempts]
 * tries in a row that bring nothing.
 */
internal suspend fun resumeUntilComplete(
    length: Long,
    attempts: Int = 4,
    pause: suspend (Int) -> Unit = { delay(1_000L * it) },
    readFrom: suspend (done: Long, onBytes: (Int) -> Unit) -> Unit,
) {
    var done = 0L
    var failures = 0
    while (done < length) {
        val before = done
        var cause: IOException? = null
        try {
            readFrom(done) { done += it }
        } catch (dropped: IOException) {
            cause = dropped
        }
        if (done >= length) return
        failures = if (done > before) 1 else failures + 1
        if (failures >= attempts) throw cause ?: IOException("Download stopped at $done of $length bytes")
        pause(failures)
    }
}

internal fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
