package app.handset.store.engine

import android.content.Context
import android.content.pm.PackageInfo
import app.handset.store.data.local.HandsetDatabase
import app.handset.store.data.local.UserPreferences
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.OnPhone
import app.handset.store.data.model.TrustTier
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.weekOf
import app.handset.store.ui.screens.SavedSoFar
import app.handset.store.ui.screens.lastMonth
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first

private const val DAY_MS = 24 * 60 * 60_000L

/** What the store's apps on this phone replace. Null when they replace nothing we know of. */
fun savedSoFar(context: Context, repo: CatalogRepository, storeApps: List<HandsetAppItem>, onPhone: OnPhone, currency: String): SavedSoFar? {
    val (from, until, month) = lastMonth(LocalDate.now())
    val apps = storeApps.filter { it in onPhone }.distinctBy { it.packageName }
    val plans = apps.mapNotNull { app -> app.savingsKey?.let { ReceiptEngine.computeSavingsDetail(repo.prices[it], currency) } }
        .filter { !it.isOneTime }.distinctBy { it.service }
    val originals = apps.associateWith(repo::originalOf)
    return SavedSoFar(
        apps = apps.size,
        plans = plans.size,
        worth = plans.sumOf { it.amount },
        currency = currency,
        adFree = apps.count { originals[it]?.second?.ads == true || repo.trust.of(it)?.adsBlocked == true },
        trackers = originals.values.mapNotNull { it?.first }.distinct().sumOf { repo.trackers[it]?.count ?: 0 },
        fresh = apps.count {
            AppInstallManager.isInstalledByThisStore(context, it.packageName) && (about(context, it.packageName)?.firstInstallTime ?: 0) in from until until
        },
        month = month,
    ).takeIf { it.lines().isNotEmpty() }
}

private fun about(context: Context, packageName: String): PackageInfo? =
    runCatching { context.packageManager.getPackageInfo(packageName, 0) }.getOrNull()

/** One notification on Sunday, and only when the week has something to tell. It can be switched off in Settings. */
object WeekSummary {
    private fun store(context: Context) = context.getSharedPreferences("handset_announcements", Context.MODE_PRIVATE)

    fun isOn(context: Context) = store(context).getBoolean("summary_on", true)

    fun set(context: Context, on: Boolean) = store(context).edit().putBoolean("summary_on", on).apply()

    class Note(val title: String, val text: String, val link: String)

    /** Money saved is the same every week, so on its own it is no reason to write. */
    internal fun noteOf(saved: SavedSoFar?, updated: Int, waiting: Int, newApp: HandsetAppItem?): Note? {
        val name = newApp?.name?.removeSuffix("*")
        val title = when {
            updated > 0 -> if (updated == 1) "1 app updated this week" else "$updated apps updated this week"
            name != null -> "New this week: $name"
            waiting > 0 -> if (waiting == 1) "1 update is waiting" else "$waiting updates are waiting"
            else -> return null
        }
        val text = listOfNotNull(
            saved?.takeIf { it.worth > 0 }?.let { "Your free apps save you ${it.money} a year." },
            if (updated > 0 && waiting > 0) (if (waiting == 1) "1 more is waiting." else "$waiting more are waiting.") else null,
            newApp?.let { app ->
                val what = app.summary.substringBefore('\n').take(90).trimEnd('.', ' ')
                if (updated > 0) "New in the store: $name. $what." else "$what."
            },
        ).joinToString(" ")
        return Note(title, text.ifEmpty { "Open Handset to install." }, if (newApp != null) "handset://app/${newApp.id}" else "handset://updates")
    }

    /** An app that came to the store since [since] (yyyy-MM-dd) and does the job of one on this phone, or of the kind it has most of. */
    internal fun pickNew(apps: List<HandsetAppItem>, onPhone: OnPhone, since: String): HandsetAppItem? {
        val (mine, others) = apps.partition { it in onPhone }
        val fresh = others.filter { it.addedAt >= since && it.trustTier == TrustTier.VERIFIED_SOURCE && !it.id.startsWith("radar:") && it.summary.isNotBlank() }
        val liked = mine.groupingBy { it.category }.eachCount().maxByOrNull { it.value }?.key
        return fresh.filter { app -> app.replaces.any { it in onPhone.packages } }.maxByOrNull { it.stars }
            ?: fresh.filter { it.category == liked }.maxByOrNull { it.stars }
    }

    /** The note for this week, once, on Sunday during the day. */
    suspend fun take(context: Context, repo: CatalogRepository, now: LocalDateTime = LocalDateTime.now()): Note? {
        val week = weekOf(now.toLocalDate())
        if (!isOn(context) || now.dayOfWeek != DayOfWeek.SUNDAY || now.hour !in 10..20 || store(context).getLong("summary_week", -1) == week) return null
        val prefs = UserPreferences(context)
        val apps = repo.observeAllApps().first()
        if (apps.isEmpty()) return null
        val onPhone = OnPhone(DeviceScannerEngine.getInstalledPackagesMap(context).keys, DeviceScannerEngine.originalsOnPhone(context, apps, repo.trust))
        val weekAgo = System.currentTimeMillis() - 7 * DAY_MS
        val radar = HandsetDatabase.get(context).dao().getRadarRepos().map { it.packageName }
        val updated = (apps.map { it.packageName } + radar).distinct().filter { it in onPhone.packages }.count { pkg ->
            about(context, pkg)?.let { it.lastUpdateTime > weekAgo && it.lastUpdateTime - it.firstInstallTime > 60_000 } == true &&
                AppInstallManager.isInstalledByThisStore(context, pkg)
        }
        // Kept as "package version". What was updated since is no longer waiting.
        val waiting = prefs.updatesTold().count { told -> about(context, told.substringBefore(' '))?.let { it.versionName != told.substringAfter(' ') } == true }
        val saved = savedSoFar(context, repo, apps, onPhone, prefs.currencyFlow.first())
        val note = noteOf(saved, updated, waiting, pickNew(apps, onPhone, now.toLocalDate().minusDays(7).toString()))
        store(context).edit().putLong("summary_week", week).apply()
        return note
    }
}
