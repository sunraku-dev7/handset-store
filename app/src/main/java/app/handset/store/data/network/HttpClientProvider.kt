package app.handset.store.data.network

import okhttp3.Protocol
import app.handset.store.data.remote.HandsetApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import java.io.IOException
import java.net.URI
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Asks the network's own DNS first. Some providers and ad blockers answer with an address on the phone
 * itself, or with nothing, for hosts the store needs. Public DNS over HTTPS answers then.
 */
object BackupDns : Dns {
    private class Answer(val addresses: List<InetAddress>, val expires: Long)

    private val answers = ConcurrentHashMap<String, Answer>()
    private val web by lazy { OkHttpClient.Builder().callTimeout(7, TimeUnit.SECONDS).build() }

    /** For a retry after a failed connection, when the last answer may be the reason. */
    fun forget() = answers.clear()

    override fun lookup(hostname: String): List<InetAddress> {
        val now = System.nanoTime()
        answers[hostname]?.takeIf { it.expires - now > 0 }?.let { return it.addresses }
        val ways = sequenceOf(
            { Dns.SYSTEM.lookup(hostname) },
            { askOverHttps("https://1.1.1.1/dns-query", hostname) },
            { askOverHttps("https://dns.google/resolve", hostname) },
        )
        val found = ways.map { ask -> runCatching(ask).getOrDefault(emptyList()).filterNot(::pointsAtThisPhone) }
            .firstOrNull { it.isNotEmpty() } ?: throw UnknownHostException(hostname)
        answers[hostname] = Answer(found, now + TimeUnit.MINUTES.toNanos(1))
        return found
    }

    private fun pointsAtThisPhone(address: InetAddress) = address.isLoopbackAddress || address.isAnyLocalAddress

    private fun askOverHttps(resolver: String, hostname: String): List<InetAddress> {
        val request = Request.Builder().url("$resolver?name=$hostname&type=A").header("Accept", "application/dns-json").build()
        val reply = web.newCall(request).execute().use { it.body?.string().orEmpty() }
        return HttpClientProvider.json.decodeFromString<DnsReply>(reply).answers
            .filter { it.type == ADDRESS_RECORD }
            .map { InetAddress.getByName(it.data) }
    }

    @Serializable
    private class DnsReply(@SerialName("Answer") val answers: List<DnsRecord> = emptyList())

    @Serializable
    private class DnsRecord(val type: Int = 0, val data: String = "")

    private const val ADDRESS_RECORD = 1
}

object HttpClientProvider {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    val imageOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(BackupDns)
            .dispatcher(Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 16
            })
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    val client: HttpClient by lazy {
        HttpClient(OkHttp) {
            engine {
                config {
                    dns(BackupDns)
                    dispatcher(Dispatcher().apply {
                        maxRequests = 48
                        maxRequestsPerHost = 12
                    })
                    connectionPool(ConnectionPool(12, 5, TimeUnit.MINUTES))
                    connectTimeout(10, TimeUnit.SECONDS)
                    readTimeout(25, TimeUnit.SECONDS)
                    retryOnConnectionFailure(true)
                    followRedirects(true)
                }
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000L
                connectTimeoutMillis = 10_000L
                socketTimeoutMillis = 25_000L
            }
        }
    }

    /**
     * Dedicated high-throughput OkHttp client for binary APK downloads:
     * supports concurrent range segments, long timeouts, and connection pooling.
     */
    val downloadOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(BackupDns)
            .dispatcher(Dispatcher().apply {
                maxRequests = 24
                maxRequestsPerHost = 8
            })
            .connectionPool(ConnectionPool(12, 5, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** For app files. HTTP/1.1 gives each piece of a file its own connection, where HTTP/2 would share one. */
    val apkOkHttpClient: OkHttpClient by lazy {
        downloadOkHttpClient.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(24, 1, TimeUnit.MINUTES))
            // A stalled connection is dropped and its piece carries on over a new one.
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Dedicated streaming client for APK binaries: no total wall-clock request cap so large
     * downloads over slower mobile/VPN links finish cleanly; stalls still time out after 60s of zero bytes.
     */
    val downloadClient: HttpClient by lazy {
        HttpClient(OkHttp) {
            engine {
                preconfigured = downloadOkHttpClient
            }
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000L
                socketTimeoutMillis = 45_000L
            }
        }
    }

    /** Owned catalog first, upstream fallback second (see [CatalogSource]). */
    val SHELF_MIRRORS: List<String> = CatalogSource.shelfMirrors

    val MAIN_MIRRORS: List<String> = CatalogSource.mainMirrors

    val FRESH_MIRRORS: List<String> = CatalogSource.freshMirrors

    internal fun hostOf(url: String): String =
        runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")

    suspend fun fetchWithFailover(
        mirrors: List<String>,
        relativePath: String,
        deadHosts: MutableSet<String>? = null,
    ): ByteArray {
        var lastError: Throwable? = null
        val clean = relativePath.trimStart('/')
        // A host that failed once is tried last, not dropped: one slow file must not block the rest.
        for (base in mirrors.sortedBy { deadHosts?.contains(hostOf(it)) == true }) {
            val host = hostOf(base)
            try {
                val resp = client.get(base + clean)
                if (resp.status.isSuccess()) {
                    return resp.readRawBytes()
                }
            } catch (t: Throwable) {
                lastError = t
                if (deadHosts != null && host.isNotEmpty() && t is IOException) {
                    deadHosts += host
                }
            }
        }
        throw lastError ?: IllegalStateException("All mirrors failed for $relativePath")
    }

    suspend fun fetchPublicText(url: String): String {
        val response = client.get(url)
        if (!response.status.isSuccess()) error("HTTP ${response.status.value} for $url")
        return response.readRawBytes().decodeToString()
    }

    suspend fun fetchAbsoluteText(url: String): String {
        var resp = client.get(url)
        // GitHub allows few requests an hour without a login; the store server keeps a copy of release info.
        if (resp.status.value == 403 || resp.status.value == 429) {
            val cached = HandsetApi.releaseCache(url)?.let { client.get(it) }
            if (cached?.status?.isSuccess() == true) resp = cached
        }
        if (!resp.status.isSuccess()) {
            error("HTTP ${resp.status.value} for $url")
        }
        return resp.readRawBytes().decodeToString()
    }

    suspend fun postJson(
        url: String,
        bodyJson: String,
        headers: Map<String, String> = emptyMap(),
    ) {
        val resp = client.post(url) {
            contentType(ContentType.Application.Json)
            headers.forEach { (k, v) ->
                if (v.isNotBlank()) header(k, v)
            }
            setBody(bodyJson)
        }
        if (!resp.status.isSuccess()) {
            error("HTTP ${resp.status.value}")
        }
    }
}
