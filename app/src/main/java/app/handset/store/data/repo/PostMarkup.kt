package app.handset.store.data.repo

/** One piece of a blog post. */
sealed interface PostBlock {
    data class Heading(val text: String, val small: Boolean = false) : PostBlock
    data class Paragraph(val text: String) : PostBlock
    data class Quote(val text: String) : PostBlock
    /** [number] is null for a bulleted item. */
    data class Item(val text: String, val number: Int? = null) : PostBlock
    data class Picture(val url: String, val caption: String) : PostBlock
    data object Divider : PostBlock
}

/** A post as the writing screen edits it: text, with pictures between. */
sealed interface PostPart {
    data class Words(val text: String) : PostPart
    data class Photo(val url: String, val caption: String) : PostPart
}

/** A run of text inside a block. */
data class PostSpan(val text: String, val bold: Boolean = false, val italic: Boolean = false, val url: String = "")

/** Reads the markup posts are written in. The server's `markup.js` draws the same thing on the web. */
object PostMarkup {
    private val picture = Regex("""^!\[([^\]]*)]\((https://[^\s)]+)\)$""")
    private val numbered = Regex("""^(\d{1,3})\. (.*)$""")
    private val inline = Regex("""\[([^\]]+)]\((https://[^\s)]+)\)|\*\*(.+?)\*\*(?!\*)|\*([^*\s][^*]*)\*""")

    fun blocks(body: String): List<PostBlock> {
        val blocks = mutableListOf<PostBlock>()
        val lines = mutableListOf<String>()
        var quoting = false
        fun flush() {
            if (lines.isNotEmpty()) {
                val text = lines.joinToString("\n")
                blocks += if (quoting) PostBlock.Quote(text) else PostBlock.Paragraph(text)
            }
            lines.clear()
        }
        body.lineSequence().map { it.trim() }.forEach { line ->
            val image = picture.matchEntire(line)
            val item = numbered.matchEntire(line)
            val block = when {
                image != null -> PostBlock.Picture(image.groupValues[2], image.groupValues[1])
                line == "---" -> PostBlock.Divider
                line.startsWith("## ") -> PostBlock.Heading(line.removePrefix("## "))
                line.startsWith("### ") -> PostBlock.Heading(line.removePrefix("### "), small = true)
                line.startsWith("- ") -> PostBlock.Item(line.removePrefix("- "))
                item != null -> PostBlock.Item(item.groupValues[2], item.groupValues[1].toInt())
                else -> null
            }
            when {
                block != null -> { flush(); blocks += block }
                line.isEmpty() -> flush()
                else -> {
                    val quote = line.startsWith("> ")
                    if (quote != quoting) flush()
                    quoting = quote
                    lines += if (quote) line.removePrefix("> ") else line
                }
            }
        }
        flush()
        return blocks
    }

    /** Text and pictures in turn, starting and ending with text so there is always somewhere to type. */
    fun parts(body: String): List<PostPart> {
        val parts = mutableListOf<PostPart>()
        val lines = mutableListOf<String>()
        fun words() {
            parts += PostPart.Words(lines.joinToString("\n").trim('\n'))
            lines.clear()
        }
        body.lines().forEach { line ->
            val image = picture.matchEntire(line.trim())
            if (image == null) {
                lines += line
            } else {
                words()
                parts += PostPart.Photo(image.groupValues[2], image.groupValues[1])
            }
        }
        words()
        return parts
    }

    fun join(parts: List<PostPart>): String = parts.mapNotNull { part ->
        when (part) {
            is PostPart.Words -> part.text.trim('\n').takeIf { it.isNotBlank() }
            is PostPart.Photo -> "![${part.caption.replace("]", "")}](${part.url})"
        }
    }.joinToString("\n\n")

    fun spans(text: String, bold: Boolean = false, italic: Boolean = false, url: String = ""): List<PostSpan> {
        val spans = mutableListOf<PostSpan>()
        var at = 0
        inline.findAll(text).forEach { match ->
            if (match.range.first > at) spans += PostSpan(text.substring(at, match.range.first), bold, italic, url)
            val (words, link, strong, slanted) = match.destructured
            spans += when {
                link.isNotEmpty() -> spans(words, bold, italic, link)
                strong.isNotEmpty() -> spans(strong, true, italic, url)
                else -> spans(slanted, bold, true, url)
            }
            at = match.range.last + 1
        }
        if (at < text.length) spans += PostSpan(text.substring(at), bold, italic, url)
        return spans
    }

    /** The first picture, shown on the post's card. */
    fun cover(body: String): String? = blocks(body).filterIsInstance<PostBlock.Picture>().firstOrNull()?.url

    /** At 200 words a minute, and never less than one. */
    fun readMinutes(body: String): Int = maxOf(1, (body.split(Regex("""\s+""")).count { it.isNotBlank() } + 199) / 200)

    /** The first words of a post, without the markup. */
    fun summary(body: String): String = blocks(body).filterIsInstance<PostBlock.Paragraph>().firstOrNull()
        ?.let { paragraph -> spans(paragraph.text).joinToString("") { it.text } }.orEmpty()
}
