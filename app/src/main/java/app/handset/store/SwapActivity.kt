package app.handset.store

import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import app.handset.store.ui.screens.ReadingScreen
import app.handset.store.data.repo.RedditThread
import app.handset.store.data.repo.WebPageApps
import app.handset.store.data.repo.WebPageContent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.handset.store.data.local.UserPreferences
import app.handset.store.data.model.AppAppearance
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.data.repo.AppsInText
import app.handset.store.data.repo.FoundApp
import app.handset.store.data.repo.ReleaseLink
import app.handset.store.engine.AppInstallManager
import app.handset.store.ui.screens.SwapScreen
import app.handset.store.ui.screens.ThreadScreen
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.components.WithTrust
import app.handset.store.ui.theme.HandsetTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Share" from the Play Store, a browser or a forum opens this page, and so does text selected in any app. One app
 * gets its swaps, several get a checklist, and a link to an open source project gets its card. The page is a task of its own, so closing it leaves
 * people exactly where they were, and the store stays as they left it.
 */
class SwapActivity : ComponentActivity() {
    private val shared = mutableStateOf("")
    private val subjectHint = mutableStateOf("")
    private val saved = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = clear, navigationBarStyle = clear)
        read(intent)
        if (isFinishing) return
        val prefs = UserPreferences(this)
        val app = application as HandsetApp
        lifecycleScope.launch { app.applyInstallChoices() }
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
                    val text = shared.value
                    // Stays the address when Reddit does not answer, and the page then asks for the copied text.
                    var words by remember(text) { mutableStateOf(text) }
                    var pageSource by remember(text) { mutableStateOf<WebPageContent?>(null) }
                    val webHost = remember(text) { WebPageApps.findUrl(text)?.let(WebPageApps::hostOf).orEmpty() }
                    val found by produceState<List<FoundApp>?>(null, text, saved.value) {
                        value = null
                        pageSource = null
                        if (saved.value) {
                            value = app.wifi.waiting.first().mapNotNull { item ->
                                if (item.link != null) FoundApp(null, item.link, play = item.playApp()) else app.wifi.itemOf(item)?.let { FoundApp(it, null) }
                            }.ifEmpty {
                                finish()
                                null
                            }
                            return@produceState
                        }
                        when {
                            AppsInText.isFromReddit(text) -> RedditThread.read(text)?.let { words = it.take(MOST_TEXT) }
                            webHost.isNotEmpty() -> WebPageApps.read(text, subjectHint.value)?.let { page ->
                                pageSource = page
                                words = page.text.take(MOST_TEXT)
                            }
                        }
                        val allApps = app.repo.observeAllApps().first { it.isNotEmpty() }
                        val inside = withContext(Dispatchers.Default) { AppsInText.find(words, allApps, app.repo.swaps) }
                        val link = ReleaseLink.findAll(words).firstOrNull()?.first
                        if (pageSource == null && inside.size < 2 && link != null) {
                            openCard(link)
                        } else if (pageSource != null && inside.size == 1 && inside[0].link != null && link != null) {
                            openCard(link)
                        } else {
                            value = inside
                        }
                    }
                    val apps = found
                    when {
                        apps == null && (AppsInText.isFromReddit(text) || webHost.isNotEmpty()) -> ReadingScreen(site = webHost, onClose = ::finish)
                        apps == null -> Box(Modifier.fillMaxSize().background(HandsetColors.BgChassis))
                        saved.value || apps.size > 1 || (pageSource != null && apps.isNotEmpty()) -> ThreadScreen(
                            shared = apps,
                            app = app,
                            saved = saved.value,
                            source = pageSource,
                            onOpenApp = { startActivity(StoreActivity.appPage(this@SwapActivity, it.id)) },
                            onClose = ::finish,
                        )
                        else -> SwapScreen(
                            text = words,
                            repo = app.repo,
                            downloader = app.downloader,
                            prefs = prefs,
                            emptyPage = pageSource,
                            closedSite = if (pageSource == null) webHost else "",
                            onOpenInStore = ::openInStore,
                            onPaste = { shared.value = AppsInText.withoutReddit(it.take(MOST_TEXT)) },
                            onClose = ::finish,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    private fun read(intent: Intent) {
        saved.value = intent.getBooleanExtra(EXTRA_SAVED, false)
        if (saved.value) return
        subjectHint.value = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString().orEmpty()
        // A link on its own needs no reading, so its card opens straight over the app it came from.
        intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(MOST_TEXT)?.let(ReleaseLink::sharedAlone)?.let { return openCard(it) }
        // Browsers put the page's title in the subject and only the address in the text.
        val text = listOf(Intent.EXTRA_TEXT, Intent.EXTRA_PROCESS_TEXT, Intent.EXTRA_SUBJECT)
            .mapNotNull { intent.getCharSequenceExtra(it) }
            .joinToString("\n").take(MOST_TEXT)
        ReleaseLink.sharedAlone(text)?.let(::openCard) ?: run { shared.value = text }
    }

    private fun openCard(link: String) {
        // Left in this task, a card still open would hide the next thing shared.
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link), this, ReleaseActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun openInStore(appId: String) {
        startActivity(StoreActivity.appPage(this, appId))
        finish()
    }

    override fun onResume() {
        super.onResume()
        // Android's install question has to start from the screen in front.
        AppInstallManager.onActivityResumed(this)
    }

    override fun onPause() {
        AppInstallManager.onActivityPaused(this)
        super.onPause()
    }

    companion object {
        private const val EXTRA_SAVED = "saved_for_wifi"
        private const val MOST_TEXT = 100_000

        /** The apps kept for Wi-Fi, to install or remove. */
        /** What sharing a page looks like, for the guide. */
        fun example(context: Context): Intent = Intent(context, SwapActivity::class.java).putExtra(
            Intent.EXTRA_TEXT,
            "https://github.com/beemdevelopment/Aegis\nhttps://github.com/TeamNewPipe/NewPipe\nhttps://github.com/T8RIN/ImageToolbox",
        )

        fun waiting(context: Context): Intent = Intent(context, SwapActivity::class.java).putExtra(EXTRA_SAVED, true)
    }
}
