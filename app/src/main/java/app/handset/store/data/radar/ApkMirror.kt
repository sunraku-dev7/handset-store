package app.handset.store.data.radar

import android.net.Uri

/**
 * APKMirror tracking. Its app feeds are public, but downloads need a person in a browser,
 * so Handset reads versions from the feed and opens the release page for the download.
 */
object ApkMirror {
    data class Release(val version: String, val pageUrl: String, val date: String)

    private val appPage = Regex("""^https://(?:www\.)?apkmirror\.com/apk/([a-z0-9._-]+)/([a-z0-9._-]+)""")
    private val item = Regex("""<item>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
    private val version = Regex("""\s(\d+(?:\.\d+)+\S*)""")
    private val preRelease = Regex("""\b(alpha|beta)\b""", RegexOption.IGNORE_CASE)
    private val packageShape = Regex("""[a-z][a-z0-9_]*(?:\.[a-z0-9_]+)+""", RegexOption.IGNORE_CASE)

    fun isApkMirror(url: String): Boolean = appPage.containsMatchIn(url.trim().lowercase())

    /** "developer/app" from any page of that app. */
    fun appPath(url: String): String? =
        appPage.find(url.trim().lowercase())?.let { "${it.groupValues[1]}/${it.groupValues[2]}" }

    fun feedUrl(path: String): String = "https://www.apkmirror.com/apk/$path/feed/"

    fun parseFeed(xml: String, includePreReleases: Boolean): Release? {
        fun tag(block: String, name: String) =
            Regex("<$name>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(block)?.groupValues?.get(1)?.trim().orEmpty()
        return item.findAll(xml).mapNotNull { match ->
            val block = match.groupValues[1]
            val title = tag(block, "title")
            val link = tag(block, "link")
            val number = version.find(title.substringBeforeLast(" by "))?.groupValues?.get(1)
            if (number == null || !isApkMirror(link) || (!includePreReleases && preRelease.containsMatchIn(title))) {
                null
            } else {
                Release(number, link, tag(block, "pubDate").substringBeforeLast(' '))
            }
        }.firstOrNull()
    }

    /** The package id in a Play Store link or typed on its own. */
    fun playPackage(input: String): String? {
        val text = input.trim()
        val candidate = if ("play.google.com/store/apps/details" in text) {
            text.substringAfter("id=", "").substringBefore('&')
        } else {
            text
        }
        return candidate.takeIf { '/' !in it && packageShape.matches(it) }
    }

    fun searchUrl(packageName: String): String =
        "https://www.apkmirror.com/?post_type=app_release&searchtype=apk&s=${Uri.encode(packageName)}"
}
