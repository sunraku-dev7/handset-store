package app.handset.store.data.remote

import android.content.Context
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Where a button of a pop-up can lead in the app. `worker/src/prompts.js` has the same list. */
enum class Place {
    SHARE, SAVINGS, SCAN, PLAN, DEBLOAT, UPDATES, TV, PC, MORPHE, RESEAM, SHIZUKU, RADAR, COMMUNITY, SUBMIT,
    REWARDS, ACCOUNT, LINKS, NOWAIT, INSTALLS, CREDITS, FEEDBACK, MESSAGES, GUIDE, SETTINGS;

    companion object {
        /** Null for one that a newer server knows and this version does not. */
        fun of(to: String): Place? = entries.firstOrNull { to == "place:${it.name.lowercase()}" }
    }
}

/** [to] is a web link, `app:<id>`, `place:<name>` or `close`. */
@Serializable
data class PromptButton(val label: String = "", val to: String = "") {
    val works: Boolean
        get() = label.isNotBlank() && (to == "close" || to.startsWith("https://") || to.length > 4 && to.startsWith("app:") || Place.of(to) != null)
}

/** One entry of `prompts.json` on the data host. */
@Serializable
data class Prompt(
    val id: String,
    /** announcement, poll, feedback or action. */
    val type: String = "announcement",
    /** normal waits in Devs messages, important also pops up, blocking pops up and cannot be dismissed. */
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
    /** The same in milliseconds. Zero on older entries. */
    val sentAt: Long = 0,
    val options: List<String> = emptyList(),
    val ctaLabel: String = "",
    val ctaUrl: String = "",
    val endpointUrl: String = "",
    val enabled: Boolean = true,
    val buttons: List<PromptButton> = emptyList(),
    /** A picture's https link. */
    val picture: String = "",
    /** badge has no picture, top has it above the words, picture has only the picture and the buttons. */
    val layout: String = "badge",
    /** Small words above the title. */
    val label: String = "",
    /** The name of one of the card colours, or empty for the app's own. */
    val color: String = "",
    val closeLabel: String = "",
    /** daily comes back once a day until one of its buttons is pressed. */
    val repeat: String = "",
    /** Also for people who install the app after it was sent. */
    val newcomers: Boolean = false,
) {
    val hasCta: Boolean get() = ctaUrl.startsWith("https://")

    /** The buttons this version can follow. Older entries have a single web link. */
    val actions: List<PromptButton>
        get() = buttons.filter { it.works }.take(3)
            .ifEmpty { if (buttons.isEmpty() && hasCta) listOf(PromptButton(ctaLabel.ifBlank { "Open" }, ctaUrl)) else emptyList() }

    val daily: Boolean get() = repeat == "daily"

    /** It need not pop up [today]. A daily one is done for the day, or for good. */
    fun seenIn(handled: Set<String>, today: LocalDate): Boolean =
        if (daily) "$id@done" in handled || "$id@$today" in handled else id in handled

    /** What to remember once it was closed, or once it was [used]. Reading it in the list only marks the id. */
    fun marks(used: Boolean, today: LocalDate): List<String> = if (daily) listOf(id, if (used) "$id@done" else "$id@$today") else listOf(id)

    // A blocking notice needs a way forward, or a bad entry would lock people out.
    val isBlocking: Boolean get() = priority == "blocking" && hasCta

    // A request for feedback is in no list, so popping up is the only way to see it.
    val popsUp: Boolean get() = priority == "important" || type == "feedback" || isBlocking

    /** Shown in Devs messages, where people can answer it. The rest is behind the bell. */
    val inChat: Boolean get() = type != "poll" && !popsUp
}

@Serializable
data class PromptFeed(
    val prompts: List<Prompt> = emptyList(),
    /** When a developer last wrote to anyone. Phones look for their own messages only once this moves. */
    val chatAt: Long = 0,
    /** When a developer last wrote to each person, by the tag only that person's phone knows. */
    val chats: Map<String, Long>? = null,
    /** When something last happened for each person, by the tag only their phone knows. */
    val notes: Map<String, Long>? = null,
)

/** Whether this version of the app should show the prompt today. */
fun Prompt.isLive(versionCode: Int, today: LocalDate = LocalDate.now()): Boolean =
    enabled &&
        title.isNotBlank() &&
        versionCode in minVersionCode..maxVersionCode &&
        (expiresAt.isBlank() || runCatching { !LocalDate.parse(expiresAt).isBefore(today) }.getOrDefault(false)) &&
        (type != "poll" || options.size >= 2 && endpointUrl.startsWith("https://")) &&
        (type != "feedback" || endpointUrl.startsWith("https://"))

/**
 * The prompt to pop up now. A blocking one always wins. Otherwise only the newest important one can, once,
 * or a daily one that waits for its button.
 * All others wait in their lists, so nobody is handed a stack of them.
 */
fun pickPrompt(
    prompts: List<Prompt>,
    handled: Set<String>,
    versionCode: Int,
    launches: Int,
    today: LocalDate = LocalDate.now(),
): Prompt? {
    val live = prompts.filter { it.isLive(versionCode, today) && launches >= if (it.isBlocking) it.minLaunches else maxOf(it.minLaunches, FIRST_ASK_OPEN) }
    val (questions, news) = live.partition { it.type == "feedback" }
    return live.firstOrNull { it.isBlocking }
        ?: news.filter { it.popsUp }.let { all -> all.lastOrNull { (it === all.last() || it.daily) && !it.seenIn(handled, today) } }
        ?: questions.lastOrNull()?.takeIf { it.id !in handled }
}

/** The first two starts are for looking around, so no message or request pops up before this one. */
const val FIRST_ASK_OPEN = 3

/** What Handset itself may ask for, one on each start. */
enum class Ask { ACCOUNT, SHARE_TIP, NOTIFICATIONS }

/** The next thing to ask on start number [opens], when nothing else popped up in it. */
fun nextAsk(opens: Int, noAccountYet: Boolean, shareTipSeen: Boolean, notificationsAsked: Boolean): Ask? = when {
    opens < 2 -> null
    noAccountYet -> Ask.ACCOUNT
    opens < FIRST_ASK_OPEN -> null
    !shareTipSeen -> Ask.SHARE_TIP
    !notificationsAsked -> Ask.NOTIFICATIONS
    else -> null
}

/** Ids of what was announced before this phone had the app. A new person need not be shown those. */
fun beforeInstall(prompts: List<Prompt>, installed: LocalDate): Set<String> = prompts
    .filter { prompt -> !prompt.newcomers && runCatching { LocalDate.parse(prompt.createdAt).isBefore(installed) }.getOrDefault(false) }
    .flatMap { it.marks(used = it.daily, LocalDate.MIN) }
    .toSet()

fun Context.installDay(): LocalDate = Instant.ofEpochMilli(packageManager.getPackageInfo(packageName, 0).firstInstallTime)
    .atZone(ZoneId.systemDefault())
    .toLocalDate()
