package app.handset.store.engine

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Confirms installs by looking at the package itself. Android's installer screen, opened
 * with ACTION_VIEW, never reports back, and some devices drop session callbacks.
 */
object InstallWatcher {

    data class Pending(
        val appId: String,
        val packageName: String,
        /** `lastUpdateTime` before the install started, or null when it was not installed. */
        val updatedBefore: Long?,
        val usedSystemScreen: Boolean,
        val prompted: Boolean = false,
    )

    private val pending = ConcurrentHashMap<String, Pending>()

    fun expect(context: Context, appId: String, packageName: String, usedSystemScreen: Boolean) {
        if (packageName.isBlank()) return
        pending[packageName] = Pending(appId, packageName, lastUpdateTime(context, packageName), usedSystemScreen)
    }

    fun markPrompted(packageName: String) {
        if (packageName.isBlank()) return
        pending.computeIfPresent(packageName) { _, item ->
            if (item.prompted) item else item.copy(prompted = true)
        }
    }

    fun forget(packageName: String) {
        pending.remove(packageName)
    }

    internal fun shouldClearAsUnfinished(item: Pending): Boolean =
        item.usedSystemScreen || item.prompted

    /** True once the package has been installed or replaced since [expect]. */
    fun hasChanged(updatedBefore: Long?, updatedNow: Long?): Boolean =
        updatedNow != null && updatedNow != updatedBefore

    /**
     * Reports every finished install through [InstallEvents] and returns the installs whose
     * prompt or system screen was shown and have not changed anything yet.
     */
    fun check(context: Context): List<Pending> {
        val unfinished = ArrayList<Pending>()
        pending.values.toList().forEach { item ->
            if (hasChanged(item.updatedBefore, lastUpdateTime(context, item.packageName))) {
                // remove() keeps the broadcast and the resume check from reporting twice.
                if (pending.remove(item.packageName, item)) {
                    DownloadForegroundService.clearReadyNotification(context, item.appId)
                    InstallEvents.emit(InstallEvent.Success(item.packageName, item.appId))
                }
            } else if (shouldClearAsUnfinished(item)) {
                unfinished += item
            }
        }
        return unfinished
    }

    private fun lastUpdateTime(context: Context, packageName: String): Long? = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(packageName, 0).lastUpdateTime
    }.getOrNull()
}
