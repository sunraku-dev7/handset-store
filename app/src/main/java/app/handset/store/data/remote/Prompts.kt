package app.handset.store.data.remote

import android.content.Context
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One entry of `prompts.json` on the data host. */
@Serializable
data class Prompt(
    val id: String,
    /** announcement, poll, feedback or action. */
    val type: String = "announcement",
    /** normal, or blocking for a notice that cannot be dismissed. */
    val priority: String = "normal",
    val title: String = "",
    val body: String = "",
    val minVersionCode: Int = 0,
    val maxVersionCode: Int = Int.MAX_VALUE,
    val minLaunches: Int = 0,
    /** Last day the prompt is shown, as yyyy-MM-dd. Empty means no end date. */
    val expiresAt: String = "",
    /** The day it was first published, as yyyy-MM-dd. Empty on older entries. */
    val createdAt: String = "",
    val options: List<String> = emptyList(),
    val ctaLabel: String = "",
    val ctaUrl: String = "",
    val endpointUrl: String = "",
    val enabled: Boolean = true,
) {
    val hasCta: Boolean get() = ctaUrl.startsWith("https://")

    // A blocking notice needs a way forward, or a bad entry would lock people out.
    val isBlocking: Boolean get() = priority == "blocking" && hasCta
}

@Serializable
data class PromptFeed(val prompts: List<Prompt> = emptyList())

/** Whether this version of the app should show the prompt today. */
fun Prompt.isLive(versionCode: Int, today: LocalDate = LocalDate.now()): Boolean =
    enabled &&
        title.isNotBlank() &&
        versionCode in minVersionCode..maxVersionCode &&
        (expiresAt.isBlank() || runCatching { !LocalDate.parse(expiresAt).isBefore(today) }.getOrDefault(false)) &&
        (type != "poll" || options.size >= 2 && endpointUrl.startsWith("https://")) &&
        (type != "feedback" || endpointUrl.startsWith("https://"))

/**
 * The prompt to pop up now. A blocking one always wins. Otherwise only the newest can pop up, once.
 * Older ones wait in the list, so nobody is handed a stack of them.
 */
fun pickPrompt(
    prompts: List<Prompt>,
    handled: Set<String>,
    versionCode: Int,
    launches: Int,
    today: LocalDate = LocalDate.now(),
): Prompt? {
    val live = prompts.filter { it.isLive(versionCode, today) && launches >= it.minLaunches }
    val (questions, news) = live.partition { it.type == "feedback" }
    return live.firstOrNull { it.isBlocking }
        ?: news.lastOrNull()?.takeIf { it.id !in handled }
        ?: questions.lastOrNull()?.takeIf { it.id !in handled }
}

/** Ids of what was announced before this phone had the app. A new person need not be shown those. */
fun beforeInstall(prompts: List<Prompt>, installed: LocalDate): Set<String> = prompts
    .filter { prompt -> runCatching { LocalDate.parse(prompt.createdAt).isBefore(installed) }.getOrDefault(false) }
    .map { it.id }
    .toSet()

fun Context.installDay(): LocalDate = Instant.ofEpochMilli(packageManager.getPackageInfo(packageName, 0).firstInstallTime)
    .atZone(ZoneId.systemDefault())
    .toLocalDate()
