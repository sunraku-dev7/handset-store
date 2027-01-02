package app.handset.store.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

/** NOTICE and LICENSE as they are in the project. The build puts both files in the app. */
@Composable
internal fun LicensesPage(onClose: () -> Unit) {
    val context = LocalContext.current
    val parts = remember {
        listOf("NOTICE", "LICENSE").flatMap { file -> licenseParts(context.assets.open(file).use { it.readBytes().decodeToString() }) }
    }
    FullScreenDialog(onClose) {
        DialogHeader("Licenses", onClose)
        SelectionContainer(Modifier.weight(1f)) {
            LazyColumn(
                contentPadding = PaddingValues(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(parts) { Text(it, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary) }
            }
        }
    }
}

/** The files break lines at about 80 letters, too wide for a phone. Full lines run on, short ones still end there. */
internal fun licenseParts(text: String): List<String> = text.split(Regex("\\n\\s*\\n"))
    .map { part ->
        val lines = part.lines().filterNot { line -> line.isNotBlank() && line.all { it == '-' } }
        buildString {
            lines.forEachIndexed { index, line ->
                append(line.trim().replace(Regex(" {2,}"), " "))
                val below = lines.getOrNull(index + 1) ?: return@forEachIndexed
                val next = below.trim()
                // A heading starts at the edge, with its text set in below it.
                val heading = !line.startsWith(" ") && below.startsWith(" ")
                val goesOn = line.length >= 56 && !heading && !next.startsWith("http") && !next.startsWith("* ") && !next.startsWith("- ")
                append(if (goesOn) ' ' else '\n')
            }
        }.trim()
    }
    .filter { it.isNotEmpty() }
