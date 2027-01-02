package app.handset.store.ui.screens

/**
 * One short thing worth knowing, shown on Home for a day next to an app it goes with.
 * Words between two stars stand out in [text].
 */
internal data class Story(
    /** The store app it goes with, and which of its screenshots is shown. */
    val appId: String,
    val shot: Int,
    val title: String,
    val text: String,
    /** Two guesses. [text] is held back until one is tapped. */
    val answers: List<String> = emptyList(),
    val right: Int = 0,
)

private val YES_NO = listOf("Yes", "No")

/** Thirty days of them. Every claim was looked up before it went in, so check a new one too. */
internal val STORIES = listOf(
    Story("vlc", 0, "VLC said no to tens of millions", "Companies offered its makers that much to put ads in the player. They refused, and it is *still free with no ads*."),
    Story("breezy-weather", 1, "The weather, and nothing else", "Breezy Weather shows the days ahead *without a single ad*."),
    Story("batteryguru-morphe", 0, "Does closing apps save battery?", "Android puts them to sleep by itself. *Starting one again* can cost more power.", YES_NO, 1),
    Story("exiferaser", 0, "Your photos can show where you live", "A photo can hold the exact place it was taken. *Clean it* before you share it."),
    Story("signal-android", 4, "A charity runs Signal", "There are no ads in it and nobody sells your data. *Donations* pay for it."),
    Story("keepassdx", 3, "Which password is harder to crack?", "Length wins. *Four random words* take far longer to guess, and you can remember them.", listOf("P@ssw0rd1!", "purple lamp river goat"), 1),
    Story("catima", 0, "Leave your loyalty cards at home", "Catima keeps them on your phone. The shop *scans your screen*."),
    Story("rethink-app", 1, "Ads use up your data", "Your phone has to download every one of them. *Block them* and pages open faster."),
    Story("mullvad-vpn", 2, "Does a private tab hide you from your internet company?", "It only keeps sites out of *your own history*. They can still see where you go.", YES_NO, 1),
    Story("kiwix", 2, "Wikipedia fits in your pocket", "Kiwix saves a copy on your phone. Look things up *on a plane* or anywhere with no internet."),
    Story("sky-map", 2, "Which star is that?", "Hold your phone up to the night sky. Sky Map *names what you are looking at*."),
    Story("batteryguru-morphe", 1, "What is kinder to your battery?", "A battery kept full wears out sooner. Many phones can *stop at 80%* by themselves.", listOf("Stop at 80%", "Fill to 100%"), 0),
    Story("organic-maps", 2, "Maps can work with no signal", "Download your area before a trip. Organic Maps finds the way *without internet*."),
    Story("permission-manager-x", 2, "A flashlight app wants your contacts. Is that normal?", "A light needs nothing from you. *Say no* and delete it.", YES_NO, 1),
    Story("aves", 0, "Deleted photos still take up space", "Most gallery apps keep them in a bin for *about a month*. Empty it to get the space back now."),
    Story("loop-habit-tracker", 2, "See a habit grow", "Loop Habit Tracker draws *months of it* in one picture. Free, with no ads."),
    Story("aegis-authenticator", 0, "Make a stolen password useless", "With two-step login a thief also needs a code from your phone. Aegis *makes those codes*."),
    Story("bitwarden", 1, "One strong password for everything. Good idea?", "One leak would open all your accounts. Bitwarden *remembers a different one* for each.", YES_NO, 1),
    Story("readest", 0, "Read the books you already own", "Readest opens your ebooks *on your phone and your computer*."),
    Story("ironfox", 0, "Websites follow you around", "IronFox is built from Firefox, with the privacy settings *already turned on*."),
    Story("fossify-calendar", 0, "A free trial ends quietly", "Set a reminder for *the day before*. Then you decide, before the first payment goes out."),
    Story("detoxdroid", 2, "Turn your screen grey", "Colours keep you scrolling. DetoxDroid *takes them away* when you have had enough."),
    Story("airplanes-live-flight-tracker", 0, "Which plane is that?", "See the flights above you *on a live map*."),
    Story("phonebox", 1, "Your old phone is not rubbish", "PhoneBox turns it into *a control panel* for your computer."),
    Story("batteryguru-morphe", 2, "How much battery does dark mode save indoors?", "About *3 to 9 percent* on OLED screens, in tests at Purdue University.", listOf("A lot", "A little"), 1),
    Story("localsend", 1, "Send files to a computer with no cable", "LocalSend moves them over *your own Wi-Fi*. They never go through the internet."),
    Story("antennapod", 3, "Most podcasts are free in any player", "AntennaPod plays them with *no account*, and it adds no ads of its own."),
    Story("exodus", 0, "What is inside your apps?", "Exodus lists the *trackers and permissions* of the apps on your phone."),
    Story("nextcloud", 2, "Back up before you need it", "Phones get lost and broken. *Tonight*, copy your photos to a safe place."),
    Story("fossify-gallery", 0, "A gallery that stays on your phone", "Fossify Gallery shows your photos *with no ads* and no account."),
)

/** The next story on each day the app is opened, so nobody misses one by staying away. */
internal fun storyAt(last: Int, lastDay: Long, today: Long): Int = if (lastDay == today && last in STORIES.indices) last else (last + 1).mod(STORIES.size)

/** The text without its stars, and where the words between them are. */
internal fun marked(source: String): Pair<String, List<IntRange>> {
    val parts = source.split('*')
    var at = 0
    val marks = parts.mapIndexedNotNull { i, part ->
        val start = at
        at += part.length
        (start until at).takeIf { i % 2 == 1 && part.isNotEmpty() }
    }
    return parts.joinToString("") to marks
}
