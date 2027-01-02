package app.handset.store.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.handset.store.data.remote.CommunityPost
import app.handset.store.data.repo.PostBlock
import app.handset.store.data.repo.PostMarkup
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.HorizontalHairline
import app.handset.store.ui.components.RollingNumber
import app.handset.store.ui.components.pop
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import coil3.compose.AsyncImage
import java.io.ByteArrayOutputStream

@Composable
private fun richText(text: String) = buildAnnotatedString {
    val link = TextLinkStyles(SpanStyle(color = HandsetColors.Accent, textDecoration = TextDecoration.Underline))
    PostMarkup.spans(text).forEach { span ->
        val style = SpanStyle(
            fontWeight = if (span.bold) FontWeight.Bold else null,
            fontStyle = if (span.italic) FontStyle.Italic else null,
        )
        if (span.url.isNotEmpty()) {
            withLink(LinkAnnotation.Url(span.url, link)) { withStyle(style) { append(span.text) } }
        } else {
            withStyle(style) { append(span.text) }
        }
    }
}

@Composable
private fun PostBody(body: String) {
    val blocks = remember(body) { PostMarkup.blocks(body) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        blocks.forEach { block ->
            when (block) {
                is PostBlock.Heading -> Text(
                    richText(block.text),
                    style = if (block.small) HandsetType.CardTitle else HandsetType.ScreenTitle,
                    color = HandsetColors.InkPrimary,
                )
                is PostBlock.Paragraph -> Text(richText(block.text), style = HandsetType.Reading, color = HandsetColors.InkPrimary)
                is PostBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(HandsetColors.Accent))
                    Text(richText(block.text), style = HandsetType.Reading, color = HandsetColors.InkSecondary)
                }
                is PostBlock.Item -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(block.number?.let { "$it." } ?: "•", style = HandsetType.Reading, color = HandsetColors.InkSecondary)
                    Text(richText(block.text), style = HandsetType.Reading, color = HandsetColors.InkPrimary)
                }
                is PostBlock.Picture -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AsyncImage(
                        model = block.url,
                        contentDescription = block.caption,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(HandsetDimens.WellRadius)),
                    )
                    // Older posts carry "picture" as a placeholder caption.
                    if (block.caption.isNotBlank() && block.caption != "picture") {
                        Text(
                            block.caption,
                            style = HandsetType.BodySmall,
                            color = HandsetColors.InkSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                PostBlock.Divider -> HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }
        }
    }
}

/** The writer's picture and name, with [detail] under the name. */
@Composable
fun AuthorLine(post: CommunityPost, detail: String = "", large: Boolean = false, modifier: Modifier = Modifier) {
    val name = post.authorName.ifBlank { post.author }
    val size = if (large) 44.dp else 28.dp
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(size).clip(CircleShape).background(HandsetColors.BgElevated), contentAlignment = Alignment.Center) {
            Text(name.take(1).uppercase(), style = HandsetType.TileLabel, color = HandsetColors.InkSecondary)
            if (post.authorAvatar.isNotBlank()) {
                AsyncImage(
                    model = post.authorAvatar,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(size),
                )
            }
        }
        Column {
            Text(name, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary, maxLines = 1)
            if (detail.isNotBlank()) {
                Text(detail, style = HandsetType.TileLabel, color = HandsetColors.InkSecondary, maxLines = 2)
            }
        }
    }
}

private fun readingTime(post: CommunityPost) = "${PostMarkup.readMinutes(post.body)} min read"

