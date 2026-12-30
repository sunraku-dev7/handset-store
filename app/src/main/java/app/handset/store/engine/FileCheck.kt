package app.handset.store.engine

import app.handset.store.data.network.HttpClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** A security company that says something is wrong with a file. [sure] is false when it only suspects so. */
data class Alarm(val company: String, val found: String, val sure: Boolean)

/** What the security companies on VirusTotal say about one file. [asked] counts those that gave an answer. */
data class FileVerdict(val sha256: String, val asked: Int, val alarms: List<Alarm>) {
    val page: String get() = "https://www.virustotal.com/gui/file/$sha256"
}

/**
 * Asks VirusTotal about a file, with the user's own key. [known] only sends the file's SHA-256. The file itself
 * leaves the phone in [send], which the user has to agree to first.
 *
 * Written from https://docs.virustotal.com/reference/overview
 */
class FileCheck(private val key: String) {

    /** The verdict on a file VirusTotal has seen before, or null when it has not. */
    suspend fun known(sha256: String): FileVerdict? = try {
        ask<Report>("files/$sha256").data?.attributes?.latest?.let { verdict(sha256, it) }
    } catch (refused: Refused) {
        if (refused.reason == "NotFoundError") null else throw refused
    }

    /** Sends [file] and waits until every company has looked at it. */
    suspend fun send(file: File, sha256: String): FileVerdict {
        val address = if (file.length() > SMALL) ask<Address>("files/upload_url").data else "$HOME/files"
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", file.name, file.asRequestBody()).build()
        val sent = ask<Report>(address, form).data ?: throw IOException("The file did not arrive")
        return withTimeoutOrNull(10.minutes) {
            var facts = Facts()
            while (facts.status != "completed") {
                // A free key may ask four times a minute.
                delay(15.seconds)
                facts = try {
                    ask<Report>("analyses/${sent.id}").data?.attributes ?: facts
                } catch (refused: Refused) {
                    if (refused.reason in PASSING) facts else throw refused
                }
            }
            verdict(sha256, facts.results)
        } ?: error("VirusTotal needs longer for this file. Check again later: it will have the answer by then.")
    }

    private suspend inline fun <reified T> ask(path: String, form: RequestBody? = null): T {
        val request = Request.Builder().url(if (path.startsWith("https://")) path else "$HOME/$path").header("x-apikey", key)
        if (form != null) request.post(form)
        val (ok, body) = runInterruptible(Dispatchers.IO) { web.newCall(request.build()).execute().use { it.isSuccessful to it.body.string() } }
        val json = HttpClientProvider.json
        if (ok) return json.decodeFromString(body)
        throw Refused(runCatching { json.decodeFromString<Refusal>(body).error.code }.getOrDefault(""))
    }

    /** VirusTotal said no. [reason] is its own word for why. */
    class Refused(val reason: String) : Exception(
        when (reason) {
            "WrongCredentialsError", "AuthenticationRequiredError" -> "VirusTotal does not know this key. Copy it again from your profile there."
            "UserNotActiveError" -> "Your VirusTotal account is not active yet. Open the link they sent to your email."
            "QuotaExceededError" -> "Your key has no checks left. Try again in a minute. If that fails, you have to wait until tomorrow."
            "TooManyRequestsError" -> "That was too fast for VirusTotal. Try again in a minute."
            "NotFoundError" -> "VirusTotal has no answer for this file."
            else -> "VirusTotal could not answer. Try again later."
        },
    )

    @Serializable
    private class Report(val data: Entry? = null)

    @Serializable
    private class Entry(val id: String = "", val attributes: Facts = Facts())

    @Serializable
    internal class Facts(
        val status: String = "",
        val results: Map<String, Opinion> = emptyMap(),
        @SerialName("last_analysis_results") val latest: Map<String, Opinion> = emptyMap(),
    )

    @Serializable
    internal class Opinion(val category: String = "", val result: String? = null)

    @Serializable
    private class Address(val data: String)

    @Serializable
    private class Refusal(val error: Reason)

    @Serializable
    private class Reason(val code: String = "")

    companion object {
        private const val HOME = "https://www.virustotal.com/api/v3"

        /** Larger files go to an address VirusTotal gives out for each of them. */
        private const val SMALL = 32_000_000L
        private val PASSING = setOf("QuotaExceededError", "TooManyRequestsError", "NotAvailableYet", "TransientError", "DeadlineExceededError")

        private val web by lazy { HttpClientProvider.downloadOkHttpClient.newBuilder().writeTimeout(2, TimeUnit.MINUTES).build() }

        /** Companies that cannot read APKs, failed or ran out of time have not given an answer. */
        internal fun verdict(sha256: String, opinions: Map<String, Opinion>): FileVerdict {
            val alarms = opinions.filterValues { it.category == "malicious" || it.category == "suspicious" }
                .map { (company, said) -> Alarm(company, said.result.orEmpty(), sure = said.category == "malicious") }
                .sortedWith(compareBy({ !it.sure }, { it.company.lowercase() }))
            val quiet = opinions.values.count { it.category == "harmless" || it.category == "undetected" }
            return FileVerdict(sha256, asked = alarms.size + quiet, alarms = alarms)
        }
    }
}
