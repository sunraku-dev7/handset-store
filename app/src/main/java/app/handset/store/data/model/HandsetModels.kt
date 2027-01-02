package app.handset.store.data.model

import android.os.Build
import androidx.compose.runtime.Immutable
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

/**
 * Rendering mode for Handset Store surfaces & chrome.
 * LIQUID_GLASS is the default translucent backdrop/haze look; NORMAL and MATERIAL
 * bypass expensive blur/refraction passes for smooth 60/120fps on mid-range SoCs.
 */
enum class AppThemeStyle(val id: String) {
    LIQUID_GLASS("liquid_glass"),
    FROSTED("frosted"),
    OPAQUE("opaque"),
    MATERIAL("material"),
    ;

    val isGlass: Boolean get() = this != MATERIAL

    /** Blurs what is behind the bars. */
    val usesGlassBlur: Boolean get() = this == LIQUID_GLASS || this == FROSTED

    /** Bends what is behind the glass, the costliest effect. */
    val usesLens: Boolean get() = this == LIQUID_GLASS

    companion object {
        fun fromId(id: String?): AppThemeStyle =
            entries.firstOrNull { it.id == id } ?: LIQUID_GLASS
    }
}

/** Light or dark, or whatever the phone is set to. */
enum class AppAppearance(val id: String, val label: String) {
    SYSTEM("system", "Auto"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    ;

    companion object {
        fun fromId(id: String?): AppAppearance = entries.firstOrNull { it.id == id } ?: DARK
    }
}

/**
 * Preferred APK ABI variant when resolving GitHub/GitLab/Codeberg/F-Droid releases.
 */
enum class AbiChoice(
    val id: String,
    val label: String,
    val shortLabel: String,
) {
    AUTO("auto", "Auto (Best for device)", "Auto"),
    ARM64("arm64-v8a", "v8a · arm64-v8a (64-bit)", "v8a"),
    ARMV7("armeabi-v7a", "v7 · armeabi-v7a (32-bit)", "v7"),
    UNIVERSAL("universal", "Universal (All CPUs)", "Universal"),
    X86_64("x86_64", "x86_64 (PC / Emulator)", "x86_64"),
    ;

    companion object {
        fun fromId(id: String?): AbiChoice =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: AUTO

        fun recommendedForDevice(supportedAbis: List<String> = Build.SUPPORTED_ABIS?.toList().orEmpty()): AbiChoice {
            val lower = supportedAbis.map { it.lowercase() }
            return when {
                lower.any { "arm64" in it || "v8a" in it } -> ARM64
                lower.any { "x86_64" in it } -> X86_64
                lower.any { "armeabi" in it || "v7a" in it } -> ARMV7
                else -> UNIVERSAL
            }
        }
    }
}

/**
 * App Store browse categories shown on the Home tab.
 */
enum class StoreCategory(
    val id: String,
    val label: String,
) {
    UTILITY("utility", "Utility"),
    MEDIA("media", "Media"),
    PRODUCTIVITY("productivity", "Productivity"),
    MUSIC("music", "Music"),
    CUSTOMIZATION("customization", "Customization"),
    PRIVACY("privacy", "Privacy"),
    SOCIAL("social", "Social"),
    READING("reading", "Reading"),
    DEVELOPMENT("development", "Development"),
    ANIME("anime", "Anime"),
    MANGA("manga", "Manga"),
    HEALTH("health", "Health"),
    EDUCATION("education", "Education"),
    BROWSERS("browsers", "Browsers");

    companion object {
        fun fromId(id: String): StoreCategory =
            entries.firstOrNull { it.id == id } ?: UTILITY

        fun mapCategory(rawCategory: String, name: String = "", desc: String = ""): StoreCategory {
            val cat = rawCategory.trim().lowercase()
            if (cat == "manga" || (cat == "reading" && (name.contains("manga", true) || desc.contains("manga", true)))) {
                return MANGA
            }
            return when (cat) {
                "utility", "utilities" -> UTILITY
                "media", "streaming", "tv" -> MEDIA
                "productivity" -> PRODUCTIVITY
                "music" -> MUSIC
                "customization" -> CUSTOMIZATION
                "privacy" -> PRIVACY
                "social" -> SOCIAL
                "reading" -> READING
                "development" -> DEVELOPMENT
                "anime" -> ANIME
                "health" -> HEALTH
                "education", "educational" -> EDUCATION
                "browsers" -> BROWSERS
                else -> UTILITY
            }
        }
    }
}

/**
 * Outcome-first categories shown strictly on the Upgrade tab.
 */
enum class UpgradeCategory(
    val id: String,
    val label: String,
    val subtitle: String,
) {
    DEGOOGLE("degoogle", "DeGoogle", "Open alternatives to default Google apps"),
    SUBSCRIPTIONS_MEDIA("subscriptions_media", "Cancel Subscriptions", "Ad-free media and music without monthly fees"),
    PRIVACY("privacy", "Privacy", "Fewer trackers, vaults, and spam filters"),
    OPEN_SOURCE("open_source", "Open Source", "Open stores, patch tools, and updaters"),
    CUSTOMIZATION("customization", "Customization", "Clean launchers, icons, and widgets"),
    UTILITIES("utilities", "Utilities", "File managers, galleries, notes, and local tools");

    companion object {
        fun fromId(id: String): UpgradeCategory =
            entries.firstOrNull { it.id == id } ?: UTILITIES

        fun fromStoreCategory(store: StoreCategory): UpgradeCategory = when (store) {
            StoreCategory.BROWSERS -> DEGOOGLE
            StoreCategory.MEDIA, StoreCategory.MUSIC, StoreCategory.ANIME, StoreCategory.MANGA -> SUBSCRIPTIONS_MEDIA
            StoreCategory.PRIVACY -> PRIVACY
            StoreCategory.DEVELOPMENT -> OPEN_SOURCE
            StoreCategory.CUSTOMIZATION -> CUSTOMIZATION
            else -> UTILITIES
        }
    }
}

enum class EffortLevel(val id: String, val badge: String, val dots: String) {
    TWO_MIN_SWAP("2_MIN_SWAP", "2-MIN SWAP", "●○○"),
    NEEDS_SIDELOAD("NEEDS_SIDELOAD", "SIDELOAD", "●●○"),
    POWER_USER("POWER_USER", "POWER USER", "●●●");

