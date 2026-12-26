package app.handset.store.data.remote

import kotlinx.serialization.Serializable

/** `controls.json` on the data host: apps to hide on installed clients without an update. */
@Serializable
data class RemoteControls(
    val blockedAppIds: Set<String> = emptySet(),
    val blockedPackages: Set<String> = emptySet(),
) {
    fun hides(appId: String, packageName: String): Boolean =
        appId in blockedAppIds || (packageName.isNotBlank() && packageName in blockedPackages)
}
