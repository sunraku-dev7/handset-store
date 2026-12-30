package app.handset.store.data.local

import app.handset.store.data.repo.CatalogRepository
import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.handset.store.data.model.CurrencyCatalog
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Locale

@Volatile
private var settings: DataStore<Preferences>? = null
private val settingsLock = Any()

private val Context.dataStore: DataStore<Preferences>
    get() = settings ?: synchronized(settingsLock) {
        settings ?: applicationContext.let { app ->
            PreferenceDataStoreFactory.create(
                // A settings file damaged by a dead battery comes back from the copy; without this the app could not open again.
                corruptionHandler = ReplaceFileCorruptionHandler { preferencesFrom(app.settingsCopy().all) },
                produceFile = { app.preferencesDataStoreFile("handset_prefs") },
            ).also { settings = it }
        }
    }

private fun Context.settingsCopy() = getSharedPreferences("handset_prefs_copy", Context.MODE_PRIVATE)

internal fun preferencesFrom(copy: Map<String, *>): Preferences = mutablePreferencesOf().apply {
    copy.forEach { (name, value) ->
        when (value) {
            is Boolean -> this[booleanPreferencesKey(name)] = value
            is Int -> this[intPreferencesKey(name)] = value
            is Float -> this[floatPreferencesKey(name)] = value
            is String -> this[stringPreferencesKey(name)] = value
            is Set<*> -> this[stringSetPreferencesKey(name)] = value.filterIsInstance<String>().toSet()
        }
    }
}

/** Keeps a second copy of the settings, for as long as the app runs. */
suspend fun keepSettingsCopy(context: Context) = context.dataStore.data.collect { prefs ->
    val copy = context.settingsCopy().edit().clear()
    prefs.asMap().forEach { (key, value) ->
        when (value) {
            is Boolean -> copy.putBoolean(key.name, value)
            is Int -> copy.putInt(key.name, value)
            is Float -> copy.putFloat(key.name, value)
            is String -> copy.putString(key.name, value)
            is Set<*> -> copy.putStringSet(key.name, value.filterIsInstance<String>().toSet())
        }
    }
    copy.apply()
}

/** Raise it when the guide for people who updated has something new to show. */
private const val NEW_GUIDE = 1

/** How often the savings card shows that it can be swiped. */
private const val SWIPE_HINTS = 3

object PrefKeys {
    val CURRENCY = stringPreferencesKey("currency")
    val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
    val SOUND_EFFECTS = booleanPreferencesKey("sound_effects")
    val SOUND_VOLUME = floatPreferencesKey("sound_volume")
    val SOUND_RESPECT_SILENT = booleanPreferencesKey("sound_respect_silent")
    val SOUND_SCROLL_TICKS = booleanPreferencesKey("sound_scroll_ticks")
    val SOUND_STYLE = stringPreferencesKey("sound_style")
    val APPEARANCE = stringPreferencesKey("appearance")
    val USE_SHIZUKU = booleanPreferencesKey("use_shizuku")
    val USE_ROOT = booleanPreferencesKey("use_root")
    val CHOOSE_PATCHES = booleanPreferencesKey("choose_patches")
    val CHOSEN_BUILDS = stringPreferencesKey("chosen_builds")
    val HELD_UPDATES = stringPreferencesKey("held_updates")
    val UPDATE_SOURCES = stringPreferencesKey("update_sources")
    val WIFI_QUEUE = stringPreferencesKey("wifi_queue")
    val UNOFFICIAL_ACK = booleanPreferencesKey("unofficial_ack")
    val INCLUDE_UNOFFICIAL_IN_TOTAL = booleanPreferencesKey("include_unofficial_total")
    val VIRUSTOTAL_API_KEY = stringPreferencesKey("virustotal_api_key")
    val MORPHE_REPO_SLUG = stringPreferencesKey("morphe_repo_slug")
    val LAUNCH_COUNT = intPreferencesKey("launch_count")
    val HANDLED_PROMPTS = stringSetPreferencesKey("handled_prompts")
        val VOTED_POLLS = stringSetPreferencesKey("voted_polls")
    val UPDATES_TOLD = stringSetPreferencesKey("updates_told")
    val RADAR_OFFERED = stringSetPreferencesKey("radar_offered")
    val SWIPE_HINTS = intPreferencesKey("swipe_hints")
    val RADAR_SEARCHED = stringPreferencesKey("radar_searched_days")
    val SIDELOADED_PAGES = stringPreferencesKey("sideloaded_pages")
    val FEEDBACK_HANDLED_ID = stringPreferencesKey("feedback_handled_id")
    val APP_LANGUAGE = stringPreferencesKey("app_language")
    val ONBOARDED_SETUP = booleanPreferencesKey("onboarded_setup")
    val TUTORIAL_SEEN = booleanPreferencesKey("tutorial_seen")
    val GUIDE_SEEN = intPreferencesKey("guide_seen")
    val SATISFIED_UPDATES_JSON = stringPreferencesKey("satisfied_updates_json")
    val THEME_STYLE = stringPreferencesKey("theme_style")
    val ABI_PREFERENCE = stringPreferencesKey("abi_preference")
}

