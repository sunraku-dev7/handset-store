package app.handset.store.engine

import app.handset.store.ui.theme.HandsetColors
import androidx.compose.ui.graphics.toArgb
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.handset.store.StoreActivity
import app.handset.store.SwapActivity
import app.handset.store.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Event bus allowing notification actions (e.g., "Stop") to control active downloads.
 */
object DownloadServiceControlBus {
    private val _stopAll = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val stopAll: SharedFlow<Unit> = _stopAll.asSharedFlow()

    fun emitStopAll() {
        _stopAll.tryEmit(Unit)
    }
}

/**
 * Keeps APK downloads alive cleanly when the user switches to other apps,
 * and posts ready-to-install notifications when downloads complete.
 */
class DownloadForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannels(this)
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                isServiceForeground = false
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CANCEL_ALL_FROM_NOTIF -> {
                isServiceForeground = false
                DownloadServiceControlBus.emitStopAll()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Downloading APK…" }
        val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE).orEmpty().ifBlank { "Working in background" }
        val progressPct = intent?.getIntExtra(EXTRA_PROGRESS_PCT, -1) ?: -1
        val notification = buildProgressNotification(this, title, subtitle, progressPct)

        // Android refuses this in the background, or once the day's allowance is used. The download goes on without it.
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFY_ID_PROGRESS,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(NOTIFY_ID_PROGRESS, notification)
            }
        }.isSuccess
        starting = false
        if (!started) {
            refused = true
            stopWhenStarted = false
            stopSelf()
            return START_NOT_STICKY
        }
        isServiceForeground = true
        if (stopWhenStarted) {
            stopWhenStarted = false
            stopForegroundCompat()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Android 15 allows six hours a day, and closes the app if the service stays after that. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        refused = true
        stopForegroundCompat()
        stopSelf()
    }

    override fun onDestroy() {
        isServiceForeground = false
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun stopForegroundCompat() {
        isServiceForeground = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            stopForeground(true)
        }
    }

    companion object {
        const val CHANNEL_DOWNLOADS = "handset_downloads"
        const val CHANNEL_INSTALLS = "handset_installs"
        const val NOTIFY_ID_PROGRESS = 4011

        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SUBTITLE = "extra_subtitle"
        const val EXTRA_PROGRESS_PCT = "extra_progress_pct"
        private const val NOTIFY_ID_WAITING = 4099

        /** The manifest alias of MainActivity that only this app can open. */
        const val INSTALL_ENTRY = "app.handset.store.InstallEntry"
        const val EXTRA_INSTALL_APP_ID = "handset_install_app_id"
        const val EXTRA_INSTALL_APK_PATH = "handset_install_apk_path"

        private const val ACTION_UPDATE = "app.handset.store.action.DOWNLOAD_UPDATE"
        private const val ACTION_STOP_SERVICE = "app.handset.store.action.DOWNLOAD_STOP"
        private const val ACTION_CANCEL_ALL_FROM_NOTIF = "app.handset.store.action.DOWNLOAD_CANCEL_ALL"

        @Volatile
        private var isServiceForeground: Boolean = false

        // Android crashes the app if the service is stopped between startForegroundService and
        // startForeground, which a download that fails at once would do.
        @Volatile
        private var starting = false

        @Volatile
        private var stopWhenStarted = false

        /** Android turned the service down, so it is not asked again for these downloads. */
        @Volatile
        private var refused = false

        fun ensureChannels(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_DOWNLOADS) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_DOWNLOADS,
                        "App Downloads",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "Background APK download progress"
                        setShowBadge(false)
                    },
                )
            }
            if (nm.getNotificationChannel(CHANNEL_INSTALLS) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_INSTALLS,
                        "Ready to Install",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        description = "Notifications when downloaded APKs are ready to install"
                    },
                )
            }
        }

        fun updateProgress(
            context: Context,
            appName: String,
            downloadedBytes: Long,
            totalBytes: Long,
            activeCount: Int,
        ) {
            ensureChannels(context)
            val pct = if (totalBytes > 0L) {
                ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
            } else {
                -1
            }
            val title = if (activeCount > 1) {
                "Downloading $appName (+${activeCount - 1} queued)"
            } else {
                "Downloading $appName"
            }
            val subtitle = when {
                pct >= 0 && totalBytes > 0L -> {
                    val doneMb = downloadedBytes / (1024f * 1024f)
                    val totalMb = totalBytes / (1024f * 1024f)
                    String.format(java.util.Locale.US, "%d%% · %.1f / %.1f MB", pct, doneMb, totalMb)
                }
                downloadedBytes > 0L -> String.format(java.util.Locale.US, "%.1f MB downloaded", downloadedBytes / (1024f * 1024f))
                else -> "Resolving release…"
            }
            if (isServiceForeground) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                runCatching { nm.notify(NOTIFY_ID_PROGRESS, buildProgressNotification(context, title, subtitle, pct)) }
                return
            }
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SUBTITLE, subtitle)
                putExtra(EXTRA_PROGRESS_PCT, pct)
            }
            if (refused) return
            stopWhenStarted = false
            starting = true
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { starting = false }
        }

        fun stop(context: Context) {
            refused = false
            isServiceForeground = false
            if (starting) {
                stopWhenStarted = true
            } else {
                runCatching {
                    context.stopService(Intent(context, DownloadForegroundService::class.java))
                }
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFY_ID_PROGRESS)
        }

        fun showReadyToInstallNotification(
            context: Context,
            appId: String,
            appName: String,
            versionTag: String,
            apkPath: String = "",
            confirmIntent: Intent? = null,
        ) {
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notifId = 4100 + (appId.hashCode() and 0x0FFF)
            val immFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            val pending = if (confirmIntent != null) {
                confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                PendingIntent.getActivity(context, notifId, confirmIntent, immFlags)
            } else {
                val tapIntent = Intent().setClassName(context, INSTALL_ENTRY).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(EXTRA_INSTALL_APP_ID, appId)
                    if (apkPath.isNotBlank()) putExtra(EXTRA_INSTALL_APK_PATH, apkPath)
                }
                PendingIntent.getActivity(context, notifId, tapIntent, immFlags)
            }

            val verLabel = versionTag.takeIf { it.isNotBlank() && !it.equals("latest", true) }
            val text = if (verLabel != null) {
                "$verLabel is downloaded. Tap to install."
            } else {
                "Downloaded. Tap to install."
            }

            val notification = NotificationCompat.Builder(context, CHANNEL_INSTALLS)
                .setSmallIcon(R.drawable.ic_notification_handset)
                .setColor(HandsetColors.BrandBlue.toArgb())
                .setContentTitle("Ready to install · $appName")
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .addAction(0, "Install", pending)
                .build()

            runCatching { nm.notify(notifId, notification) }
        }

        /** One note for everything that waited for Wi-Fi. */
        fun showWaitingReady(context: Context, names: List<String>) {
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val open = PendingIntent.getActivity(
                context,
                NOTIFY_ID_WAITING,
                SwapActivity.waiting(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_INSTALLS)
                .setSmallIcon(R.drawable.ic_notification_handset)
                .setColor(HandsetColors.BrandBlue.toArgb())
                .setContentTitle(if (names.size == 1) "${names.first()} is ready" else "${names.size} apps from earlier are ready")
                .setContentText(if (names.size == 1) "Tap to install" else "Tap to install ${names.joinToString()}")
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            runCatching { nm.notify(NOTIFY_ID_WAITING, notification) }
        }

        fun clearReadyNotification(context: Context, appId: String) {
            if (appId.isBlank()) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notifId = 4100 + (appId.hashCode() and 0x0FFF)
            nm.cancel(notifId)
        }

        private fun buildProgressNotification(
            context: Context,
            title: String,
            subtitle: String,
            progressPct: Int,
        ): Notification {
            val immFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val openAppIntent = PendingIntent.getActivity(
                context,
                NOTIFY_ID_PROGRESS,
                Intent(context, StoreActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                immFlags,
            )
            val stopIntent = PendingIntent.getService(
                context,
                NOTIFY_ID_PROGRESS + 1,
                Intent(context, DownloadForegroundService::class.java).apply {
                    action = ACTION_CANCEL_ALL_FROM_NOTIF
                },
                immFlags,
            )
            return NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
                .setSmallIcon(R.drawable.ic_notification_handset)
                .setColor(HandsetColors.BrandBlue.toArgb())
                .setContentTitle(title)
                .setContentText(subtitle)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openAppIntent)
                .setProgress(100, progressPct.coerceIn(0, 100), progressPct < 0)
                .addAction(0, "Stop", stopIntent)
                .build()
        }
    }
}
