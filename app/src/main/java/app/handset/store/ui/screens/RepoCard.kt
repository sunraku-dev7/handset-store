package app.handset.store.ui.screens

import app.handset.store.ui.components.WideButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.handset.store.HandsetApp
import app.handset.store.data.local.RadarRepoEntity
import app.handset.store.data.remote.AppRepo
import app.handset.store.data.remote.RepoAddress
import app.handset.store.data.remote.RepoApp
import app.handset.store.data.remote.RepoIndex
import app.handset.store.data.repo.sizeLabel
import app.handset.store.engine.AppInstallManager
import app.handset.store.engine.AppInstallProgress
import app.handset.store.engine.DeviceScannerEngine
import app.handset.store.ui.components.ActionPillVariant
import app.handset.store.ui.components.FastRemoteIcon
import app.handset.store.ui.components.IosAppActionPill
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The apps of an F-Droid style repository, to install without having F-Droid. Nothing is added to the phone. */
@Composable
fun RepoCard(address: RepoAddress, app: HandsetApp, onOpenPage: () -> Unit, onClose: () -> Unit) {
    val str = LocalStrings.current
    val context = LocalContext.current
    var repo by remember(address) { mutableStateOf<AppRepo?>(null) }
    var failed by remember(address) { mutableStateOf(false) }
    var attempt by remember(address) { mutableIntStateOf(0) }
    var wanted by remember(address) { mutableStateOf("") }
    LaunchedEffect(address, attempt) {
        failed = false
        try {
            app.applyInstallChoices()
            repo = RepoIndex.load(address, context.cacheDir)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val found = repo
    FloatingCard(onClose) {
        CardHeader(
            icon = found?.icon ?: "".takeIf { failed },
            name = found?.name?.ifEmpty { null } ?: address.host,
            about = if (found != null) str.repoApps.format(found.apps.size) else if (failed) "" else str.repoLooking,
            onClose = onClose,
        )
        when {
            found != null -> {
                val shown = remember(found, wanted) {
                    val word = wanted.trim()
                    found.apps.filter { word.isEmpty() || it.name.contains(word, true) || it.about.contains(word, true) || it.packageName.contains(word, true) }
                }
                if (found.apps.size > 6) {
                    OutlinedTextField(
                        value = wanted,
                        onValueChange = { wanted = it },
                        modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                        singleLine = true,
                        textStyle = HandsetType.Body.copy(color = HandsetColors.InkPrimary),
                        label = { Text(str.repoSearch, color = HandsetColors.InkSecondary) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = HandsetColors.InkSecondary) },
                        shape = RoundedCornerShape(HandsetDimens.WellRadius),
                    )
                }
                LazyColumn(Modifier.heightIn(max = 380.dp).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(shown, key = { it.packageName }) { RepoRow(it, address, app) }
                }
            }
            failed -> {
                Text(str.repoFailed, style = HandsetType.Body, color = HandsetColors.InkSecondary, modifier = Modifier.padding(end = 8.dp))
                WideButton(str.tryAgain, { attempt++ }, Modifier.padding(end = 8.dp))
            }
            else -> CardLoading(str.repoLooking)
        }
        CardTiles(listOf(leaveTile(str.leaveBrowser, onOpenPage)))
    }
}

@Composable
private fun RepoRow(item: RepoApp, address: RepoAddress, app: HandsetApp) {
    val str = LocalStrings.current
    val context = LocalContext.current
    val id = "repo:${address.host}:${item.packageName}"
    val states by app.downloader.states.collectAsState()
    val progress = states[id] ?: AppInstallProgress.Idle
    val installed by produceState("", progress, item) {
        value = withContext(Dispatchers.IO) { DeviceScannerEngine.getInstalledPackagesMap(context)[item.packageName].orEmpty() }
    }
    val open = installed.isNotEmpty() && !DeviceScannerEngine.computeUpdateState(item.file.versionTag, installed).first
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FastRemoteIcon(url = item.icon, name = item.name, iconSize = 44.dp)
        Column(Modifier.weight(1f)) {
            Text(item.name, style = HandsetType.Body, color = HandsetColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (progress as? AppInstallProgress.Failed)?.reason
                    ?: listOf(sizeLabel(item.file.sizeBytes), item.about).filter { it.isNotEmpty() }.joinToString(" · "),
                style = HandsetType.BodySmall,
                color = if (progress is AppInstallProgress.Failed) HandsetColors.DangerLocked else HandsetColors.InkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IosAppActionPill(
            label = when {
                open -> str.btnOpen
                progress is AppInstallProgress.Failed -> str.btnRetry
                installed.isNotEmpty() -> str.btnUpdate
                else -> str.installLabel.uppercase()
            },
            variant = if (open) ActionPillVariant.SECONDARY_GRAY else ActionPillVariant.GET,
            progress = progress,
            onClick = {
                if (open) {
                    AppInstallManager.openApp(context, item.packageName)
                } else {
                    val entry = RadarRepoEntity(
                        id = id,
                        name = item.name,
                        author = item.author.ifEmpty { address.host },
                        repoUrl = address.url,
                        packageName = item.packageName,
                        latestVersion = item.file.versionTag,
                        downloadUrl = item.file.downloadUrl,
                        iconUrl = item.icon,
                    )
                    // The signed list names the key of each app, so a swapped file is refused.
                    app.downloader.startDownloadAndInstall(app.radar.toAppItem(entry).copy(signingFingerprint = item.signer), preResolved = item.file)
                }
            },
            onCancel = { app.downloader.cancelDownload(id) },
        )
    }
}
