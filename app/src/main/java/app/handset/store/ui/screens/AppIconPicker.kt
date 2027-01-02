package app.handset.store.ui.screens

import app.handset.store.ui.AccountViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.handset.store.R
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetType
import coil3.compose.AsyncImage

/** The home screen icons. Each is an alias in the manifest, and exactly one is switched on. */
enum class AppIcon(private val alias: String, val label: String, val picture: Int) {
    // Keeps the name the launcher already knows, so nobody loses the icon on their home screen with the update.
    BLUE("MainActivity", "Blue", R.drawable.ic_launcher_handset),
    LIGHT("IconLight", "Light", R.drawable.ic_launcher_light),
    BLACK("IconBlack", "Black", R.drawable.ic_launcher_black),
    /** A thank-you for people who helped a lot. */
    GOLD("IconGold", "Gold", R.drawable.ic_launcher_gold),
    ;

    private fun component(context: Context) = ComponentName(context.packageName, "app.handset.store.$alias")

    companion object {
        fun current(context: Context): AppIcon = entries.firstOrNull {
            context.packageManager.getComponentEnabledSetting(it.component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } ?: BLUE

        fun use(context: Context, icon: AppIcon) {
            // The new one first, so there is never a moment without an icon.
            entries.sortedByDescending { it == icon }.forEach {
                val state = if (it == icon) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                context.packageManager.setComponentEnabledSetting(it.component(context), state, PackageManager.DONT_KILL_APP)
            }
        }
    }
}

@Composable
fun AppIconPicker(modifier: Modifier = Modifier, account: AccountViewModel = viewModel()) {
    val context = LocalContext.current
    val ui by account.state.collectAsStateWithLifecycle()
    var chosen by remember { mutableStateOf(AppIcon.current(context)) }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        val earned = ui.signedIn && ui.profile?.level in setOf("Expert", "Guide")
        AppIcon.entries.filter { it != AppIcon.GOLD || earned || chosen == AppIcon.GOLD }.forEach { icon ->
            val on = icon == chosen
            Column(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(role = Role.RadioButton) { AppIcon.use(context, icon); chosen = icon }
                    .semantics { selected = on }
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AsyncImage(
                    model = icon.picture,
                    contentDescription = null,
                    modifier = Modifier
                        .size(60.dp)
                        .border(2.dp, if (on) HandsetColors.Accent else HandsetColors.BorderHairline, RoundedCornerShape(16.dp))
                        .padding(4.dp)
                        .clip(RoundedCornerShape(13.dp)),
                )
                Text(icon.label, style = HandsetType.BodySmall, color = if (on) HandsetColors.Accent else HandsetColors.InkSecondary)
            }
        }
    }
}
