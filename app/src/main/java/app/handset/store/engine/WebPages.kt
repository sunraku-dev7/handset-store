package app.handset.store.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/** Opens web pages outside Handset, which can itself be the phone's choice for links to app projects. */
object WebPages {
    /** The phone's browser, or null when it has none. */
    fun browser(context: Context): String? {
        val pm = context.packageManager
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        return (listOfNotNull(pm.resolveActivity(web, PackageManager.MATCH_DEFAULT_ONLY)) + pm.queryIntentActivities(web, 0))
            .map { it.activityInfo.packageName }
            .firstOrNull { it != "android" && it != context.packageName }
    }

    /** Play Store, or whichever other store opens its links here, or its web page. False when nothing could. */
    fun openPlay(context: Context, wanted: String): Boolean {
        val page = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$wanted"))
        val stores = context.packageManager.queryIntentActivities(page, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName }.filter { it != context.packageName }.sortedByDescending { it == "com.android.vending" }
        val ways = stores.map { Intent(page).setPackage(it) } +
            Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$wanted")).setPackage(browser(context))
        return ways.any { way -> runCatching { context.startActivity(way.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
    }

    /** A link followed inside the store leads to its page, never to our own card for it. */
    fun leaving(context: Context, intent: Intent): Intent {
        if (intent.action != Intent.ACTION_VIEW || intent.scheme != "https" || intent.component != null || intent.`package` != null) return intent
        val opener = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        return if (opener == context.packageName) Intent(intent).setPackage(browser(context)) else intent
    }
}
