package app.handset.store.data.remote

import kotlinx.coroutines.CancellationException
import java.util.Properties
import app.handset.store.data.repo.PlayRefusal
import android.content.Context
import android.os.Build
import app.handset.store.data.local.RadarRepoEntity
import app.handset.store.data.model.ApkPart
import app.handset.store.data.model.ResolvedReleaseAsset
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.repo.LinkHost
import app.handset.store.data.repo.LinkedRelease
import app.handset.store.data.repo.ReleaseLink
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.android.NativeDeviceProperties
import com.aurora.gplayapi.device.DeviceRegistry
import com.aurora.gplayapi.engine.OkHttpEngine
import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.AppFile
import com.aurora.gplayapi.model.Restriction
import com.aurora.gplayapi.session.DefaultPlaySessions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** An app as Google Play describes it. [asTablet] when Play gives it to tablets only. */
class PlayOffer(private val app: App, val asTablet: Boolean = false) {
    val packageName: String get() = app.packageName
    val name: String get() = app.displayName
    val icon: String get() = app.iconArtwork.url
    val about: String get() = app.shortDescription
    val versionCode: Long get() = app.versionCode
    val offerType: Int get() = app.offerType

    val price: String get() = app.price
    val canInstall: Boolean get() = refusal == null

    /** Null when Handset can install it. Paid apps need an account, and some need parts only the Play Store can place. */
    val refusal: PlayRefusal?
        get() = when {
            !app.isFree -> PlayRefusal.PAID
            app.restriction in otherPhones -> PlayRefusal.DEVICE
            app.restriction != Restriction.AVAILABLE && app.restriction !in otherCountries || app.versionCode <= 0 ||
                app.dependencies.dependentLibraries.isNotEmpty() || !app.fileList.all { it.isApk } -> PlayRefusal.OTHER
            else -> null
        }

    /** What to know before installing it: it may not work well here. */
    val caution: PlayRefusal? get() = PlayRefusal.DEVICE.takeIf { asTablet }

    val entry: RadarRepoEntity
        get() = ReleaseLink(LinkHost.PLAY, packageName).let { link ->
            RadarRepoEntity(
                id = link.id,
                name = name.ifBlank { packageName },
                author = app.developerName,
                repoUrl = link.source,
                sourceKind = LinkHost.PLAY.label,
                packageName = packageName,
                latestVersion = app.versionName.ifBlank { "Latest" },
                sizeLabel = if (app.size > 0) String.format(Locale.US, "%.1f MB", app.size / (1024.0 * 1024.0)) else "",
                downloadUrl = link.source,
                iconUrl = icon,
                description = about,
                releaseDate = app.updatedOn,
                notes = app.changes,
            )
        }
}

// Play marks these but still hands over the files.
private val otherCountries = setOf(Restriction.UNAVAILABLE_COUNTRY, Restriction.UNAVAILABLE_COUNTRY_OR_CARRIER)
private val otherPhones = setOf(Restriction.UNAVAILABLE_DEVICE_HARDWARE, Restriction.UNAVAILABLE_DEVICE_SDK_LEVEL)
private val AppFile.isApk get() = type == AppFile.Type.BASE || type == AppFile.Type.SPLIT

/**
 * Free apps from Google's own servers, for those nobody else publishes. It never signs in: Google sees which
 * phone model asks, as it does when the Play Store asks, but no account. Apps it keeps for tablets are asked for as one.
 */
class PlayStore(private val context: Context) {
    private val phone by lazy { NativeDeviceProperties.read(context) }
    private val engine by lazy { OkHttpEngine(HttpClientProvider.downloadOkHttpClient) }
    private val sessions by lazy { sessionsFor("phone", phone) }
    private val client by lazy { PlayClient(engine, sessions) }

    /** A tablet that runs what this phone runs, so the files still fit it. */
    private val tablet by lazy {
        val known = DeviceRegistry.byId("px_tablet") ?: error("No tablet to ask as")
        val mixed = Properties().apply {
            putAll(known.properties)
            for (key in listOf("Platforms", "Build.VERSION.SDK_INT", "Build.VERSION.RELEASE", "GL.Version", "GL.Extensions", "SharedLibraries", "Screen.Density")) {
                phone.getProperty(key)?.let { put(key, it) }
            }
        }
        PlayClient(engine, sessionsFor("tablet", mixed))
    }

    private fun sessionsFor(id: String, properties: Properties): DefaultPlaySessions {
        val device = DeviceRegistry.parse(id, properties)
        return DefaultPlaySessions(engine, device = { device }, locale = { Locale.getDefault() })
    }

    /** The library keeps the session for hours, so the first app asked for afterwards does not wait for it. */
    suspend fun connect() {
        withContext(Dispatchers.IO) { sessions.session() }
    }

    /** One request for all of them, and one more for those Play keeps for tablets. Whatever Play does not have is left out. */
    suspend fun offers(packageNames: List<String>): List<PlayOffer> = withContext(Dispatchers.IO) {
        if (packageNames.isEmpty()) return@withContext emptyList()
        val offers = client.apps.details(packageNames).map { PlayOffer(it) }
        val refused = offers.filter { it.refusal == PlayRefusal.DEVICE }.map { it.packageName }
        val forTablets = if (refused.isEmpty()) emptyMap() else {
            try {
                tablet.apps.details(refused).map { PlayOffer(it, asTablet = true) }.filter { it.canInstall }.associateBy { it.packageName }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyMap()
            }
        }
        offers.map { forTablets[it.packageName] ?: it }
    }

    /** The files for this phone, or null when only the Play Store itself can install the app. */
    suspend fun release(packageName: String): LinkedRelease? = withContext(Dispatchers.IO) {
        val offer = offers(listOf(packageName)).firstOrNull { it.packageName == packageName && it.canInstall } ?: return@withContext null
        val files = (if (offer.asTablet) tablet else client).delivery.resolve(packageName = packageName, versionCode = offer.versionCode, offerType = offer.offerType)
        if (files.isEmpty() || !files.all { it.isApk && it.url.startsWith("https://") }) return@withContext null
        LinkedRelease(
            offer.entry,
            listOf(
                ResolvedReleaseAsset(
                    versionTag = offer.entry.latestVersion,
                    assetName = "$packageName.apks",
                    downloadUrl = files.first().url,
                    sizeBytes = files.sumOf { it.size },
                    abiMatch = Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
                    hostLabel = LinkHost.PLAY.label,
                    parts = files.map { ApkPart(it.name.substringAfterLast('/'), it.url, it.size, it.sha256) },
                ),
            ),
        )
    }
}