/** Phones sold with 4 GB of memory or less. Blur makes them stutter, so they start with the plain theme. */
internal fun isWeakPhone(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return false
    val memory = android.app.ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    return manager.isLowRamDevice || memory.totalMem < 4_000_000_000L
}

/** Held instead of a version: no updates at all for that app. */
const val EVERY_VERSION = "*"

class UserPreferences(private val context: Context) {
    private val defaultCurrency: String
        get() = CurrencyCatalog.defaultForLocale()

    val currencyFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.CURRENCY] ?: defaultCurrency
    }

    val unofficialAckFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.UNOFFICIAL_ACK] ?: false
    }

    val includeUnofficialFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.INCLUDE_UNOFFICIAL_IN_TOTAL] ?: true
    }

    val reducedMotionFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.REDUCED_MOTION] ?: false
    }

    val soundEffectsFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.SOUND_EFFECTS] ?: true
    }

    val soundVolumeFlow: Flow<Float> = context.dataStore.data.map { prefs ->
        (prefs[PrefKeys.SOUND_VOLUME] ?: 1f).coerceIn(0f, 1f)
    }

    val soundRespectSilentFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.SOUND_RESPECT_SILENT] ?: true
    }

    val soundScrollTicksFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.SOUND_SCROLL_TICKS] ?: true
    }

    val useShizukuFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.USE_SHIZUKU] ?: false
    }

    val virusTotalApiKeyFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.VIRUSTOTAL_API_KEY] ?: ""
    }

    val morpheRepoSlugFlow: Flow<String> = context.dataStore.data.map { prefs ->
        val raw = prefs[PrefKeys.MORPHE_REPO_SLUG]?.trim().orEmpty()
        if (raw.isBlank() || raw.lowercase() in CatalogRepository.RETIRED_BUILD_REPOS) {
            CatalogRepository.DEFAULT_MORPHE_BUILDS_REPO
        } else {
            raw
        }
    }

    val languageFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.APP_LANGUAGE] ?: ""
    }

    val onboardedSetupFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.ONBOARDED_SETUP] ?: false
    }

    val themeStyleFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.THEME_STYLE] ?: if (isWeakPhone(context)) "opaque" else "liquid_glass"
    }

    val abiPreferenceFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.ABI_PREFERENCE] ?: "auto"
    }

    suspend fun setCurrency(currency: String) {
        val code = CurrencyCatalog.find(currency).code
        context.dataStore.edit { it[PrefKeys.CURRENCY] = code }
    }

    suspend fun setLanguageAndCurrencyOnboarded(
        languageTag: String,
        currencyCode: String,
        themeStyleId: String? = null,
    ) {
        val code = CurrencyCatalog.find(currencyCode).code
        context.dataStore.edit {
            it[PrefKeys.APP_LANGUAGE] = languageTag.trim()
            it[PrefKeys.CURRENCY] = code
            if (!themeStyleId.isNullOrBlank()) {
                it[PrefKeys.THEME_STYLE] = themeStyleId
            }
            // A new person gets the whole guide, not the short one for people who updated.
            if (it[PrefKeys.ONBOARDED_SETUP] != true) it[PrefKeys.GUIDE_SEEN] = NEW_GUIDE
            it[PrefKeys.ONBOARDED_SETUP] = true
        }
    }

    suspend fun setThemeStyle(themeStyleId: String) {
        context.dataStore.edit { it[PrefKeys.THEME_STYLE] = themeStyleId }
    }

    suspend fun setAbiPreference(abiId: String) {
        context.dataStore.edit { it[PrefKeys.ABI_PREFERENCE] = abiId }
    }

    suspend fun setLanguage(languageTag: String) {
        context.dataStore.edit { it[PrefKeys.APP_LANGUAGE] = languageTag.trim() }
    }

    suspend fun ackUnofficial() {
        context.dataStore.edit { it[PrefKeys.UNOFFICIAL_ACK] = true }
    }

    suspend fun setIncludeUnofficial(include: Boolean) {
        context.dataStore.edit { it[PrefKeys.INCLUDE_UNOFFICIAL_IN_TOTAL] = include }
    }

    suspend fun setReducedMotion(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.REDUCED_MOTION] = enabled }
    }

    suspend fun setSoundEffects(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.SOUND_EFFECTS] = enabled }
    }

    suspend fun setSoundVolume(vol: Float) {
        context.dataStore.edit { it[PrefKeys.SOUND_VOLUME] = vol.coerceIn(0f, 1f) }
    }

    suspend fun setSoundRespectSilent(respect: Boolean) {
        context.dataStore.edit { it[PrefKeys.SOUND_RESPECT_SILENT] = respect }
    }

    val soundStyleFlow: Flow<String> = context.dataStore.data.map { it[PrefKeys.SOUND_STYLE].orEmpty() }

    val appearanceFlow: Flow<String> = context.dataStore.data.map { it[PrefKeys.APPEARANCE].orEmpty() }

    suspend fun setAppearance(id: String) {
        context.dataStore.edit { it[PrefKeys.APPEARANCE] = id }
    }

    suspend fun setSoundStyle(id: String) {
        context.dataStore.edit { it[PrefKeys.SOUND_STYLE] = id }
    }

    suspend fun setSoundScrollTicks(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.SOUND_SCROLL_TICKS] = enabled }
    }

    suspend fun setUseShizuku(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.USE_SHIZUKU] = enabled }
    }

    suspend fun setVirusTotalApiKey(key: String) {
        context.dataStore.edit { it[PrefKeys.VIRUSTOTAL_API_KEY] = key.trim() }
    }

    suspend fun setMorpheRepoSlug(slug: String) {
        val clean = slug.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .trim('/')
            .ifBlank { CatalogRepository.DEFAULT_MORPHE_BUILDS_REPO }
        context.dataStore.edit { it[PrefKeys.MORPHE_REPO_SLUG] = clean }
    }

    suspend fun incrementLaunchCount(): Int {
        var updated = 1
        context.dataStore.edit { prefs ->
            updated = (prefs[PrefKeys.LAUNCH_COUNT] ?: 0) + 1
            prefs[PrefKeys.LAUNCH_COUNT] = updated
        }
        return updated
    }

    suspend fun getFeedbackHandledId(): String =
        context.dataStore.data.map { it[PrefKeys.FEEDBACK_HANDLED_ID].orEmpty() }.first()

    suspend fun markFeedbackHandled(promptId: String) {
        context.dataStore.edit { it[PrefKeys.FEEDBACK_HANDLED_ID] = promptId }
        markPromptHandled(promptId)
    }

    suspend fun handledPromptIds(): Set<String> =
        context.dataStore.data.first()[PrefKeys.HANDLED_PROMPTS].orEmpty()

    /** The updates the last notification was about. */
    suspend fun updatesTold(): Set<String> = context.dataStore.data.first()[PrefKeys.UPDATES_TOLD].orEmpty()

    suspend fun setUpdatesTold(updates: Set<String>) {
        context.dataStore.edit { it[PrefKeys.UPDATES_TOLD] = updates }
    }

    /** Package to the day a search last found no project for it. */
    suspend fun radarSearched(): Map<String, String> =
        decodeSatisfiedMap(context.dataStore.data.first()[PrefKeys.RADAR_SEARCHED].orEmpty())

    suspend fun markRadarSearched(packages: Set<String>, day: Long) =
        editMap(PrefKeys.RADAR_SEARCHED) { map -> packages.forEach { map[it] = day.toString() } }

    /** The apps the store put into Radar by itself, and those someone took out of it. */
    suspend fun radarOffered(): Set<String> = context.dataStore.data.first()[PrefKeys.RADAR_OFFERED].orEmpty()

    suspend fun markRadarOffered(packages: Set<String>) {
        context.dataStore.edit { it[PrefKeys.RADAR_OFFERED] = it[PrefKeys.RADAR_OFFERED].orEmpty() + packages }
    }

    /** Package to the project its file came from. The key was checked, and an update cannot change it. */
    suspend fun sideloadedPages(): Map<String, String> =
        decodeSatisfiedMap(context.dataStore.data.first()[PrefKeys.SIDELOADED_PAGES].orEmpty())

    suspend fun rememberSideloadedPage(packageName: String, url: String) = editMap(PrefKeys.SIDELOADED_PAGES) { it[packageName] = url }

    suspend fun votedPollIds(): Set<String> = context.dataStore.data.first()[PrefKeys.VOTED_POLLS].orEmpty()

    suspend fun markPollVoted(promptId: String) {
        context.dataStore.edit { it[PrefKeys.VOTED_POLLS] = it[PrefKeys.VOTED_POLLS].orEmpty() + promptId }
    }

    suspend fun markPromptHandled(promptId: String) {
        context.dataStore.edit { it[PrefKeys.HANDLED_PROMPTS] = it[PrefKeys.HANDLED_PROMPTS].orEmpty() + promptId }
    }

    val tutorialSeenFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[PrefKeys.TUTORIAL_SEEN] ?: false
    }

    /** True once after an update that has a guide to its new things. New people get the full guide instead. */
    suspend fun takeNewGuide(): Boolean {
        var show = false
        context.dataStore.edit {
            show = (it[PrefKeys.GUIDE_SEEN] ?: 0) < NEW_GUIDE && it[PrefKeys.ONBOARDED_SETUP] == true
            it[PrefKeys.GUIDE_SEEN] = NEW_GUIDE
        }
        return show
    }

    /** True the first few times, until someone has swiped the savings card away and so knows that it moves. */
    suspend fun takeSwipeHint(): Boolean {
        var show = false
        context.dataStore.edit {
            val shown = it[PrefKeys.SWIPE_HINTS] ?: 0
            show = shown < SWIPE_HINTS
            if (show) it[PrefKeys.SWIPE_HINTS] = shown + 1
        }
        return show
    }

    suspend fun endSwipeHints() {
        context.dataStore.edit { it[PrefKeys.SWIPE_HINTS] = SWIPE_HINTS }
    }

    suspend fun markTutorialSeen() {
        context.dataStore.edit { it[PrefKeys.TUTORIAL_SEEN] = true }
    }

    val satisfiedUpdatesFlow: Flow<Map<String, String>> = context.dataStore.data.map { prefs ->
        decodeSatisfiedMap(prefs[PrefKeys.SATISFIED_UPDATES_JSON].orEmpty())
    }

    suspend fun getSatisfiedUpdates(): Map<String, String> =
        decodeSatisfiedMap(context.dataStore.data.map { it[PrefKeys.SATISFIED_UPDATES_JSON].orEmpty() }.first())

    suspend fun markUpdateSatisfied(packageName: String, versionTag: String) {
        if (packageName.isBlank() || versionTag.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = decodeSatisfiedMap(prefs[PrefKeys.SATISFIED_UPDATES_JSON].orEmpty()).toMutableMap()
            current[packageName] = versionTag
            prefs[PrefKeys.SATISFIED_UPDATES_JSON] = encodeSatisfiedMap(current)
        }
    }

    val useRootFlow: Flow<Boolean> = context.dataStore.data.map { it[PrefKeys.USE_ROOT] ?: false }

    suspend fun setUseRoot(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.USE_ROOT] = enabled }
    }

    /** Off unless switched on: most people should never see patch makers' names. */
    val choosePatchesFlow: Flow<Boolean> = context.dataStore.data.map { it[PrefKeys.CHOOSE_PATCHES] ?: false }

    suspend fun setChoosePatches(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.CHOOSE_PATCHES] = enabled }
    }

    val wifiQueueFlow: Flow<String> = context.dataStore.data.map { it[PrefKeys.WIFI_QUEUE].orEmpty() }.distinctUntilChanged()

    suspend fun editWifiQueue(change: (String) -> String) {
        context.dataStore.edit { it[PrefKeys.WIFI_QUEUE] = change(it[PrefKeys.WIFI_QUEUE].orEmpty()) }
    }

    /** App id to the maker whose patched build the person picked. */
    val chosenBuildsFlow: Flow<Map<String, String>> =
        context.dataStore.data.map { decodeSatisfiedMap(it[PrefKeys.CHOSEN_BUILDS].orEmpty()) }.distinctUntilChanged()

    suspend fun chooseBuild(appId: String, key: String) = editMap(PrefKeys.CHOSEN_BUILDS) { it[appId] = key }

    /** Package to the version that was skipped, or [EVERY_VERSION] when the person wants no updates for it. */
    suspend fun getHeldUpdates(): Map<String, String> =
        decodeSatisfiedMap(context.dataStore.data.first()[PrefKeys.HELD_UPDATES].orEmpty())

    suspend fun holdUpdate(packageName: String, version: String) = editMap(PrefKeys.HELD_UPDATES) { it[packageName] = version }

    suspend fun releaseUpdate(packageName: String) = editMap(PrefKeys.HELD_UPDATES) { it.remove(packageName) }

    /** Package to the id of the store app its updates come from, for apps the store has several builds of. */
    suspend fun updateSources(): Map<String, String> =
        decodeSatisfiedMap(context.dataStore.data.first()[PrefKeys.UPDATE_SOURCES].orEmpty())

    suspend fun setUpdateSource(packageName: String, appId: String) = editMap(PrefKeys.UPDATE_SOURCES) { it[packageName] = appId }

    private suspend fun editMap(key: Preferences.Key<String>, change: (MutableMap<String, String>) -> Unit) {
        context.dataStore.edit { prefs ->
            prefs[key] = encodeSatisfiedMap(decodeSatisfiedMap(prefs[key].orEmpty()).toMutableMap().also(change))
        }
    }

    private fun decodeSatisfiedMap(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.lineSequence()
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx <= 0) null else line.substring(0, idx) to line.substring(idx + 1)
            }
            .toMap()
    }

    private fun encodeSatisfiedMap(map: Map<String, String>): String =
        map.entries.joinToString("\n") { (k, v) -> "${k.replace('\n', ' ')}=${v.replace('\n', ' ')}" }
}

