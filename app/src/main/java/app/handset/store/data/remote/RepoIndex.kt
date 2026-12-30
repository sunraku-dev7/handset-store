package app.handset.store.data.remote

import android.os.Build
import app.handset.store.data.model.ResolvedReleaseAsset
import app.handset.store.data.network.HttpClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import java.util.jar.JarFile

/** Where an `fdroidrepos://` link leads, and the key its owner signs with when the link names one. */
data class RepoAddress(val url: String, val fingerprint: String) {
    val host: String get() = url.removePrefix("https://").substringBefore('/')
}

class RepoApp(
    val packageName: String,
    val name: String,
    val about: String,
    val icon: String,
    val author: String,
    val signer: String,
    val file: ResolvedReleaseAsset,
)

class AppRepo(val name: String, val icon: String, val apps: List<RepoApp>)

/** Reads the app list of any F-Droid style repository. */
object RepoIndex {
    private const val MAX_INDEX = 64L * 1024 * 1024
    private val json = Json { ignoreUnknownKeys = true }
    private val hash = Regex("[0-9a-f]{64}")

    /** Other apps and web pages choose this address, so anything unexpected gives null. */
    fun read(link: String): RepoAddress? = runCatching {
        val uri = URI(link.trim())
        if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("fdroidrepos", "fdroidrepo") || uri.userInfo != null) return null
        val host = uri.host?.takeIf { '.' in it } ?: return null
        val path = uri.path.orEmpty().trimEnd('/')
        if (path.split('/').any { it == ".." || it == "." }) return null
        val key = uri.query.orEmpty().split('&').firstOrNull { it.substringBefore('=').equals("fingerprint", ignoreCase = true) }
            ?.substringAfter('=')?.lowercase(Locale.ROOT)?.filter { it.isLetterOrDigit() }.orEmpty()
        // A damaged key is refused. Going on without it would drop the check the link asks for.
        if (key.isNotEmpty() && !hash.matches(key)) return null
        RepoAddress("https://" + host + (if (uri.port == -1) "" else ":${uri.port}") + path, key)
    }.getOrNull()

    /** Fails when the list cannot be read, or is not signed with the key the link names. */
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun load(address: RepoAddress, cacheDir: File): AppRepo = runInterruptible(Dispatchers.IO) {
        val jar = File.createTempFile("repo", ".jar", cacheDir)
        val list = File.createTempFile("repo", ".json", cacheDir)
        try {
            download("${address.url}/entry.jar", jar, 1024 * 1024)
            val index = json.decodeFromString<Entry>(signedEntry(jar, address.fingerprint)).index
            require(index.name.startsWith("/") && ".." !in index.name) { "Unexpected address in the repository" }
            check(download(address.url + index.name, list, MAX_INDEX) == index.sha256.lowercase(Locale.ROOT)) { "The app list was changed on its way" }
            list.inputStream().buffered().use { parse(it, address.url, Build.SUPPORTED_ABIS.toList(), Build.VERSION.SDK_INT) }
        } finally {
            jar.delete()
            list.delete()
        }
    }

    internal fun signedEntry(jar: File, fingerprint: String): String = JarFile(jar, true).use { signed ->
        val entry = signed.getJarEntry("entry.json") ?: error("No app list here")
        // Java checks the signature while the entry is read, and names its signer only after that.
        val text = signed.getInputStream(entry).use { it.readBytes().decodeToString() }
        val key = entry.certificates?.firstOrNull() ?: error("The app list is not signed")
        check(fingerprint.isEmpty() || hex(MessageDigest.getInstance("SHA-256").digest(key.encoded)) == fingerprint) {
            "The app list is signed with another key"
        }
        text
    }

    @OptIn(ExperimentalSerializationApi::class)
    internal fun parse(stream: InputStream, url: String, cpus: List<String>, sdk: Int): AppRepo {
        val index = json.decodeFromStream<Index>(stream)
        val apps = index.packages.mapNotNull { (packageName, app) ->
            val newest = app.versions.values
                .filter { it.releaseChannels.isEmpty() && it.file.name.endsWith(".apk") && (it.manifest.usesSdk?.minSdkVersion ?: 1) <= sdk }
                .filter { it.manifest.nativecode.isEmpty() || it.manifest.nativecode.any { cpu -> cpu in cpus } }
                .sortedWith(
                    compareByDescending<Release> { it.manifest.versionCode }
                        .thenBy { release -> cpus.indexOfFirst { it in release.manifest.nativecode } },
                ).firstOrNull() ?: return@mapNotNull null
            app.metadata.lastUpdated to RepoApp(
                packageName = packageName,
                name = local(app.metadata.name)?.trim()?.ifEmpty { null } ?: packageName,
                about = local(app.metadata.summary).orEmpty().trim(),
                icon = local(app.metadata.icon)?.let { url + it.name }.orEmpty(),
                author = app.metadata.authorName.orEmpty(),
                signer = newest.manifest.signer?.sha256?.singleOrNull().orEmpty(),
                file = ResolvedReleaseAsset(
                    versionTag = newest.manifest.versionName,
                    assetName = newest.file.name.substringAfterLast('/'),
                    downloadUrl = url + newest.file.name,
                    sizeBytes = newest.file.size,
                    abiMatch = newest.manifest.nativecode.let { own -> cpus.firstOrNull { it in own } } ?: "universal",
                    hostLabel = "F-Droid repository",
                ),
            )
        }
        return AppRepo(local(index.repo.name).orEmpty(), local(index.repo.icon)?.let { url + it.name }.orEmpty(), apps.sortedByDescending { it.first }.map { it.second })
    }

    private fun <T> local(texts: Map<String, T>?): T? {
        if (texts.isNullOrEmpty()) return null
        val mine = Locale.getDefault()
        return texts[mine.toLanguageTag()] ?: texts[mine.language] ?: texts["en-US"] ?: texts["en"] ?: texts.values.first()
    }

    /** The SHA-256 of what was saved. */
    private fun download(url: String, to: File, limit: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        HttpClientProvider.downloadOkHttpClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            var total = 0L
            to.outputStream().use { out ->
                val input = response.body.byteStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    check(total <= limit) { "The app list is too large" }
                    digest.update(buffer, 0, count)
                    out.write(buffer, 0, count)
                }
            }
        }
        return hex(digest.digest())
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    @Serializable private class Entry(val index: Listed)
    @Serializable private class Listed(val name: String, val sha256: String)
    @Serializable private class Index(val repo: Info, val packages: Map<String, Listing> = emptyMap())
    @Serializable private class Info(val name: Map<String, String> = emptyMap(), val icon: Map<String, Stored> = emptyMap())
    @Serializable private class Stored(val name: String, val size: Long = 0)
    @Serializable private class Listing(val metadata: About, val versions: Map<String, Release> = emptyMap())
    @Serializable private class About(
        val name: Map<String, String>? = null,
        val summary: Map<String, String>? = null,
        val icon: Map<String, Stored>? = null,
        val authorName: String? = null,
        val lastUpdated: Long = 0,
    )
    @Serializable private class Release(val file: Stored, val manifest: Manifest, val releaseChannels: List<String> = emptyList())
    @Serializable private class Manifest(
        val versionName: String = "",
        val versionCode: Long = 0,
        val nativecode: List<String> = emptyList(),
        val usesSdk: Sdk? = null,
        val signer: Signer? = null,
    )
    @Serializable private class Sdk(val minSdkVersion: Int = 1)
    @Serializable private class Signer(val sha256: List<String> = emptyList())
}
