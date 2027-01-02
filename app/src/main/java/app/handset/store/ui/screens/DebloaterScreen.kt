package app.handset.store.ui.screens

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.handset.store.R
import app.handset.store.data.debloat.Debloat
import app.handset.store.data.debloat.DebloatDefinition
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.engine.ShizukuBridge
import app.handset.store.ui.components.HandsetAlertDialog
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.components.IosSegmentedControl
import app.handset.store.ui.components.LocalDockVisible
import app.handset.store.ui.components.reveal
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BloatPackage(
    val packageName: String,
    val label: String,
    val definition: DebloatDefinition,
    val installed: Boolean,
)

data class DebloatUiState(
    val loading: Boolean = true,
    val shizukuReady: Boolean = false,
    val packages: List<BloatPackage> = emptyList(),
    val error: String = "",
    val report: String = "",
)

class DebloaterViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(DebloatUiState())
    val state = _state.asStateFlow()

    private val cache: File get() = File(getApplication<Application>().filesDir, "uad_lists.json")

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = "") }
            runCatching { withContext(Dispatchers.IO) { scan(definitions()) } }
                .onSuccess { found ->
                    _state.update {
                        it.copy(loading = false, packages = found, shizukuReady = ShizukuBridge.hasPermission())
                    }
                }
                .onFailure {
                    _state.update {
                        it.copy(loading = false, error = "Could not get the bloatware list. Connect once to download it.")
                    }
                }
        }
    }

    private suspend fun definitions(): Map<String, DebloatDefinition> {
        val weekMs = 7L * 24 * 60 * 60 * 1000
        // Null too for a copy cut short by the app closing, so it is downloaded again.
        val saved = runCatching { Debloat.parse(cache.readText()) }.getOrNull()
        if (saved != null && System.currentTimeMillis() - cache.lastModified() < weekMs) return saved
        return runCatching {
            val text = HttpClientProvider.fetchAbsoluteText(Debloat.LIST_URL)
            // Only a readable list replaces the cached copy.
            Debloat.parse(text).also { cache.writeText(text) }
        }.getOrElse { saved ?: throw it }
    }

    private fun scan(definitions: Map<String, DebloatDefinition>): List<BloatPackage> {
        val context = getApplication<Application>()
        val packages = context.packageManager
        // The keyboard and home app in use are left alone.
        val inUse = buildSet {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')?.let(::add)
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            @Suppress("DEPRECATION")
            packages.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.let(::add)
        }
        @Suppress("DEPRECATION")
        return packages.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .mapNotNull { info ->
                val definition = definitions[info.packageName] ?: return@mapNotNull null
                if (!Debloat.canRemove(info.packageName, inUse)) return@mapNotNull null
                BloatPackage(
                    packageName = info.packageName,
                    label = packages.getApplicationLabel(info).toString(),
                    definition = definition,
                    installed = info.flags and ApplicationInfo.FLAG_INSTALLED != 0,
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    fun connectShizuku() {
        viewModelScope.launch {
            val granted = ShizukuBridge.requestPermission()
            _state.update {
                it.copy(
                    shizukuReady = granted,
                    report = if (granted) "" else "Start Shizuku, then allow Handset Store.",
                )
            }
        }
    }

    fun apply(targets: List<BloatPackage>, restore: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, report = "") }
            val failed = ArrayList<String>()
            targets.forEach { target ->
                val command = if (restore) {
                    Debloat.restoreCommand(target.packageName)
                } else {
                    Debloat.removeCommand(target.packageName)
                }
                val result = ShizukuBridge.run(getApplication(), *command.toTypedArray()).getOrNull()
                if (result == null || !result.ok) failed += "${target.label}: ${result?.output ?: "no reply from Shizuku"}"
            }
            val verb = if (restore) "Restored" else "Removed"
            _state.update {
                it.copy(report = "$verb ${targets.size - failed.size} of ${targets.size}. ${failed.joinToString(" ")}")
            }
            load()
        }
    }
}

/** The icon the phone shows for a package, also for one removed for this user. */
@Composable
internal fun InstalledAppIcon(packageName: String, size: Dp = 44.dp) {
    val manager = LocalContext.current.packageManager
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val icon by produceState<ImageBitmap?>(null, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                manager.getApplicationInfo(packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                    .loadIcon(manager).toBitmap(pixels, pixels).asImageBitmap()
            }.getOrNull()
        }
    }
    // The phone's own icons already come shaped.
    Box(Modifier.size(size)) {
        icon?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
}

