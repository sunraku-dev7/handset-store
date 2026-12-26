package app.handset.store.data.debloat

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One package from the Universal Android Debloater Next Generation list (GPL-3.0, see NOTICE). */
@Serializable
data class DebloatDefinition(val removal: String = "", val description: String = "")

object Debloat {
    const val LIST_URL = "https://raw.githubusercontent.com/Universal-Debloater-Alliance/" +
        "universal-android-debloater-next-generation/main/resources/assets/uad_lists.json"

    /** Safety tiers offered in the app. "Unsafe" entries are never shown. */
    val tiers = listOf("Recommended", "Advanced", "Expert")

    private val json = Json { ignoreUnknownKeys = true }
    private val packageShape = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*")

    // Removing any of these can leave the phone unusable, whatever a list says.
    private val alwaysProtected = setOf(
        "android", "com.android.shell", "com.android.systemui", "com.android.settings",
        "com.android.packageinstaller", "com.google.android.packageinstaller",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.providers.settings", "moe.shizuku.privileged.api", "app.handset.store",
    )

    fun parse(text: String): Map<String, DebloatDefinition> =
        json.decodeFromString<Map<String, DebloatDefinition>>(text).filterValues { it.removal in tiers }

    fun canRemove(packageName: String, inUse: Set<String>): Boolean =
        packageShape.matches(packageName) && packageName !in alwaysProtected && packageName !in inUse

    /** Removes for the main user only. The system copy stays on the phone, so it can be restored. */
    fun removeCommand(packageName: String): List<String> =
        listOf("pm", "uninstall", "-k", "--user", "0", packageName)

    fun restoreCommand(packageName: String): List<String> =
        listOf("cmd", "package", "install-existing", "--user", "0", packageName)
}
