package app.handset.store.data.repo

import app.handset.store.data.local.CachedAppEntity
import app.handset.store.data.model.HandsetAppItem
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale

/** Apps the owner accepted on the dashboard, as `GET /catalog/approved` lists them. */
@Serializable
data class AcceptedList(val apps: List<AcceptedApp> = emptyList())

@Serializable
data class AcceptedApp(
    val id: String,
    val name: String,
    val `package`: String = "",
    val category: String = "",
    val author: String = "",
    val icon: String = "",
    val summary: String = "",
    val screenshots: List<String> = emptyList(),
    val source: AcceptedSource = AcceptedSource(),
    /** The day it was accepted, as 2026-01-31. */
    @SerialName("added_at") val addedAt: String = "",
)

@Serializable
data class AcceptedSource(val kind: String = "", val repo: String = "")

// A GitHub install is found from the name alone. The others keep their address, so only their host is asked.
private val HOSTS = mapOf("github" to "", "gitlab" to "https://gitlab.com/", "codeberg" to "https://codeberg.org/")

/** Rows for the accepted apps that nothing in the store already covers. */
fun acceptedRows(accepted: List<AcceptedApp>, listed: Collection<HandsetAppItem>): List<CachedAppEntity> {
    val ids = listed.mapTo(mutableSetOf()) { it.id }
    val repos = listed.mapTo(mutableSetOf()) { it.repoSlug }
    val packages = listed.mapTo(mutableSetOf()) { it.packageName }
    return accepted.mapNotNull { app ->
        // shortcut: F-Droid links are left out, since installs only look at repository hosts. Add a lookup when one is accepted.
        val host = HOSTS[app.source.kind] ?: return@mapNotNull null
        val repo = app.source.repo.lowercase(Locale.ROOT)
        val name = app.`package`
        if (repo.isBlank() || app.id in ids || repo in repos || name.isNotBlank() && name in packages) return@mapNotNull null
        ids += app.id
        repos += repo
        packages += name
        CachedAppEntity(
            id = app.id,
            name = app.name,
            packageName = name,
            author = app.author,
            description = app.summary,
            iconUrl = app.icon,
            category = app.category,
            version = "Latest",
            size = "Varies",
            repo = repo,
            downloadUrl = if (host.isEmpty()) "#" else host + repo,
            releaseKeyword = "",
        )
    }
}

/** The store app built from the project at [url], or null while none is listed. */
fun listedAs(url: String, apps: Collection<HandsetAppItem>): HandsetAppItem? {
    val parts = url.substringAfter("://").trim('/').split('/')
    if (parts.first() == "f-droid.org") return apps.firstOrNull { it.packageName == parts.last() }
    if (parts.size < 3) return null
    val slug = "${parts[1]}/${parts[2]}".lowercase(Locale.ROOT)
    return apps.firstOrNull { it.repoSlug == slug }
}
