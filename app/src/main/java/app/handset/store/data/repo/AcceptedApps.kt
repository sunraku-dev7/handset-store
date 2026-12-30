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
    /** Filled in on the phone for F-Droid apps. */
    val version: String = "",
)

@Serializable
data class AcceptedSource(val kind: String = "", val repo: String = "", val `package`: String = "")

// A GitHub install is found from the name alone. The others keep their address, so only their host is asked.
private val HOSTS = mapOf("github" to "", "gitlab" to "https://gitlab.com/", "codeberg" to "https://codeberg.org/")

/** Rows for the accepted apps that nothing in the store already covers. */
fun acceptedRows(accepted: List<AcceptedApp>, listed: Collection<HandsetAppItem>): List<CachedAppEntity> {
    val ids = listed.mapTo(mutableSetOf()) { it.id }
    val repos = listed.mapTo(mutableSetOf()) { it.repoSlug }
    val packages = listed.mapTo(mutableSetOf()) { it.packageName }
    return accepted.mapNotNull { app ->
        if (app.source.kind == "fdroid") {
            val pkg = app.`package`.ifBlank { app.source.`package` }.trim()
            if (pkg.isBlank() || app.id in ids || pkg in packages) return@mapNotNull null
            ids += app.id
            packages += pkg
            return@mapNotNull CachedAppEntity(
                id = app.id,
                name = app.name,
                packageName = pkg,
                author = app.author.ifBlank { "F-Droid" },
                description = app.summary,
                iconUrl = app.icon,
                category = app.category,
                version = app.version.ifBlank { "Latest" },
                size = "Varies",
                repo = "",
                downloadUrl = "https://f-droid.org/en/packages/$pkg/",
                fileMatch = "",
            )
        }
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
            fileMatch = "",
        )
    }
}

/** The store app built from the project at [url], or null while none is listed. */
fun listedAs(url: String, apps: Collection<HandsetAppItem>): HandsetAppItem? {
    val parts = url.substringAfter("://").trim('/').split('/')
    if (parts.firstOrNull()?.removePrefix("www.") == "f-droid.org") {
        val pkgIdx = parts.indexOf("packages")
        val pkg = if (pkgIdx >= 0) parts.getOrNull(pkgIdx + 1) else parts.lastOrNull()
        return pkg?.takeIf { it.isNotBlank() }?.let { wanted -> apps.firstOrNull { it.packageName == wanted } }
    }
    if (parts.size < 3) return null
    val path = parts.drop(1).takeWhile { it != "-" }
    // GitLab projects can sit inside subgroups, so their whole path counts.
    val slug = (if (parts.first() == "gitlab.com") path else path.take(2)).joinToString("/").lowercase(Locale.ROOT)
    return apps.firstOrNull { it.repoSlug == slug }
}
