package app.handset.store.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Who opens the links of one site. [owner] is the app Android gives them to, when that is not us or a browser. */
data class LinkSite(val hosts: List<String>, val on: Boolean, val owner: String?, val ownerName: String)

/** Which app links open in Handset. Only the person, Shizuku or root can change that, never the app itself. */
object LinkSetup {
    private val groups = listOf(
        listOf("github.com", "gitlab.com", "codeberg.org", "apt.izzysoft.de") to null,
        listOf("f-droid.org") to "https://f-droid.org/packages/org.fdroid.fdroid/",
        listOf("play.google.com") to "https://play.google.com/store/apps/details?id=com.android.chrome",
    )

    /** Null before Android 12, where the phone itself offers Handset the first time such a link is tapped. */
    fun sites(context: Context): List<LinkSite>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val state = runCatching {
            context.getSystemService(DomainVerificationManager::class.java).getDomainVerificationUserState(context.packageName)
        }.getOrNull()
        val packages = context.packageManager
        fun opener(address: String) = packages.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
        val others = setOf(null, "android", context.packageName, opener("https://example.com/"))
        return groups.map { (hosts, sample) ->
            val on = state?.isLinkHandlingAllowed == true &&
                hosts.all { (state.hostToStateMap[it] ?: DomainVerificationUserState.DOMAIN_STATE_NONE) != DomainVerificationUserState.DOMAIN_STATE_NONE }
            val owner = if (on || sample == null) null else opener(sample).takeIf { it !in others }
            val name = owner?.let { runCatching { packages.getApplicationLabel(packages.getApplicationInfo(it, 0)).toString() }.getOrDefault(it) }
            LinkSite(hosts, on, owner, name.orEmpty())
        }
    }

    /** The page with the switch for [site]: the owner's while another app holds it, then ours. */
    fun openSettings(context: Context, site: LinkSite) {
        val target = site.owner ?: context.packageName
        runCatching { context.startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:$target"))) }
            .onFailure { AppInstallManager.openAppSettings(context, target) }
    }

    /** What has to run as shell or root: owners let go first, then ours are picked. */
    internal fun commands(sites: List<LinkSite>, self: String, user: Int): List<List<String>> =
        sites.mapNotNull { it.owner }.distinct().map { listOf("pm", "set-app-links-allowed", "--user", "$user", "--package", it, "false") } +
            listOf(listOf("pm", "set-app-links-allowed", "--user", "$user", "--package", self, "true")) +
            listOf(listOf("pm", "set-app-links-user-selection", "--user", "$user", "--package", self, "true") + sites.flatMap { it.hosts })

    /** Turns every site on in one go. False when some of them stayed off. */
    suspend fun turnOnAll(context: Context, root: Boolean): Boolean = withContext(Dispatchers.IO) {
        val shizuku = ShizukuBridge.requestPermission()
        if (!shizuku && !root) return@withContext false
        for (command in commands(sites(context).orEmpty(), context.packageName, Process.myUid() / 100_000)) {
            if (shizuku) ShizukuBridge.run(context, *command.toTypedArray()) else RootShell.run(command)
        }
        sites(context).orEmpty().all { it.on }
    }
}
