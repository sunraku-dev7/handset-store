package app.handset.store.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.remote.CommunityPost
import app.handset.store.data.repo.PostMarkup
import app.handset.store.ui.components.AppIconWell
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

/** How many apps one post can be about. */
private const val MAX_TAGS = 5

/** The bar on an app's page that opens what people have written about it. */
@Composable
fun AppBlogsBar(appName: String, posts: List<CommunityPost>) {
    var open by rememberSaveable { mutableStateOf(false) }
    var reading by rememberSaveable { mutableStateOf(-1L) }
    IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = true }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.Article, contentDescription = null, tint = HandsetColors.AccentBlue)
            Text("Read blogs about this", style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, modifier = Modifier.weight(1f))
            Text("${posts.size}", style = HandsetType.Body, color = HandsetColors.InkSecondary)
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = HandsetColors.InkSecondary)
        }
    }
    if (open) {
        FullScreenDialog({ open = false }) {
            DialogHeader(appName.removeSuffix("*"), { open = false })
            LazyColumn(Modifier.weight(1f)) {
                items(posts, key = { it.id }) { post ->
                    PostRow(
                        title = post.title,
                        note = PostMarkup.summary(post.body),
                        cover = PostMarkup.cover(post.body),
                        author = post,
                        onOpen = { reading = post.id },
                    )
                }
            }
        }
    }
    posts.firstOrNull { it.id == reading }?.let { post -> PostReader(post) { reading = -1L } }
}

/** The apps a post is about, on the writing screen. Tagging is optional. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagRow(tags: List<String>, apps: List<HandsetAppItem>, onChange: (List<String>) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tags.forEach { id ->
            val name = apps.firstOrNull { it.id == id }?.name?.removeSuffix("*") ?: id
            InputChip(
                selected = true,
                onClick = { onChange(tags - id) },
                label = { Text(name) },
                trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = "Remove $name", modifier = Modifier.size(16.dp)) },
            )
        }
        if (tags.size < MAX_TAGS) {
            AssistChip(
                onClick = { picking = true },
                label = { Text(if (tags.isEmpty()) "Tag an app (optional)" else "Tag another") },
                leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
        }
    }
    if (picking) {
        var query by rememberSaveable { mutableStateOf("") }
        FullScreenDialog({ picking = false }) {
            DialogHeader("Tag an app", { picking = false })
            Column(Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
                FormField("Search apps", query, { query = it })
            }
            LazyColumn(Modifier.weight(1f)) {
                items(apps.filter { it.id !in tags && it.name.contains(query.trim(), ignoreCase = true) }, key = { it.id }) { app ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                onChange(tags + app.id)
                                picking = false
                            }
                            .padding(horizontal = HandsetDimens.ScreenPad, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppIconWell(app, sizeDp = 40)
                        Text(app.name.removeSuffix("*"), style = HandsetType.Body, color = HandsetColors.InkPrimary)
                    }
                }
            }
        }
    }
}