@Composable
fun DebloaterScreen(model: DebloaterViewModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var preview by remember { mutableStateOf(false) }
    val restoring = view == Debloat.tiers.size

    LaunchedEffect(Unit) { model.load() }

    val shown = state.packages.filter {
        if (restoring) !it.installed else it.installed && it.definition.removal == Debloat.tiers[view]
    }
    val chosen = shown.filter { it.packageName in selected }

    val dockVisible = LocalDockVisible.current
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(HandsetDimens.ScreenPad, 4.dp, HandsetDimens.ScreenPad, 200.dp)) {
        item("controls") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!state.shizukuReady) {
                    IosGroupedCard {
                        IosGroupedNavigationRow(
                            title = "Connect Shizuku",
                            icon = ImageVector.vectorResource(R.drawable.ic_tab_shizuku),
                            iconBg = HandsetColors.TrustUnofficial,
                            showDivider = false,
                            onClick = model::connectShizuku,
                        )
                    }
                }
                IosSegmentedControl(
                    options = listOf("Safe", "Advanced", "Expert", "Removed"),
                    icons = listOf(Icons.Rounded.VerifiedUser, Icons.Rounded.Tune, Icons.Rounded.Warning, Icons.Rounded.RestoreFromTrash),
                    selectedIndex = view,
                    onSelect = {
                        view = it
                        selected = emptySet()
                    },
                )
                Text(
                    text = when (view) {
                        0 -> "Safe for most people to remove."
                        1 -> "Some features may stop working. Read each description."
                        2 -> "Can break calls, updates or settings. Only remove what you understand."
                        else -> "Removed for your user. Select any to bring them back."
                    },
                    style = HandsetType.BodySmall,
                    color = if (view == 2) HandsetColors.TrustUnofficial else HandsetColors.InkSecondary,
                )
                val note = state.error.ifBlank { state.report }
                if (note.isNotBlank()) Text(note, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary)
                if (state.loading) Text("Working…", style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                if (!state.loading && shown.isEmpty() && state.error.isBlank()) {
                    Text("Nothing here on this phone.", style = HandsetType.Body, color = HandsetColors.InkSecondary)
                }
            }
        }
        itemsIndexed(shown, key = { _, it -> it.packageName }) { at, item ->
            val checked = item.packageName in selected
            val toggle = { selected = if (checked) selected - item.packageName else selected + item.packageName }
            Row(
                modifier = Modifier.reveal().fillMaxWidth().clickable(role = Role.Checkbox, onClick = toggle).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InstalledAppIcon(item.packageName)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.label, style = HandsetType.CardTitle, color = HandsetColors.InkPrimary)
                    Text(item.packageName, style = HandsetType.Telemetry, color = HandsetColors.InkTelemetry)
                Text(
                    item.definition.description.lineSequence().firstOrNull().orEmpty(),
                    style = HandsetType.BodySmall,
                    color = HandsetColors.InkSecondary,
                    maxLines = 2,
                )
                }
                Checkbox(checked = checked, onCheckedChange = { toggle() })
            }
        }
        item("uad_credit") {
            Text(
                text = "Safety tiers and package notes from Universal Android Debloater Next Generation (UAD-ng), GPL-3.0.",
                style = HandsetType.BodySmall,
                color = HandsetColors.InkSecondary,
                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
            )
        }
    }

    if (chosen.isNotEmpty()) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = HandsetDimens.ScreenPad, end = HandsetDimens.ScreenPad, bottom = if (dockVisible) 84.dp else 16.dp),
        ) {
            Button(
                onClick = { preview = true },
                enabled = !state.loading,
                colors = ButtonDefaults.buttonColors(containerColor = HandsetColors.Accent, contentColor = HandsetColors.OnAccent),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text(if (restoring) "Preview restore (${chosen.size})" else "Preview removal (${chosen.size})", style = HandsetType.CardTitle)
            }
        }
    }
    }

    if (preview) {
        HandsetAlertDialog(
            onDismissRequest = { preview = false },
            containerColor = HandsetColors.BgSurface,
            title = { Text(if (restoring) "Restore ${chosen.size}?" else "Remove ${chosen.size}?", style = HandsetType.CardTitle) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("These commands will run through Shizuku:", style = HandsetType.BodySmall)
                    chosen.forEach {
                        val command = if (restoring) Debloat.restoreCommand(it.packageName) else Debloat.removeCommand(it.packageName)
                        Text(command.joinToString(" "), style = HandsetType.Telemetry)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = state.shizukuReady,
                    onClick = {
                        preview = false
                        selected = emptySet()
                        model.apply(chosen, restoring)
                    },
                ) { Text(if (state.shizukuReady) "Run" else "Connect Shizuku first") }
            },
            dismissButton = { TextButton(onClick = { preview = false }) { Text("Cancel") } },
        )
    }
}