@Entity(tableName = "cached_apps")
data class CachedAppEntity(
    @PrimaryKey val id: String,
    val name: String,
    val packageName: String,
    val author: String,
    val description: String,
    val iconUrl: String,
    val category: String,
    val version: String,
    val size: String,
    val repo: String,
    val downloadUrl: String,
    @ColumnInfo(name = "releaseKeyword") val fileMatch: String,
    val cartridgeName: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "plan_items")
data class PlanItemEntity(
    @PrimaryKey val appId: String,
    val completed: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val appId: String,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "cartridges")
data class CartridgeEntity(
    @PrimaryKey val url: String,
    val title: String,
    val enabled: Boolean = true,
    val appCount: Int = 0,
    val lastSyncedAt: Long = 0L,
)

@Entity(tableName = "radar_repos")
data class RadarRepoEntity(
    @PrimaryKey val id: String,
    val name: String,
    val author: String,
    val repoUrl: String,
    val sourceKind: String = "GITHUB",
    val packageName: String = "",
    val latestVersion: String = "Latest",
    val sizeLabel: String = "",
    val downloadUrl: String = "",
    val iconUrl: String = "",
    val description: String = "",
    val includePreReleases: Boolean = false,
    val releaseDate: String = "",
    val notes: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val lastCheckedAt: Long = 0L,
    /** Part of a file's name, for projects that release several apps. */
    @ColumnInfo(defaultValue = "") val assetFilter: String = "",
)

