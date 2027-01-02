package app.handset.store.data.remote

import kotlinx.serialization.Serializable

/** What someone thinks of an app. Without a name it was written without an account. */
@Serializable
data class AppReview(
    val id: Long,
    val stars: Int,
    val body: String = "",
    val version: String = "",
    val reply: String = "",
    val at: Long = 0,
    val name: String = "",
    val avatar: String = "",
    val level: String = "",
)

@Serializable
data class ReviewList(val reviews: List<AppReview> = emptyList())

@Serializable
data class AppCrowd(val n: Int = 0, val sum: Int = 0, val latest: List<AppReview> = emptyList()) {
    /** Null until enough people have rated it for the number to mean something. */
    val average: Double? get() = if (n >= 3) sum.toDouble() / n else null
}

@Serializable
data class WeekGoal(val target: Int = 0, val done: Int = 0, val ends: Long = 0)

@Serializable
data class BoardRow(val name: String, val avatar: String = "", val points: Int = 0, val level: String = "")

/** reviews.json: what everyone together has said and voted for. */
@Serializable
data class Crowd(
    val apps: Map<String, AppCrowd> = emptyMap(),
    val votes: Map<String, Int> = emptyMap(),
    val goal: WeekGoal = WeekGoal(),
    val board: List<BoardRow> = emptyList(),
)

/** [tag] is this person's name in [PromptFeed.notes]. */
@Serializable
data class PostedReview(val id: Long, val tag: String = "", val goalReached: Boolean = false)

/** Something that happened to what this person wrote or sent. */
@Serializable
data class Notice(val id: Long, val title: String, val body: String = "", val link: String = "", val at: Long = 0)

@Serializable
data class NoticeList(val tag: String = "", val notices: List<Notice> = emptyList())

@Serializable
data class Claim(val name: String, val url: String, val code: String = "", val verified: Boolean = false)

@Serializable
data class AppProblem(val message: String, val version: String = "", val phone: String = "", val sdk: Int = 0, val at: Long = 0)

/** What a developer can write about their own app. The icon and screenshots are links. */
@Serializable
data class PageDetails(
    val name: String = "",
    val description: String = "",
    val category: String = "",
    val website: String = "",
    val icon: String = "",
    val screenshots: List<String> = emptyList(),
)

@Serializable
data class DevApp(
    val id: String,
    val name: String,
    val icon: String = "",
    val votes: Int = 0,
    val reviewCount: Int = 0,
    val starSum: Int = 0,
    val reviews: List<AppReview> = emptyList(),
    val problems: List<AppProblem> = emptyList(),
    /** The page as people see it now, and whether the developer changed it. */
    val details: PageDetails = PageDetails(),
    val edited: Boolean = false,
)

/** A project someone says is theirs. Until [verified], [code] is what has to be put in it. */
@Serializable
data class DevProject(
    val name: String,
    val url: String,
    val verified: Boolean = false,
    val code: String = "",
    /** listed, pending, approved, rejected, or empty. */
    val status: String = "",
    val icon: String = "",
    val apps: List<DevApp> = emptyList(),
)

@Serializable
data class DevPanel(val projects: List<DevProject> = emptyList())

/** Names for how much someone has helped, by the points each starts at. The server decides; this draws the way to the next one. */
val HELPER_LEVELS = listOf(0 to "Member", 50 to "Helper", 250 to "Expert", 750 to "Guide")

/** The next level and the points it starts at, or null at the top. */
fun nextLevel(points: Int): Pair<Int, String>? = HELPER_LEVELS.firstOrNull { it.first > points }