    companion object {
        fun fromId(id: String): EffortLevel =
            entries.firstOrNull { it.id == id } ?: NEEDS_SIDELOAD
    }
}

enum class TrustTier {
    VERIFIED_SOURCE,
    UNOFFICIAL,
    EXTERNAL_CARTRIDGE,
}

// Catalog models

@Immutable
@Serializable
data class AppTierDetail(
    val description: String = "",
    val screenshots: List<String> = emptyList(),
    val officialSite: String = "",
)

/** One APK of a release. The url is left out when it sits next to the catalog's own link. */
@Serializable
data class ReleaseFile(val name: String, val bytes: Long = 0L, val url: String = "")

/** One maker's patched build of an app. */
@Immutable
@Serializable
data class PatchChoice(
    val key: String,
    val by: String,
    val apk: String,
    val version: String = "",
    val bytes: Long = 0L,
    @SerialName("package") val packageName: String = "",
    /** The MicroG package this build signs in through. */
    val needs: String = "",
    val patches: List<String> = emptyList(),
    /** How many patches there are beyond the ones named. */
    val more: Int = 0,
)

/** One app in the catalog. The second names are the plain ones cartridges written for 2.0.3 and older use. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class CatalogAppRecord(
    val id: String = "",
    val name: String = "",
    @SerialName("about") @JsonNames("description") val description: String = "",
    val icon: String = "",
    val version: String = "Latest",
    @SerialName("apk") @JsonNames("downloadUrl") val downloadUrl: String = "#",
    /** Every APK of the release, when there is more than one. */
    val files: List<ReleaseFile> = emptyList(),
    /** Every maker's build of a patched app, ours first. Empty when there is only one. */
    val choices: List<PatchChoice> = emptyList(),
    /** The release page that says what changed, when it is not the project's own. */
    val notes: String = "",
    val needs: String = "",
    val stars: Int = 0,
    @SerialName("page") @JsonNames("repoUrl", "officialSite") val officialSite: String = "",
    /** "github", "gitlab" or "codeberg" when [repo] is set. */
    val host: String = "",
    val repo: String = "",
    /** Picks the right file when one release holds several. */
    @SerialName("match") val fileMatch: String = "",
    @SerialName("package") @JsonNames("packageName") val packageName: String = "",
    val category: String = "Utility",
    val size: String = "Varies",
    val author: String = "",
    @SerialName("shots") @JsonNames("screenshots") val screenshots: List<String> = emptyList(),
    @SerialName("added") val addedAt: String = "",
    @SerialName("updated") val updatedAt: String = "",
)

