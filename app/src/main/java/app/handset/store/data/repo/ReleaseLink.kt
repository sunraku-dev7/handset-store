package app.handset.store.data.repo

import app.handset.store.data.local.RadarRepoEntity
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.ResolvedReleaseAsset
import app.handset.store.data.model.TrustTier
import kotlinx.serialization.Serializable
import java.net.URI
import java.util.Locale

enum class LinkHost(val label: String, val address: String) {
    GITHUB("GitHub", "https://github.com/"),
    GITLAB("GitLab", "https://gitlab.com/"),
    CODEBERG("Codeberg", "https://codeberg.org/"),
    FDROID("F-Droid", "https://f-droid.org/packages/"),
    IZZY("IzzyOnDroid", "https://apt.izzysoft.de/packages/"),
    PLAY("Google Play", "https://play.google.com/store/apps/details?id="),
    ;

    /** App stores name an app by its package, the others by whose project it is. */
    val byPackage: Boolean get() = this == FDROID || this == IZZY || this == PLAY
}

/** A link to an open source project, one of its releases, or an app on F-Droid or IzzyOnDroid. */
@Serializable
data class ReleaseLink(
    val host: LinkHost,
    /** `owner/repo`, or the package name. */
    val project: String,
    /** Empty for the newest release. */
    val tag: String = "",
    /** The file the link itself downloads. */
    val file: String = "",
) {
    val source: String get() = host.address + project

    /** The project itself, rather than one release or file of it. */
    val isWhole: Boolean get() = tag.isEmpty() && file.isEmpty()

    /** What Radar calls the same project. */
    val id: String get() = (if (host == LinkHost.PLAY) "radar:play:" else "radar:") + project.lowercase(Locale.ROOT)

    val name: String get() = if (host.byPackage) project else project.substringAfterLast('/')

    /** The picture its owner uses there, where it can be had without asking first. */
    val icon: String get() = when (host) {
        LinkHost.GITHUB -> "https://github.com/${project.substringBefore('/')}.png?size=160"
        LinkHost.CODEBERG -> "https://codeberg.org/${project.substringBefore('/')}.png"
        else -> ""
    }

    /** The catalog app this leads to. A project can hold several apps, and then nothing says which one is meant. */
    fun listedIn(apps: List<HandsetAppItem>): HandsetAppItem? = apps.filter { app ->
        app.trustTier != TrustTier.UNOFFICIAL && !app.id.startsWith("radar:") &&
            if (host.byPackage) {
                app.packageName == project
            } else {
                // The file's own address holds the new name of a project that was renamed.
                app.downloadUrl.startsWith("$source/", ignoreCase = true) || app.repoSlug.equals(project, ignoreCase = true) &&
                    (app.downloadUrl.startsWith(host.address) || host == LinkHost.GITHUB && !app.downloadUrl.startsWith("https://"))
            }
    }.let { if (host.byPackage) it.firstOrNull() else it.singleOrNull() }

    /** The same project's F-Droid page, for a link that names no release. Owner and name must both match, as names alone repeat. */
    fun onFdroid(apps: List<HandsetAppItem>): ReleaseLink? {
        if (host.byPackage || tag.isNotEmpty() || file.isNotEmpty()) return null
        return apps.singleOrNull {
            it.trustTier != TrustTier.UNOFFICIAL && it.downloadUrl.startsWith("https://f-droid.org/repo/") &&
                it.name.equals(name, ignoreCase = true) && it.author.equals(project.substringBefore('/'), ignoreCase = true)
        }?.let { read("https://f-droid.org/packages/${it.packageName}") }
    }

    companion object {
        internal val address = Regex("""https://[^\s<>"'\])]+""")
        private val owner = Regex("""[A-Za-z0-9][A-Za-z0-9._-]*""")
        private val repo = Regex("""[A-Za-z0-9._-]*[A-Za-z0-9_-][A-Za-z0-9._-]*""")
        private val packageName = Regex("""[A-Za-z]\w*(\.\w+)+""")

        // Pages of the sites themselves that look like owner/repo.
        private val notOwners = ("about account admin api apps assets attachments codespaces collections contact customer-stories " +
            "dashboard enterprise events explore features groups help issues join login logout marketplace new notifications org " +
            "organizations orgs pricing profile projects pulls readme resources search security sessions settings signup site " +
            "solutions sponsors stars team topics trending user users").split(' ').toSet()

        fun isPackage(name: String): Boolean = packageName.matches(name)

        /** Every such link in a text, in order. */
        fun findAll(text: String): List<Pair<String, ReleaseLink>> = address.findAll(text)
            .map { it.value.trimEnd('.', ',', ';', ':', '!', '?', '*') }
            .mapNotNull { link -> read(link)?.let { link to it } }.toList()

        /**
         * The one link a shared text is about. F-Droid and browsers put the app's name or the page's title around it,
         * and reading that as a post about apps only costs time.
         */
        fun sharedAlone(text: String): String? {
            // Some apps put the address in both the text and the subject.
            val link = address.findAll(text).map { it.value.trimEnd('.', ',', ';', ':', '!', '?', '*') }.distinct().singleOrNull() ?: return null
            val found = read(link) ?: return null
            val around = text.replace(link, "").trim()
            if (around.length > 200) return null
            return link.takeIf { found.host.byPackage || around.isEmpty() || SwapFinder.plain(found.name) in SwapFinder.plain(around) }
        }

        /** Other apps and web pages choose this address, so anything unexpected gives null. */
        fun read(link: String): ReleaseLink? = runCatching {
            val uri = URI(link.trim())
            if (uri.scheme != "https" || uri.port != -1 || uri.userInfo != null) return null
            val parts = uri.path.split('/').filter { it.isNotEmpty() }
            if (parts.any { it == ".." || it == "." }) return null
            when (uri.host) {
                "github.com" -> project(LinkHost.GITHUB, parts)
                "codeberg.org" -> project(LinkHost.CODEBERG, parts)
                "gitlab.com" -> gitlab(parts)
                // With or without a language in front.
                "f-droid.org" -> app(LinkHost.FDROID, parts.dropWhile { it != "packages" && it != "app" }.drop(1).takeIf { parts.size <= 3 })
                "apt.izzysoft.de" -> app(
                    LinkHost.IZZY,
                    if (parts.take(3) == listOf("fdroid", "index", "apk")) parts.drop(3) else parts.drop(1).takeIf { parts.first() == "packages" },
                )
                else -> null
            }
        }.getOrNull()

        private fun app(host: LinkHost, rest: List<String>?): ReleaseLink? =
            rest?.singleOrNull()?.takeIf(packageName::matches)?.let { ReleaseLink(host, it) }

        private fun named(host: LinkHost, parts: List<String>): ReleaseLink? {
            if (parts.size < 2 || parts.first().lowercase(Locale.ROOT) in notOwners) return null
            val path = parts.dropLast(1) + parts.last().removeSuffix(".git")
            if (!path.dropLast(1).all(owner::matches) || !repo.matches(path.last())) return null
            return ReleaseLink(host, path.joinToString("/"))
        }

        private fun project(host: LinkHost, parts: List<String>): ReleaseLink? {
            val base = named(host, parts.take(2)) ?: return null
            val rest = parts.drop(3)
            return when {
                parts.size == 2 -> base
                parts[2] != "releases" -> null
                rest.isEmpty() || rest == listOf("latest") -> base
                rest.size == 3 && rest[0] == "latest" && rest[1] == "download" -> base.copy(file = rest[2])
                // A tag may hold slashes of its own.
                rest.size >= 2 && rest[0] == "tag" -> base.copy(tag = rest.drop(1).joinToString("/"))
                rest.size >= 3 && rest[0] == "download" ->
                    base.copy(tag = rest.drop(1).dropLast(1).joinToString("/"), file = rest.last())
                else -> null
            }
        }

        /** Projects there can sit in groups inside groups. A dash ends the name. */
        private fun gitlab(parts: List<String>): ReleaseLink? {
            val base = named(LinkHost.GITLAB, parts.takeWhile { it != "-" }) ?: return null
            val rest = parts.dropWhile { it != "-" }.drop(1)
            return when {
                "-" !in parts -> base
                rest.firstOrNull() != "releases" -> null
                rest.size == 1 || rest.drop(1) == listOf("permalink", "latest") -> base
                rest.size == 2 -> base.copy(tag = rest[1])
                rest.size >= 4 && rest[2] == "downloads" -> base.copy(tag = rest[1], file = rest.last())
                else -> null
            }
        }
    }
}

/** What a release link leads to: the project as Radar would store it, and the files this phone can run, best first. */
class LinkedRelease(val entry: RadarRepoEntity, val files: List<ResolvedReleaseAsset>)
