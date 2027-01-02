package app.handset.store.engine

import app.handset.store.ui.theme.HandsetColors
import androidx.compose.ui.graphics.toArgb
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.handset.store.HandsetApp
import app.handset.store.StoreActivity
import app.handset.store.R
import app.handset.store.data.local.HandsetDatabase
import app.handset.store.data.local.UserPreferences
import app.handset.store.data.repo.CatalogRepository
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

internal fun updateTitle(names: List<String>): String =
    if (names.size == 1) "${names[0]} has an update" else "${names.size} apps have updates"

internal fun updateText(names: List<String>): String = when (names.size) {
    1 -> "Tap to install it."
    2 -> "${names[0]} and ${names[1]}"
    3 -> "${names[0]}, ${names[1]} and ${names[2]}"
    else -> "${names[0]}, ${names[1]} and ${names.size - 2} more"
}

class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = HandsetDatabase.get(applicationContext)
        val repo = (applicationContext as HandsetApp).repo
        val prefs = UserPreferences(applicationContext)
        val installedPkgs = DeviceScannerEngine.getInstalledPackagesMap(applicationContext)
        if (installedPkgs.isEmpty()) return Result.success()

        repo.syncCatalogData()
        val cached = repo.observeAllApps().first()
        val hasSelf = cached.any { it.packageName == CatalogRepository.HANDSET_STORE_PACKAGE }
        val radar = (applicationContext as HandsetApp).radar
        radar.refreshAll()
        val apps = (if (hasSelf) cached else cached + repo.selfStoreFallbackItem()) + db.dao().getRadarRepos().map(radar::toAppItem)
        val matchingIds = apps.filter { it.packageName in installedPkgs }.map { it.id }
        if (matchingIds.isEmpty()) return Result.success()

        val versions = repo.checkLatestVersions(matchingIds)
        val satisfied = prefs.getSatisfiedUpdates()
        val matches = DeviceScannerEngine.matchInstalledCatalogApps(
            context = applicationContext,
            catalogApps = apps,
            latestVersions = versions,
            satisfiedUpdates = satisfied,
            heldUpdates = prefs.getHeldUpdates(),
            sources = prefs.updateSources(),
            trust = repo.trust,
        )
        val updates = matches.filter { it.hasUpdate && !it.isPendingBuild }
        val ready = updates.map { "${it.app.packageName} ${it.latestVersion}" }.toSet()
        // Several checks a day must not repeat the same news.
        val told = prefs.updatesTold()
        if ((ready - told).isNotEmpty()) {
            // The new ones come first, so the alert never repeats the last one.
            val (old, new) = updates.partition { "${it.app.packageName} ${it.latestVersion}" in told }
            postNotification((new + old).map { it.app.name.removeSuffix("*") }.distinct())
        }
        prefs.setUpdatesTold(ready)
        return Result.success()
    }

    private fun postNotification(names: List<String>) {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = "handset_updates"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "App Updates", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(ch)
        }
        val launchIntent = Intent(applicationContext, StoreActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = Uri.parse("handset://updates")
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val contentIntent = PendingIntent.getActivity(applicationContext, 1042, launchIntent, piFlags)
        val notif = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.drawable.ic_notification_handset)
            .setColor(HandsetColors.BrandBlue.toArgb())
            .setContentTitle(updateTitle(names))
            .setContentText(updateText(names))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()
        nm.notify(1042, notif)
    }

    companion object {
        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "handset_daily_update_check",
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}