// Overlay and local asset models

/** Tracker SDK count from a published Exodus Privacy report, keyed by package name in trackers.json. */
@Serializable
data class TrackerReport(
    val count: Int,
    val version: String,
    val source: String,
)

@Serializable
data class HandsetOverlay(
    val appId: String,
    val packageName: String,
    val shortCode: String,
    val handsetCategory: String,
    val upgradeCategory: String = "",
    val replaces: List<String> = emptyList(),
    val replacesLabel: String = "",
    val effort: String = "NEEDS_SIDELOAD",
    val tradeoffGain: String = "",
    val tradeoffLoss: String = "",
    val trustTier: String = "VERIFIED_SOURCE",
    val signingFingerprint: String = "",
    val fallbackName: String = "",
    val fallbackAuthor: String = "",
    val fallbackSummary: String = "",
    val fallbackRepo: String = "",
    val fallbackUrl: String = "",
    val license: String = "FOSS",
    val permissionsNote: String = "",
)

@Serializable
data class CurrencyPrice(
    val monthly: Double = 0.0,
    val annual: Double? = null,
    val oneTime: Boolean = false,
    val planBasis: String,
)

@Immutable
@Serializable
data class PriceEntry(
    val serviceLabel: String,
    /** Package of the app that sells it. */
    val app: String = "",
    val lastVerifiedDate: String,
    val currencies: Map<String, CurrencyPrice> = emptyMap(),
    /** Catalog ids checked by hand to give what this plan sells. No other app may claim its price. */
    val saves: List<String> = emptyList(),
)

@Immutable
@Serializable
data class StarterCollection(
    val id: String,
    val title: String,
    val subtitle: String,
    val duration: String,
    val accentHex: String,
    val appIds: List<String>,
)

@Serializable
data class CartridgeFeed(
    val name: String = "Custom Cartridge",
    val apps: List<CatalogAppRecord> = emptyList(),
)

// App model

@Immutable
data class HandsetAppItem(
    val id: String,
    val name: String,
    val packageName: String,
    val author: String,
    val summary: String,
    val iconUrl: String,
    val category: StoreCategory,
    val upgradeCategory: UpgradeCategory,
    val version: String,
    val sizeLabel: String,
    val repoSlug: String,
    val downloadUrl: String,
    val fileMatch: String,
    val screenshots: List<String>,
    val replaces: List<String>,
    val replacesLabel: String,
    val effort: EffortLevel,
    val tradeoffGain: String,
    val tradeoffLoss: String,
    val trustTier: TrustTier,
    val signingFingerprint: String,
    val savingsKey: String?,
    val shortCode: String,
    val license: String,
    val permissionsNote: String,
    val cartridgeName: String? = null,
    val isCurated: Boolean = false,
    val isRecommended: Boolean = false,
    /** yyyy-MM-dd from the catalog, or empty. */
    val addedAt: String = "",
    val updatedAt: String = "",
    /** Upvotes from accounts, as of the last catalog build. */
    val votes: Int = 0,
    /** GitHub stars, rounded. 0 when unknown. */
    val stars: Int = 0,
    val notesUrl: String = "",
    val patchChoices: List<PatchChoice> = emptyList(),
    /** The maker whose build this is, when there are several. */
    val patchKey: String = "",
    /** A package that has to be installed too, such as the MicroG this build signs in through. */
    val needs: String = "",
    /** The project's page as the catalog names it. */
    val page: String = "",
    /** Found when the app was accepted. Apps that came with the store are in platforms.json instead. */
    val onTv: Boolean = false,
    val onPc: List<String> = emptyList(),
) {
    /** Followed from Google Play by this person. It is in their Radar and nowhere else in the store. */
    val isFromPlay: Boolean get() = id.startsWith("radar:play:")

    /** Where the project lives, or empty. A name alone does not say which site it is on. */
    val projectUrl: String
        get() = when {
            isFromPlay -> downloadUrl
            repoSlug.isBlank() -> ""
            page.startsWith("https://") && page.trimEnd('/').endsWith("/$repoSlug", ignoreCase = true) -> page
            downloadUrl.startsWith("https://codeberg.org/", true) -> "https://codeberg.org/$repoSlug"
            downloadUrl.startsWith("https://gitlab.com/", true) -> "https://gitlab.com/$repoSlug"
            else -> "https://github.com/$repoSlug"
        }

    val searchBlob: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        "$name $author $summary $packageName $replacesLabel ${SearchMatcher.semanticTagsFor(this)}".lowercase()
    }
}

