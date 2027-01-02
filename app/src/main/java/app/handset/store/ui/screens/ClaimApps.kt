package app.handset.store.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.SearchMatcher
import app.handset.store.data.remote.friendlyError
import app.handset.store.ui.AccountUiState
import app.handset.store.ui.AccountViewModel
import app.handset.store.ui.components.AppIconWell
import app.handset.store.ui.components.WideButton
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.launch

/** The server takes 20 a day from one person. */
private const val MOST_AT_ONCE = 10

/** Apps of the store that someone can say they made, by name. One somebody follows by link only is not the store's. */
internal fun claimable(store: List<HandsetAppItem>, typed: String): List<HandsetAppItem> = store
    .filter { ':' !in it.id && SearchMatcher.matches(it, typed.trim()) }
    .distinctBy { it.id }
    .sortedWith(compareByDescending<HandsetAppItem> { typed.isNotBlank() && it.name.startsWith(typed.trim(), ignoreCase = true) }.thenBy { it.name.lowercase() })

/** Every app in the store, for its developer to tick. The code to put in each project follows on the developer panel. */
@Composable
internal fun ClaimAppsPage(store: List<HandsetAppItem>, ui: AccountUiState, account: AccountViewModel, tabs: @Composable () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var typed by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    var problem by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var signingIn by rememberSaveable { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf(false) }
    if (panel) return DevPanelPage(account) { panel = false }
    if (signingIn) SignInDialog(ui, account) { signingIn = false }
    val shown = remember(store, typed) { claimable(store, typed) }

    fun claim() {
        if (!ui.signedIn) {
            signingIn = true
            return
        }
        busy = true
        problem = ""
        scope.launch {
            val failed = picked.mapNotNull { id ->
                runCatching { account.claimApp(id) }.exceptionOrNull()?.let { id to friendlyError(it, "Something went wrong. Try again.") }
            }
            panel = failed.size < picked.size
            // Whatever did not work stays ticked, with the reason.
            picked = failed.map { it.first }
            problem = failed.firstOrNull()?.let { (id, why) -> "${store.firstOrNull { it.id == id }?.name?.removeSuffix("*").orEmpty()}: $why" }.orEmpty()
            busy = false
        }
    }

    FullScreenDialog(onClose) {
        DialogHeader("My apps", onClose)
        tabs()
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            item("how") {
                Column(Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Did you make one of these?", style = HandsetType.PostTitle, color = HandsetColors.InkPrimary)
                    Text(
                        "Tick your apps. Then put a short code in each project to show it is yours. You get its reviews, its downloads on GitHub and the problems people report, and you can answer reviews.",
                        style = HandsetType.Body,
                        color = HandsetColors.InkSecondary,
                    )
                    if ((ui.profile?.projects ?: 0) > 0) TextButton(onClick = { panel = true }, contentPadding = PaddingValues(0.dp)) { Text("Open my developer panel") }
                }
            }
            item("search") {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = { Text("Find your app") },
                    singleLine = true,
                    textStyle = HandsetType.Body,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = if (typed.isEmpty()) null else ({ IconButton(onClick = { typed = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear") } }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = HandsetDimens.ScreenPad, vertical = 6.dp),
                )
            }
            if (shown.isEmpty()) {
                item("none") {
                    Text(
                        "No app by that name in the store yet. You can submit it from Home and switch on \"I'm the developer\".",
                        style = HandsetType.Body,
                        color = HandsetColors.InkSecondary,
                        modifier = Modifier.padding(HandsetDimens.ScreenPad),
                    )
                }
            }
            items(shown, key = { it.id }, contentType = { "app" }) { app ->
                val on = app.id in picked
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(on, enabled = !busy && (on || picked.size < MOST_AT_ONCE), role = Role.Checkbox) { picked = if (it) picked + app.id else picked - app.id }
                        .heightIn(min = 68.dp)
                        .padding(horizontal = HandsetDimens.ScreenPad, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AppIconWell(app, sizeDp = 44)
                    Column(Modifier.weight(1f)) {
                        Text(app.name.removeSuffix("*"), style = HandsetType.CardTitle, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(app.author.ifBlank { app.category.label }, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Checkbox(checked = on, onCheckedChange = null)
                }
            }
        }
        if (picked.isNotEmpty() || problem.isNotEmpty()) {
            Column(Modifier.padding(HandsetDimens.ScreenPad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (problem.isNotEmpty()) Text(problem, style = HandsetType.BodySmall, color = HandsetColors.DangerLocked)
                if (picked.isNotEmpty()) {
                    WideButton(
                        when {
                            busy -> "Adding…"
                            picked.size == 1 -> "I made this app"
                            else -> "I made these ${picked.size} apps"
                        },
                        ::claim,
                        enabled = !busy,
                    )
                }
            }
        }
    }
}
