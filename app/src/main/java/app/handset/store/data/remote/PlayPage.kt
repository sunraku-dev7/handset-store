package app.handset.store.data.remote

import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.repo.SharedApp
import java.util.Locale

/** What an app's public Play Store page says. Read only when someone shares that app, and never signed in. */
object PlayPage {
    private val title = Regex("""<meta property="og:title" content="([^"]+?) - Apps on Google Play"""")
    private val icon = Regex("""<meta property="og:image" content="([^"]+)"""")
    private val about = Regex("""<meta (?:itemprop|name)="description" content="([^"]*)"""")
    private val genre = Regex(""""applicationCategory":"([A-Z_]+)"""")

    /** Null when Play has no page for it here. */
    suspend fun read(packageName: String): SharedApp? {
        // Prices are written for the country the phone is set to.
        val country = Locale.getDefault().country.ifBlank { "US" }
        val address = "https://play.google.com/store/apps/details?id=$packageName&hl=en&gl=$country"
        return parse(packageName, runCatching { HttpClientProvider.fetchAbsoluteText(address) }.getOrDefault(""))
    }

    internal fun parse(packageName: String, page: String): SharedApp? {
        val name = title.find(page)?.groupValues?.get(1) ?: return null
        return SharedApp(
            packageName = packageName,
            name = readable(name),
            about = readable(about.find(page)?.groupValues?.get(1).orEmpty()),
            genre = genre.find(page)?.groupValues?.get(1).orEmpty(),
            icon = icon.find(page)?.groupValues?.get(1).orEmpty(),
            ads = ">Contains ads<" in page,
            sharesData = "This app may share these data types with third parties" in page,
        )
    }

    private fun readable(text: String) = text.replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"")
        .replace("&lt;", "<").replace("&gt;", ">").trim()
}