@Immutable
data class ResolvedReleaseAsset(
    val versionTag: String,
    val assetName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val abiMatch: String,
    val hostLabel: String,
    val fallbackDownloadUrl: String = "",
    /** Picked from the older releases, so a failed download must not be swapped for the newest. */
    val older: Boolean = false,
    /** All the files, for an app that comes in several. */
    val parts: List<ApkPart> = emptyList(),
)

@Immutable
data class ApkPart(val name: String, val url: String, val sizeBytes: Long, val sha256: String)

@Immutable
data class SelfUpdateReleaseInfo(
    val versionTag: String,
    val releaseNotes: String,
    val asset: ResolvedReleaseAsset,
)

@Immutable
data class SelfUpdatePrompt(
    val installedVersion: String,
    val latestVersion: String,
    val releaseNotes: String,
    val app: HandsetAppItem,
)

@Serializable
data class FeedbackPromptConfig(
    val id: String = "v1",
    val enabled: Boolean = true,
    val minLaunches: Int = 3,
    val title: String = "Quick feedback",
    val question: String = "What can we improve?",
    val endpointUrl: String = "",
    val anonKey: String = "",
)

@Immutable
data class FeedbackPromptState(
    val config: FeedbackPromptConfig,
    val submitting: Boolean = false,
    val error: String? = null,
    val isManual: Boolean = false,
    /** Opened from the hall of credits, so it asks about the app itself and for a name. */
    val join: Boolean = false,
)

/**
 * Single source of truth for which catalog entries belong to the Morphe & patched-APK ecosystem,
 * ensuring Store's Morphe filter and the dedicated Morphe tab show the exact same apps and counts.
 */
object MorpheCatalog {
    val CORE_COMPANION_IDS: Set<String> = setOf("microg-re", "morphe")

    fun isBlockedBuild(id: String, name: String): Boolean =
        id == "upm" ||
            id.startsWith("morphe_asset:") ||
            id.contains("disney", ignoreCase = true) ||
            name.contains("disney", ignoreCase = true)

    fun matchesMorpheNaming(id: String, name: String, repoSlug: String = ""): Boolean =
        id.endsWith("-rvb") ||
            id.contains("-morphe", ignoreCase = true) ||
            id.contains("-piko", ignoreCase = true) ||
            id.contains("-revanced", ignoreCase = true) ||
            name.contains("Morphe", ignoreCase = true) ||
            name.contains("Piko", ignoreCase = true) ||
            name.contains("Patch", ignoreCase = true) ||
            name.contains("Revance", ignoreCase = true) ||
            repoSlug.equals("nullcpy/rvb", ignoreCase = true)

    fun isRunnableReleaseBuild(app: HandsetAppItem): Boolean =
        app.id !in CORE_COMPANION_IDS &&
            !isBlockedBuild(app.id, app.name) &&
            app.downloadUrl.startsWith("http", ignoreCase = true) &&
            matchesMorpheNaming(app.id, app.name, app.repoSlug)

    fun isStoreMorpheFilterMatch(app: HandsetAppItem): Boolean =
        app.id in CORE_COMPANION_IDS || isRunnableReleaseBuild(app)
}

/**
 * What is installed. A patched app often keeps the name of the app it was made from, so [originals] are the packages
 * whose copy is still the one its maker released. Those do not count as the patched app.
 */
data class OnPhone(val packages: Set<String> = emptySet(), val originals: Set<String> = emptySet()) {
    fun hasOriginalOf(app: HandsetAppItem): Boolean = app.trustTier == TrustTier.UNOFFICIAL && app.packageName in originals

    operator fun contains(app: HandsetAppItem): Boolean = app.packageName in packages && !hasOriginalOf(app)
}
