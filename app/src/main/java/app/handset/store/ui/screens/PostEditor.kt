package app.handset.store.ui.screens

import app.handset.store.data.remote.friendlyError
import androidx.compose.material3.TextButton
import app.handset.store.data.model.HandsetAppItem
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.handset.store.data.repo.PostMarkup
import app.handset.store.data.repo.PostPart
import app.handset.store.ui.AccountUiState
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One stretch of text or one picture on the writing screen. */
private sealed interface Piece {
    class Words(text: String) : Piece {
        var value by mutableStateOf(TextFieldValue(text))
    }

    /** [url] is the phone's own address for the picture until the upload finishes. */
    data class Photo(val url: String, val caption: String) : Piece {
        val uploading: Boolean get() = !url.startsWith("http")
    }
}

private fun pieces(body: String): List<Piece> = PostMarkup.parts(body).map {
    when (it) {
        is PostPart.Words -> Piece.Words(it.text)
        is PostPart.Photo -> Piece.Photo(it.url, it.caption)
    }
}

private fun List<Piece>.body(): String = PostMarkup.join(
    map {
        when (it) {
            is Piece.Words -> PostPart.Words(it.value.text)
            is Piece.Photo -> PostPart.Photo(it.url, it.caption)
        }
    },
)

/** Puts [prefix] at the start of the cursor's line, or takes it away if it is already there. */
internal fun toggleLine(value: TextFieldValue, prefix: String): TextFieldValue {
    val at = value.selection.start
    val start = value.text.lastIndexOf('\n', at - 1) + 1
    return if (value.text.startsWith(prefix, start)) {
        val text = value.text.removeRange(start, start + prefix.length)
        TextFieldValue(text, TextRange((at - prefix.length).coerceAtLeast(start)))
    } else {
        val text = value.text.substring(0, start) + prefix + value.text.substring(start)
        TextFieldValue(text, TextRange(at + prefix.length))
    }
}

/** Surrounds the selection, leaving the cursor after it, or between the two when nothing is selected. */
internal fun wrap(value: TextFieldValue, before: String, after: String): TextFieldValue {
    val (from, to) = value.selection.min to value.selection.max
    val text = value.text.substring(0, from) + before + value.text.substring(from, to) + after + value.text.substring(to)
    val cursor = if (from == to) from + before.length else to + before.length + after.length
    return TextFieldValue(text, TextRange(cursor))
}

private val marks = Regex("""(?m)^(#{2,3} |> |- )|\*\*(.+?)\*\*|\[([^\]\n]*)]\((\S*?)\)""")

/** Shows headings, bold and links as they will look. The marks stay, faint, so the cursor never jumps. */
private class Styled(
    private val heading: TextStyle,
    private val faint: SpanStyle,
    private val link: SpanStyle,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val out = AnnotatedString.Builder(text.text)
        marks.findAll(text.text).forEach { match ->
            val from = match.range.first
            val to = match.range.last + 1
            val start = match.groups[1]
            val bold = match.groups[2]
            val words = match.groups[3]
            when {
                start != null -> {
                    out.addStyle(faint, from, to)
                    if (start.value.startsWith("#")) {
                        val end = text.text.indexOf('\n', to).takeIf { it >= 0 } ?: text.length
                        out.addStyle(SpanStyle(fontSize = heading.fontSize, fontWeight = FontWeight.Bold), from, end)
                    }
                }
                bold != null -> {
                    out.addStyle(SpanStyle(fontWeight = FontWeight.Bold), from, to)
                    out.addStyle(faint, from, from + 2)
                    out.addStyle(faint, to - 2, to)
                }
                words != null -> {
                    out.addStyle(faint, from, to)
                    out.addStyle(link, from + 1, from + 1 + words.value.length)
                }
            }
        }
        return TransformedText(out.toAnnotatedString(), OffsetMapping.Identity)
    }
}

