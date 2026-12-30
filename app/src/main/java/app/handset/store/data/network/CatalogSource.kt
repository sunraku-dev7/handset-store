package app.handset.store.data.network

import app.handset.store.BuildConfig

/**
 * Catalog origin configuration.
 *
 * `handset.data.baseUrl` sets the address (for example `https://cdn.jsdelivr.net/gh/you/handset-data@data/`)
 * whose `shelf/` folder holds the catalog, see [app.handset.store.data.catalog.Shelf].
 */
object CatalogSource {
    private val configuredBase: String = BuildConfig.HANDSET_DATA_BASE_URL.trim()
    private val configuredBackup: String = BuildConfig.HANDSET_DATA_BACKUP_BASE_URL.trim()
    private val configuredLegacy: String = BuildConfig.HANDSET_DATA_LEGACY_BASE_URL.trim()

    val isFirstParty: Boolean = configuredBase.isNotEmpty()

    val baseUrl: String = normalizeBase(configuredBase)

    val label: String = BuildConfig.HANDSET_CATALOG_NAME

    private fun normalizeBase(raw: String): String =
        raw.trim().trimEnd('/').let { if (it.isEmpty()) "" else "$it/" }

    private fun expandGitHubMirrors(url: String, rawFirst: Boolean = false): List<String> = buildList {
        val norm = normalizeBase(url)
        if (norm.isNotEmpty()) {
            val jsdelivrMatch = Regex("""^https://cdn\.jsdelivr\.net/gh/([^/@]+)/([^/@]+)@([^/]+)/$""")
                .matchEntire(norm)
            val rawUrl = jsdelivrMatch?.let { m ->
                val (owner, repo, branch) = m.destructured
                "https://raw.githubusercontent.com/$owner/$repo/$branch/"
            }
            if (rawFirst && rawUrl != null) {
                add(rawUrl)
                add(norm)
            } else {
                add(norm)
                if (rawUrl != null) add(rawUrl)
            }
        }
    }

    private val owned: List<String> = linkedSetOf<String>().apply {
        addAll(expandGitHubMirrors(configuredBase))
        normalizeBase(configuredBackup).takeIf { it.isNotEmpty() }?.let(::add)
        addAll(expandGitHubMirrors(configuredLegacy))
    }.toList()

    /**
     * Mirror order for small live files (release.json, controls, prompts, votes): worker backup
     * and raw GitHub first so CDN edge caches never delay updates or notices.
     */
    val freshMirrors: List<String> = linkedSetOf<String>().apply {
        normalizeBase(configuredBackup).takeIf { it.isNotEmpty() }?.let(::add)
        addAll(expandGitHubMirrors(configuredBase, rawFirst = true))
        addAll(expandGitHubMirrors(configuredLegacy, rawFirst = true))
    }.toList()

    /** Raw GitHub first: jsDelivr can serve a branch file for hours after it changed. */
    val shelfMirrors: List<String> = linkedSetOf<String>().apply {
        addAll(expandGitHubMirrors(configuredBase, rawFirst = true))
        addAll(expandGitHubMirrors(configuredLegacy, rawFirst = true))
        normalizeBase(configuredBackup).takeIf { it.isNotEmpty() }?.let(::add)
    }.toList()

    val mainMirrors: List<String> = owned
}