@Dao
interface HandsetDao {
    @Query("SELECT * FROM cached_apps")
    fun observeCachedApps(): Flow<List<CachedAppEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertApps(items: List<CachedAppEntity>)

    @Query("DELETE FROM cached_apps WHERE cartridgeName IS NULL")
    suspend fun clearPrimaryCatalogApps()

    @Transaction
    suspend fun replacePrimaryCatalog(items: List<CachedAppEntity>) {
        clearPrimaryCatalogApps()
        upsertApps(items)
    }

    @Query("DELETE FROM cached_apps WHERE cartridgeName = :cartridge")
    suspend fun clearCartridgeApps(cartridge: String)

    @Query("SELECT * FROM plan_items ORDER BY addedAt ASC")
    fun observePlan(): Flow<List<PlanItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlanItem(item: PlanItemEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlanItems(items: List<PlanItemEntity>)

    @Query("UPDATE plan_items SET completed = :completed WHERE appId = :appId")
    suspend fun setPlanCompleted(appId: String, completed: Boolean)

    @Query("DELETE FROM plan_items WHERE appId = :appId")
    suspend fun removePlanItem(appId: String)

    @Query("DELETE FROM plan_items")
    suspend fun clearPlan()

    @Query("SELECT * FROM bookmarks ORDER BY addedAt DESC")
    fun observeBookmarks(): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addBookmark(item: BookmarkEntity)

    @Query("SELECT appId FROM plan_items UNION SELECT appId FROM bookmarks")
    suspend fun savedIds(): List<String>

    @Query("UPDATE OR IGNORE plan_items SET appId = :new WHERE appId = :old")
    suspend fun renamePlanItem(old: String, new: String)

    @Query("UPDATE OR IGNORE bookmarks SET appId = :new WHERE appId = :old")
    suspend fun renameBookmark(old: String, new: String)

    /** Whatever is still under the old id was already saved under the new one. */
    @Transaction
    suspend fun moveSavedId(old: String, new: String) {
        renamePlanItem(old, new)
        renameBookmark(old, new)
        removePlanItem(old)
        removeBookmark(old)
    }

    @Query("DELETE FROM bookmarks WHERE appId = :appId")
    suspend fun removeBookmark(appId: String)

    @Query("SELECT * FROM cartridges")
    fun observeCartridges(): Flow<List<CartridgeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCartridge(cartridge: CartridgeEntity)

    @Query("DELETE FROM cartridges WHERE url = :url")
    suspend fun deleteCartridge(url: String)

    @Query("SELECT * FROM radar_repos ORDER BY addedAt DESC")
    fun observeRadarRepos(): Flow<List<RadarRepoEntity>>

    @Query("SELECT * FROM radar_repos ORDER BY addedAt DESC")
    suspend fun getRadarRepos(): List<RadarRepoEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRadarRepo(repo: RadarRepoEntity)

    @Query("DELETE FROM radar_repos WHERE id = :id")
    suspend fun deleteRadarRepo(id: String)
}

@Database(
    entities = [
        CachedAppEntity::class,
        PlanItemEntity::class,
        BookmarkEntity::class,
        CartridgeEntity::class,
        RadarRepoEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class HandsetDatabase : RoomDatabase() {
    abstract fun dao(): HandsetDao

    companion object {
        @Volatile private var instance: HandsetDatabase? = null

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) =
                db.execSQL("ALTER TABLE `radar_repos` ADD COLUMN `assetFilter` TEXT NOT NULL DEFAULT ''")
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `radar_repos` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `name` TEXT NOT NULL,
                        `author` TEXT NOT NULL,
                        `repoUrl` TEXT NOT NULL,
                        `sourceKind` TEXT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `latestVersion` TEXT NOT NULL,
                        `sizeLabel` TEXT NOT NULL,
                        `downloadUrl` TEXT NOT NULL,
                        `iconUrl` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `includePreReleases` INTEGER NOT NULL,
                        `releaseDate` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        `lastCheckedAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                val cursor = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='orbit_repos'")
                val hasLegacy = cursor.use { it.moveToFirst() }
                if (hasLegacy) {
                    db.execSQL(
                        """
                        INSERT OR IGNORE INTO `radar_repos`
                        SELECT
                            CASE WHEN `id` LIKE 'orbit:%' THEN 'radar:' || substr(`id`, 7) ELSE `id` END,
                            `name`, `author`, `repoUrl`, `sourceKind`, `packageName`,
                            `latestVersion`, `sizeLabel`, `downloadUrl`, `iconUrl`, `description`,
                            `includePreReleases`, `releaseDate`, `notes`, `addedAt`, `lastCheckedAt`
                        FROM `orbit_repos`
                        """.trimIndent(),
                    )
                    db.execSQL("DROP TABLE IF EXISTS `orbit_repos`")
                }
            }
        }

        fun get(context: Context): HandsetDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    HandsetDatabase::class.java,
                    "handset_store.db",
                ).addMigrations(MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { instance = it }
            }
    }
}