/** Writes a new post, or changes the one with [postId]. A new post is kept as a draft until published. */
@Composable
fun PostEditor(postId: Long?, apps: List<HandsetAppItem>, ui: AccountUiState, account: AccountViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // One draft per account, so switching accounts does not show someone else's writing.
    val drafts = remember(ui.username) {
        context.getSharedPreferences("handset_draft_${ui.username}", Context.MODE_PRIVATE)
    }
    var title by remember(drafts) { mutableStateOf(if (postId == null) drafts.getString("title", "").orEmpty() else "") }
    val parts = remember(drafts) {
        mutableStateListOf<Piece>().apply { addAll(pieces(if (postId == null) drafts.getString("body", "").orEmpty() else "")) }
    }
    var tags by remember(drafts) {
        mutableStateOf(if (postId == null) drafts.getString("tags", "").orEmpty().split('\n').filter { it.isNotBlank() } else emptyList())
    }
    var focused by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(postId != null) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    // The published text as opened. Edits to a published post are not kept as a draft.
    var opened by remember { mutableStateOf<Triple<String, String, List<String>>?>(null) }
    var discard by remember { mutableStateOf(false) }
    val body = parts.body()
    val uploading = parts.any { it is Piece.Photo && it.uploading }

    LaunchedEffect(postId) {
        if (postId == null) return@LaunchedEffect
        runCatching { account.loadPost(postId) }
            .onSuccess {
                title = it.title
                tags = it.appIds
                parts.clear()
                parts.addAll(pieces(it.body))
                opened = Triple(title, parts.body(), tags)
                loading = false
            }
            .onFailure { error = friendlyError(it, "Couldn't open the post") }
    }

    fun keepDraft() {
        // Pictures still uploading have no address that will last.
        val saved = parts.filterNot { it is Piece.Photo && it.uploading }.body()
        if (postId == null) {
            drafts.edit().putString("title", title).putString("body", saved).putString("tags", tags.joinToString("\n")).apply()
        }
    }
    LaunchedEffect(title, body, tags) {
        delay(600)
        keepDraft()
    }
    val close = {
        if (opened != null && opened != Triple(title, parts.body(), tags)) {
            discard = true
        } else {
            keepDraft()
            onClose()
        }
    }
    if (discard) {
        HandsetAlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("Discard your changes?") },
            text = { Text("The post stays as it was.") },
            confirmButton = { TextButton(onClick = onClose) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep editing") } },
        )
    }

    fun words(): Piece.Words? = (parts.getOrNull(focused) as? Piece.Words) ?: parts.lastOrNull() as? Piece.Words

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        uris.forEach { uri ->
            val target = words() ?: return@forEach
            val at = parts.indexOf(target)
            val cut = target.value.selection.start
            val after = Piece.Words(target.value.text.substring(cut).trimStart('\n'))
            target.value = TextFieldValue(target.value.text.substring(0, cut).trimEnd('\n'), TextRange(cut))
            val local = uri.toString()
            parts.add(at + 1, Piece.Photo(local, ""))
            parts.add(at + 2, after)
            focused = at + 2
            scope.launch {
                runCatching {
                    val webp = withContext(Dispatchers.IO) { shrinkPicture(context, Uri.parse(local), 1600) }
                    account.uploadPicture(checkNotNull(webp) { "That picture can't be read" })
                }.onSuccess { url ->
                    val index = parts.indexOfFirst { it is Piece.Photo && it.url == local }
                    if (index >= 0) parts[index] = (parts[index] as Piece.Photo).copy(url = url)
                }.onFailure {
                    error = friendlyError(it, "Couldn't add the picture")
                    removePhoto(parts, local)
                }
            }
        }
    }

    FullScreenDialog(close) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.Rounded.Close, contentDescription = "Close", tint = HandsetColors.InkPrimary) }
            Text(
                if (uploading) "Adding picture…" else "",
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            if (ui.signedIn) {
                Button(
                    enabled = !sending && !loading && !uploading && title.isNotBlank() && body.isNotBlank(),
                    onClick = {
                        sending = true
                        error = ""
                        scope.launch {
                            runCatching { account.savePost(postId, title.trim(), body, tags) }
                                .onSuccess {
                                    if (postId == null) drafts.edit().clear().apply()
                                    onClose()
                                }
                                .onFailure { error = friendlyError(it, "Couldn't publish") }
                            sending = false
                        }
                    },
                ) { Text(if (postId == null) "Publish" else "Save") }
            }
        }
        if (error.isNotBlank()) {
            Text(
                error,
                style = HandsetType.BodySmall,
                color = HandsetColors.TrustUnofficial,
                modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad),
            )
        }
        if (!ui.signedIn) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(HandsetDimens.ScreenPad),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("You need an account to write posts.", style = HandsetType.Body, color = HandsetColors.InkPrimary)
                SignInForm(ui, account)
            }
            return@FullScreenDialog
        }
        if (loading) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@FullScreenDialog
        }

        val faint = SpanStyle(color = HandsetColors.InkSecondary.copy(alpha = 0.45f))
        val link = SpanStyle(color = HandsetColors.Accent)
        val heading = HandsetType.ScreenTitle
        val styled = remember(faint, link, heading) { Styled(heading, faint, link) }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(HandsetDimens.ScreenPad),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PlainField(title, { title = it.replace("\n", " ").take(120) }, "Title", HandsetType.ScreenTitle)
            TagRow(tags, apps) { tags = it }
            parts.forEachIndexed { index, part ->
                when (part) {
                    is Piece.Words -> BasicTextField(
                        value = part.value,
                        onValueChange = {
                            part.value = it
                            focused = index
                        },
                        textStyle = HandsetType.Body.copy(color = HandsetColors.InkPrimary),
                        cursorBrush = SolidColor(HandsetColors.Accent),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        visualTransformation = styled,
                        // The last box is tall so a tap anywhere below the text starts typing.
                        modifier = Modifier.fillMaxWidth(),
                        minLines = if (index == parts.lastIndex) 8 else 1,
                        decorationBox = { field ->
                            if (part.value.text.isEmpty() && parts.size == 1) {
                                Text("Tell your story", style = HandsetType.Body, color = HandsetColors.InkSecondary)
                            }
                            field()
                        },
                    )
                    is Piece.Photo -> Column {
                        Box(contentAlignment = Alignment.TopEnd) {
                            AsyncImage(
                                model = part.url,
                                contentDescription = part.caption.ifBlank { "Picture" },
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(HandsetDimens.WellRadius)),
                            )
                            if (part.uploading) CircularProgressIndicator(Modifier.align(Alignment.Center))
                            IconButton(
                                onClick = { removePhoto(parts, part.url) },
                                modifier = Modifier.padding(6.dp).size(40.dp).clip(CircleShape).background(HandsetColors.BgSurface),
                            ) { Icon(Icons.Rounded.Close, contentDescription = "Remove picture", tint = HandsetColors.InkPrimary) }
                        }
                        PlainField(
                            part.caption,
                            { parts[index] = part.copy(caption = it.replace("\n", " ").take(150)) },
                            "Add a caption",
                            HandsetType.BodySmall,
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = HandsetColors.InkSecondary.copy(alpha = 0.2f))
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            fun edit(change: (TextFieldValue) -> TextFieldValue) {
                words()?.let { it.value = change(it.value) }
            }
            Tool(Icons.Rounded.Image, "Add picture") {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            Tool(Icons.Rounded.Title, "Heading") { edit { toggleLine(it, "## ") } }
            Tool(Icons.Rounded.FormatBold, "Bold") { edit { wrap(it, "**", "**") } }
            Tool(Icons.Rounded.FormatListBulleted, "List") { edit { toggleLine(it, "- ") } }
            Tool(Icons.Rounded.Link, "Link") {
                // A link already copied is used; otherwise the cursor waits where it goes.
                val copied = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
                val address = copied.takeIf { it.startsWith("https://") && it.none(Char::isWhitespace) }
                edit { value ->
                    val label = if (value.selection.collapsed) wrap(value, "link", "") else value
                    val selected = if (value.selection.collapsed) {
                        label.copy(selection = TextRange(value.selection.start, value.selection.start + 4))
                    } else {
                        label
                    }
                    val done = wrap(selected, "[", "](${address ?: "https://"})")
                    if (address == null) done.copy(selection = TextRange(done.selection.start - 1)) else done
                }
            }
        }
    }
}

/** Takes a picture out and joins the text on either side of it. */
private fun removePhoto(parts: MutableList<Piece>, url: String) {
    val at = parts.indexOfFirst { it is Piece.Photo && it.url == url }
    if (at < 0) return
    val before = parts.getOrNull(at - 1) as? Piece.Words
    val after = parts.getOrNull(at + 1) as? Piece.Words
    parts.removeAt(at)
    if (before != null && after != null) {
        val joined = listOf(before.value.text, after.value.text).filter { it.isNotEmpty() }.joinToString("\n\n")
        before.value = TextFieldValue(joined, TextRange(before.value.text.length))
        parts.removeAt(at)
    }
}

@Composable
private fun PlainField(value: String, onChange: (String) -> Unit, hint: String, style: TextStyle) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        textStyle = style.copy(color = HandsetColors.InkPrimary),
        cursorBrush = SolidColor(HandsetColors.Accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        decorationBox = { field ->
            if (value.isEmpty()) Text(hint, style = style, color = HandsetColors.InkSecondary)
            field()
        },
    )
}

@Composable
private fun Tool(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, contentDescription = label, tint = HandsetColors.InkPrimary) }
}
