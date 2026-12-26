package app.handset.store.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Sms
import app.handset.store.ui.components.HeroCard
import app.handset.store.ui.components.Stat
import app.handset.store.ui.components.StatGrid
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.system.Os
import android.system.OsConstants
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.ui.HandsetUiState
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.components.IosGroupedNavigationRow
import app.handset.store.ui.components.IosSectionTitle
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val permissionGroups = listOf(
    "Camera" to "android.permission.CAMERA",
    "Microphone" to "android.permission.RECORD_AUDIO",
    "Precise location" to "android.permission.ACCESS_FINE_LOCATION",
    "Contacts" to "android.permission.READ_CONTACTS",
    "Text messages" to "android.permission.READ_SMS",
)

/** Reads a system property; many are hidden from apps, and then this returns an empty string. */
private fun property(name: String): String = runCatching {
    ProcessBuilder("getprop", name).start().inputStream.bufferedReader().use { it.readText().trim() }
}.getOrDefault("")

private fun deviceFacts(context: Context): List<Pair<String, String>> {
    val storage = StatFs(Environment.getDataDirectory().absolutePath)
    val pageSize = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(0L)
    val bootloader = when (property("ro.boot.flash.locked")) {
        "1" -> "Locked"
        "0" -> "Unlocked"
        else -> "Not reported"
    }
    val selinux = when (property("ro.boot.selinux")) {
        "permissive" -> "Permissive"
        "enforcing" -> "Enforcing"
        else -> "Not reported"
    }
    return listOf(
        "Model" to "${Build.MANUFACTURER} ${Build.MODEL}",
        "Chip" to if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE,
        "CPU types" to Build.SUPPORTED_ABIS.joinToString(),
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "Security patch" to Build.VERSION.SECURITY_PATCH,
        "Memory page size" to if (pageSize > 0) "${pageSize / 1024} KB" else "Not reported",
        "Bootloader" to bootloader,
        "SELinux" to selinux,
        "Free storage" to "${Formatter.formatFileSize(context, storage.availableBytes)} of " +
            Formatter.formatFileSize(context, storage.totalBytes),
    )
}

/** How many apps you installed currently hold each sensitive permission. */
private fun permissionCounts(context: Context): List<Pair<String, String>> {
    @Suppress("DEPRECATION")
    val installed = context.packageManager.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        .filter { (it.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM == 0 }
    fun PackageInfo.holds(permission: String): Boolean {
        val index = requestedPermissions?.indexOf(permission) ?: -1
        return index >= 0 && (requestedPermissionsFlags?.get(index) ?: 0) and
            PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
    }
    return permissionGroups.map { (label, permission) ->
        label to "${installed.count { it.holds(permission) }} apps"
    }
}

@Composable
fun SystemToolsScreen(
    state: HandsetUiState,
    onInspect: (HandsetAppItem) -> Unit,
    onInstallFile: (Uri) -> Unit = {},
) {
    val context = LocalContext.current
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onInstallFile(uri)
    }
    val facts by produceState(emptyList<Pair<String, String>>()) {
        value = withContext(Dispatchers.IO) { deviceFacts(context) }
    }
    val permissions by produceState(emptyList<Pair<String, String>>()) {
        value = withContext(Dispatchers.IO) { permissionCounts(context) }
    }
    val inspectable = state.installedMatches.map { it.app }.distinctBy { it.id }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 128.dp)) {
        item("device") {
            // Always drawn, so the list opens at the top instead of anchoring on a later item.
            val values = facts.toMap()
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HeroCard(
                    title = values["Model"] ?: "${Build.MANUFACTURER} ${Build.MODEL}",
                    subtitle = "Android ${values["Android"] ?: Build.VERSION.RELEASE}",
                    icon = Icons.Rounded.PhoneAndroid,
                )
                StatGrid(
                    listOf(
                        Stat("Chip", values["Chip"] ?: "…", Icons.Rounded.Memory, HandsetColors.CatDeGoogle),
                        Stat("Free storage", values["Free storage"] ?: "…", Icons.Rounded.Storage, HandsetColors.TrustVerified),
                        Stat("Security patch", values["Security patch"] ?: "…", Icons.Rounded.Security, HandsetColors.TrustUnofficial),
                        Stat("CPU types", values["CPU types"] ?: "…", Icons.Rounded.DeveloperBoard, HandsetColors.CatCustom),
                    ),
                )
            }
        }
        item("details") {
            FactsCard("Details", facts.filter { it.first in setOf("Memory page size", "Bootloader", "SELinux") })
        }
        item("permissions") {
            if (permissions.isNotEmpty()) {
                IosSectionTitle("Permissions held by your apps")
                StatGrid(
                    permissions.map { (label, count) ->
                        val (icon, tint) = when (label) {
                            "Camera" -> Icons.Rounded.PhotoCamera to HandsetColors.TrustVerified
                            "Microphone" -> Icons.Rounded.Mic to HandsetColors.TrustUnofficial
                            "Precise location" -> Icons.Rounded.LocationOn to HandsetColors.AccentBlue
                            "Contacts" -> Icons.Rounded.Contacts to HandsetColors.CatCustom
                            else -> Icons.Rounded.Sms to HandsetColors.CatDeGoogle
                        }
                        Stat(label, count, icon, tint)
                    },
                    perRow = 3,
                )
            }
        }
        item("local_installer") {
            IosSectionTitle("Local package installer")
            IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
                IosGroupedNavigationRow(
                    title = "Install APK, XAPK, APKM, or ZIP",
                    valueText = "Choose file",
                    icon = Icons.Rounded.FileOpen,
                    iconBg = HandsetColors.SignalOrange,
                    showDivider = false,
                    onClick = { pickFile.launch(arrayOf("*/*")) },
                )
            }
        }
        item("analyzer_title") { IosSectionTitle("APK analyzer") }
        item("analyzer") {
            IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
                if (inspectable.isEmpty()) {
                    Text(
                        "Install an app from the catalog to inspect it here.",
                        style = HandsetType.BodySmall,
                        color = HandsetColors.InkSecondary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                inspectable.forEachIndexed { index, app ->
                    IosGroupedNavigationRow(
                        title = app.name.removeSuffix("*"),
                        leading = { InstalledAppIcon(app.packageName) },
                        showDivider = index < inspectable.lastIndex,
                        onClick = { onInspect(app) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FactsCard(title: String, rows: List<Pair<String, String>>) {
    IosSectionTitle(title)
    IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, style = HandsetType.BodySmall, color = HandsetColors.InkSecondary)
                    Text(value, style = HandsetType.BodySmall, color = HandsetColors.InkPrimary, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
