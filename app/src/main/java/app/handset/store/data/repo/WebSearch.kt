package app.handset.store.data.repo

import app.handset.store.data.network.HttpClientProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URLEncoder

/** An app found on GitHub or F-Droid that the store does not list. */
data class WebApp(val name: String, val about: String, val icon: String, val url: String, val stars: Int = 0)

/** Looks beyond the catalog. Nobody has checked these, so the screen says so. */
object WebSearch {
    /** Both places at once. Fails only when neither answers. */
    suspend fun find(query: String): List<WebApp> = coroutineScope {
        val words = URLEncoder.encode(query.trim(), "UTF-8")
        val answers = listOf(
            async { runCatching { readFdroid(HttpClientProvider.fetchAbsoluteText("https://search.f-droid.org/api/search_apps?q=$words")) } },
            async {
                // Any language and topic, but it has to say it is for Android.
                val address = "https://api.github.com/search/repositories?q=$words+android+in:name,description,topics+archived:false&sort=stars&per_page=15"
                runCatching { readGithub(HttpClientProvider.fetchAbsoluteText(address)) }
            },
        ).awaitAll()
        if (answers.all { it.isFailure }) throw answers.first().exceptionOrNull()!!
        answers.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.url }
    }

    internal fun readFdroid(text: String): List<WebApp> =
        HttpClientProvider.json.decodeFromString<FdroidReply>(text).apps.take(12).map { WebApp(it.name, it.summary, it.icon, it.url) }

    internal fun readGithub(text: String): List<WebApp> =
        HttpClientProvider.json.decodeFromString<GithubReply>(text).items
            .map { WebApp(it.name, it.description.orEmpty(), it.owner.avatar, it.url, it.stars) }

    @Serializable
    private class FdroidReply(val apps: List<FdroidApp> = emptyList())

    @Serializable
    private class FdroidApp(val name: String, val summary: String = "", val icon: String = "", val url: String)

    @Serializable
    private class GithubReply(val items: List<Repository> = emptyList())

    @Serializable
    private class Repository(
        val name: String,
        val description: String? = null,
        @SerialName("html_url") val url: String,
        @SerialName("stargazers_count") val stars: Int = 0,
        val owner: Owner,
    )

    @Serializable
    private class Owner(@SerialName("avatar_url") val avatar: String = "")
}