@Composable
fun PostReader(post: CommunityPost, onClose: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    FullScreenDialog(onClose) {
        IconButton(onClick = onClose, modifier = Modifier.padding(start = 8.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = HandsetColors.InkPrimary)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(post.title, style = HandsetType.ScreenTitle, color = HandsetColors.InkPrimary)
            AuthorLine(post, detail = readingTime(post), large = true)
            if (post.authorBio.isNotBlank()) {
                Text(post.authorBio, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
            }
            if (post.authorLink.startsWith("https://")) {
                TextButton(
                    onClick = { runCatching { uriHandler.openUri(post.authorLink) } },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text(post.authorLink.removePrefix("https://").removeSuffix("/"), maxLines = 1)
                }
            }
            HorizontalDivider(color = HandsetColors.InkSecondary.copy(alpha = 0.18f))
            PostBody(post.body)
            HorizontalDivider(color = HandsetColors.InkSecondary.copy(alpha = 0.18f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LikeButton(post.id)
                CommentButton(post.id)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** A heart and a count. It reads the shared account model, so every list shows the same. */
@Composable
internal fun LikeButton(postId: Long, account: AccountViewModel = viewModel()) {
    val ui by account.state.collectAsStateWithLifecycle()
    val post = ui.posts.firstOrNull { it.id == postId } ?: return
    TextButton(onClick = { account.likePost(post) }) {
        Icon(
            if (post.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = if (post.liked) "Unlike" else "Like",
            tint = if (post.liked) HandsetColors.DangerLocked else HandsetColors.InkSecondary,
            modifier = Modifier.pop(post.liked).size(20.dp),
        )
        RollingNumber("${post.likes}", HandsetType.BodySmall, HandsetColors.InkSecondary, Modifier.padding(start = 8.dp), fromZero = false)
    }
}

@Composable
private fun CommentButton(postId: Long, account: AccountViewModel = viewModel()) {
    val ui by account.state.collectAsStateWithLifecycle()
    val post = ui.posts.firstOrNull { it.id == postId } ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = true }) {
        Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null, tint = HandsetColors.InkSecondary, modifier = Modifier.size(20.dp))
        Text(
            if (post.comments == 0) "  Comment" else "  ${post.comments} comment${if (post.comments == 1) "" else "s"}",
            style = HandsetType.BodySmall,
            color = HandsetColors.InkSecondary,
        )
    }
    if (open) PostCommentsDialog(post, ui, account) {
        open = false
        account.loadCommunity()
    }
}

/** The most the server takes for one picture. */
private const val PICTURE_LIMIT = 900 * 1024

private fun Bitmap.encode(format: Bitmap.CompressFormat, quality: Int): ByteArray =
    ByteArrayOutputStream().also { compress(format, quality, it) }.toByteArray()

/** Resizes a picture and saves it as WebP, which keeps transparency. */
internal fun shrinkPicture(context: Context, uri: Uri, longest: Int): ByteArray? = runCatching {
    val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = minOf(1f, longest.toFloat() / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > longest) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    } ?: return null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val sharp = bitmap.encode(Bitmap.CompressFormat.WEBP_LOSSY, 85)
        // Lossless wins for screenshots and logos. For it the number is effort, not quality.
        val exact = bitmap.encode(Bitmap.CompressFormat.WEBP_LOSSLESS, 75)
        val best = if (exact.size < sharp.size) exact else sharp
        if (best.size <= PICTURE_LIMIT) best else bitmap.encode(Bitmap.CompressFormat.WEBP_LOSSY, 80)
    } else {
        @Suppress("DEPRECATION")
        bitmap.encode(Bitmap.CompressFormat.WEBP, 85)
    }
}.getOrNull()

/** One post as a plain row. Where [onEdit] and [onDelete] are given, a menu offers them. */
@Composable
internal fun PostRow(
    title: String,
    note: String,
    onOpen: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    cover: String? = null,
    author: CommunityPost? = null,
    noteColor: Color = HandsetColors.InkSecondary,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Column(modifier.clickable(onClick = onOpen).padding(horizontal = HandsetDimens.ScreenPad)) {
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (note.isNotBlank()) {
                    Text(note, style = HandsetType.BodySmall, color = noteColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (cover != null) {
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(HandsetDimens.WellRadius)).background(HandsetColors.BgWell),
                )
            }
        }
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                author?.let { "${it.authorName.ifBlank { it.author }} · ${readingTime(it)}" }.orEmpty(),
                style = HandsetType.TileLabel,
                color = HandsetColors.InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            author?.let { LikeButton(it.id) }
            if (onEdit != null && onDelete != null) {
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Post options", tint = HandsetColors.InkSecondary)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(
                            text = { Text("Delete", color = HandsetColors.DangerLocked) },
                            onClick = { menu = false; onDelete() },
                        )
                    }
                }
            }
        }
        HorizontalHairline()
    }
}
