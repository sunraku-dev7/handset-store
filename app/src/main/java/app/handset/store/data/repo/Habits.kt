package app.handset.store.data.repo

import android.content.Context
import java.time.LocalDate

/** The week [day] is in, counted from 1970. Weeks start on Monday, as they do on the server. */
fun weekOf(day: LocalDate): Long = Math.floorDiv(day.toEpochDay() + 3, 7L)

/** Weeks in a row that Handset was opened. */
data class WeekRun(val last: Long = -1, val weeks: Int = 0) {
    /** Missing a single week keeps the run. */
    fun openedIn(week: Long): WeekRun = when {
        week <= last -> this
        last >= 0 && week - last <= 2 -> WeekRun(week, weeks + 1)
        else -> WeekRun(week, 1)
    }
}

/** What the person told Handset or did with it. It stays on this phone. */
object Habits {
    private fun store(context: Context) = context.getSharedPreferences("habits", Context.MODE_PRIVATE)

    fun weekRun(context: Context) = store(context).run { WeekRun(getLong("week", -1), getInt("weeks", 0)) }

    fun opened(context: Context, today: LocalDate = LocalDate.now()) {
        val before = weekRun(context)
        val now = before.openedIn(weekOf(today))
        if (now != before) store(context).edit().putLong("week", now.last).putInt("weeks", now.weeks).apply()
    }

    /** The paid plans this person said they pay for, as the keys of `prices.json`. */
    fun paying(context: Context): Set<String> = store(context).getStringSet("paying", emptySet())!!.toSet()

    /** The ones they answered about, whatever the answer was. */
    fun asked(context: Context): Set<String> = store(context).getStringSet("asked", emptySet())!!.toSet()

    fun setPaying(context: Context, plan: String, pays: Boolean) {
        val now = if (pays) paying(context) + plan else paying(context) - plan
        store(context).edit().putStringSet("paying", now).putStringSet("asked", asked(context) + plan).apply()
    }

    /** True once: for the first app that took the place of another. */
    fun takeFirstSwap(context: Context): Boolean =
        !store(context).getBoolean("swapped", false).also { if (!it) store(context).edit().putBoolean("swapped", true).apply() }
}
