package app.handset.store.data.repo

import android.content.Context
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.TrustTier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The package each app from the store turned out to have once it was installed, by app id.
 * Many projects never say it, and without it an installed app can't be opened or recognised.
 */
object InstalledAs {
    private val known = MutableStateFlow<Map<String, String>?>(null)

    private fun store(context: Context) = context.getSharedPreferences("installed_as", Context.MODE_PRIVATE)

    fun all(context: Context): StateFlow<Map<String, String>?> {
        known.compareAndSet(null, store(context).all.mapNotNull { (id, name) -> (name as? String)?.let { id to it } }.toMap())
        return known.asStateFlow()
    }

    fun learn(context: Context, appId: String, packageName: String) {
        if (appId.isBlank() || packageName.isBlank() || appId.startsWith("import_")) return
        if (all(context).value?.get(appId) == packageName) return
        known.update { it.orEmpty() + (appId to packageName) }
        store(context).edit().putString(appId, packageName).apply()
    }

    fun of(context: Context, app: HandsetAppItem): HandsetAppItem = app.installedAs(all(context).value?.get(app.id))
}

/** A patched app has a package for each choice of patch, so there the listed one counts when there is one. */
fun HandsetAppItem.installedAs(name: String?): HandsetAppItem = when {
    name.isNullOrBlank() || name == packageName -> this
    packageName.isNotBlank() && (trustTier == TrustTier.UNOFFICIAL || patchChoices.size > 1) -> this
    else -> copy(packageName = name)
}
