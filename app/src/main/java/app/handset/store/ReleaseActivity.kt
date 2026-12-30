package app.handset.store

import app.handset.store.data.remote.RepoAddress
import app.handset.store.data.remote.RepoIndex
import app.handset.store.ui.screens.RepoCard
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.handset.store.data.local.UserPreferences
import app.handset.store.data.model.AppAppearance
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.data.repo.ReleaseLink
import app.handset.store.engine.AppInstallManager
import app.handset.store.engine.WebPages
import app.handset.store.ui.screens.PlayCard
import app.handset.store.ui.screens.ReleaseCard
import app.handset.store.ui.components.WithTrust
import app.handset.store.ui.theme.HandsetTheme
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A link to an open source app, or to one in the Play Store, opens as a card over the app it was tapped in. Any app
 * or web page can start this, so it only shows what is there: installing and following always wait for a tap.
 */
class ReleaseActivity : ComponentActivity() {
    private companion object {
        /** A first start still reads the catalog. After this long the card opens and offers the store page itself. */
        const val CATALOG_WAIT = 900L
    }

    private val link = mutableStateOf<ReleaseLink?>(null)
    private val playPackage = mutableStateOf("")
    private val repo = mutableStateOf<RepoAddress?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = clear, navigationBarStyle = clear)
        read(intent)
        val prefs = UserPreferences(this)
        val app = application as HandsetApp
        setContent {
            val language by prefs.languageFlow.collectAsStateWithLifecycle("")
            val style by prefs.themeStyleFlow.collectAsStateWithLifecycle(AppThemeStyle.OPAQUE.id)
            val appearance by prefs.appearanceFlow.collectAsStateWithLifecycle("")
            val calm by prefs.reducedMotionFlow.collectAsStateWithLifecycle(false)
            HandsetTheme(
                reducedMotion = calm,
                languageTag = language,
                themeStyle = AppThemeStyle.fromId(style),
                appearance = AppAppearance.fromId(appearance),
            ) {
                WithTrust(app.repo) {
                    if (playPackage.value.isNotEmpty()) {
                        PlayCard(
                            packageName = playPackage.value,
                            app = app,
                            prefs = prefs,
                            onOpenInStore = ::openInStore,
                            onOpenPlay = { openPlay(playPackage.value) },
                            onClose = ::finish,
                        )
                    } else repo.value?.let { shown ->
                        RepoCard(shown, app, onOpenPage = { openInBrowser(Uri.parse(shown.url)) }, onClose = ::finish)
                    } ?: link.value?.let { shown ->
                        // An app in the store opens on its own page. The card is for everything the store does not have.
                        var asCard by remember(shown) { mutableStateOf(!shown.isWhole) }
                        LaunchedEffect(shown) {
                            val listed = if (asCard) null else withTimeoutOrNull(CATALOG_WAIT) { app.repo.listedBehind(shown) }
                            if (listed != null) openInStore(listed.id) else asCard = true
                        }
                        if (asCard) ReleaseCard(
                            link = shown,
                            app = app,
                            onOpenPage = { openInBrowser(intent.data) },
                            onOpenInStore = ::openInStore,
                            onClose = ::finish,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)
    }

    private fun read(intent: Intent) {
        playPackage.value = ""
        repo.value = null
        if (intent.data?.scheme?.startsWith("fdroidrepo", ignoreCase = true) == true) {
            repo.value = RepoIndex.read(intent.dataString.orEmpty())
            if (repo.value == null) finish()
            return
        }
        if (intent.data?.scheme == "market" || intent.data?.host == "play.google.com") {
            val wanted = runCatching { intent.data?.getQueryParameter("id") }.getOrNull()?.takeIf(ReleaseLink::isPackage)
            if (wanted == null) openInBrowser(intent.data) else playPackage.value = wanted
            return
        }
        val found = ReleaseLink.read(intent.dataString.orEmpty())
        // Release pages also hold archives, desktop programs and other things a phone cannot install.
        if (found == null || found.file.isNotEmpty() && !found.file.endsWith(".apk", ignoreCase = true)) {
            openInBrowser(intent.data)
        } else {
            link.value = found
        }
    }

    private fun openInStore(id: String) {
        startActivity(StoreActivity.appPage(this, id))
        finish()
    }

    private fun openPlay(wanted: String) {
        finish()
        if (!WebPages.openPlay(this, wanted)) Toast.makeText(this, R.string.no_browser, Toast.LENGTH_SHORT).show()
    }

    /** Names the browser, or Android could hand the same link straight back to this card. */
    private fun openInBrowser(page: Uri?) {
        finish()
        if (page?.scheme != "https") return
        val browser = WebPages.browser(this)
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, page).setPackage(browser).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Toast.makeText(this, R.string.no_browser, Toast.LENGTH_SHORT).show() }
    }

    override fun onResume() {
        super.onResume()
        // Android's install question has to start from the screen in front.
        AppInstallManager.onActivityResumed(this)
        (application as HandsetApp).downloader.checkPendingInstalls(userReturned = true)
    }

    override fun onPause() {
        AppInstallManager.onActivityPaused(this)
        super.onPause()
    }
}
