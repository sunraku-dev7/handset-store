package app.handset.store.data.cards

import app.handset.store.data.model.HandsetAppItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.util.Locale

@Serializable
data class CardItem(
    val title: String,
    val url: String,
    val note: String = "",
    /** Catalog id, when the creator picked the app from the catalog. */
    val appId: String = "",
)

/** A creator's list of apps and links, such as "My top 10 apps". */
@Serializable
data class ShareCard(
    val title: String,
    val handle: String = "",
    val link: String = "",
    val description: String = "",
    val items: List<CardItem> = emptyList(),
)

object ShareCards {
    const val MAX_ITEMS = 50
    private val json = Json { ignoreUnknownKeys = true }

    /** The host of an http or https link, or null for anything else. */
    fun webHost(url: String): String? = runCatching {
        val uri = URI(url.trim())
        uri.host?.takeIf { uri.scheme?.lowercase(Locale.ROOT) in setOf("http", "https") }
    }.getOrNull()

    /** Reads an exported card and drops entries whose link is not a web link. */
    fun parse(text: String): ShareCard {
        val card = runCatching { json.decodeFromString<ShareCard>(text) }
            .getOrElse { throw IllegalArgumentException("That is not a Handset share card") }
        require(card.title.isNotBlank()) { "The card has no title" }
        return card.copy(
            link = card.link.takeIf { webHost(it) != null }.orEmpty(),
            items = card.items.filter { it.title.isNotBlank() && webHost(it.url) != null }.take(MAX_ITEMS),
        )
    }

    /** A plain list anyone can read in a chat. */
    fun asText(card: ShareCard): String =
        card.title + "\n" + card.items.mapIndexed { i, item -> "${i + 1}. ${item.title}\n${item.url}" }.joinToString("\n")

    fun encode(card: ShareCard): String = json.encodeToString(ShareCard.serializer(), card)

    /** The catalog app an item refers to, by id or by the repository in its link. */
    fun match(item: CardItem, apps: List<HandsetAppItem>): HandsetAppItem? {
        apps.firstOrNull { it.id == item.appId }?.let { return it }
        val host = webHost(item.url) ?: return null
        if (host.lowercase(Locale.ROOT) !in setOf("github.com", "gitlab.com", "codeberg.org")) return null
        val slug = URI(item.url.trim()).path.split('/').filter { it.isNotBlank() }.take(2)
            .joinToString("/").removeSuffix(".git").lowercase(Locale.ROOT)
        // Build repositories hold many apps, so only a repository with a single app is a match.
        return apps.filter { it.repoSlug.equals(slug, ignoreCase = true) }.singleOrNull()
    }
}
