package app.handset.store.data.repo

import app.handset.store.data.model.MorpheCatalog
import app.handset.store.engine.DeviceScannerEngine
import app.handset.store.data.model.CurrencyCatalog
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.PriceEntry
import app.handset.store.data.model.TrustTier
import app.handset.store.data.model.UpgradeCategory
import app.handset.store.engine.DeviceScanReport
import java.text.NumberFormat
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToLong

enum class ReceiptLineType { MONEY, PRIVACY, BLOAT }

// What most people watch and listen to comes first. Few people give up a chat assistant, so those come last.
private val WATCH_AND_LISTEN = listOf(
    "netflix", "youtube", "spotify", "yt_music", "prime_video", "hotstar", "sonyliv", "crunchyroll",
    "apple_music", "soundcloud", "pandora", "audible", "pocket_casts",
)
private val ASSISTANTS = setOf("chatgpt", "claude", "gemini")

/** Few people would give one of these up, so they are left out where there is room for only a few. */
internal fun isAssistant(plan: String?): Boolean = plan in ASSISTANTS

/** Where a paid plan goes in a list: lower comes first. [plan] is its key in prices.json. */
internal fun planOrder(plan: String?): Int = when (plan) {
    in WATCH_AND_LISTEN -> WATCH_AND_LISTEN.indexOf(plan)
    in ASSISTANTS -> WATCH_AND_LISTEN.size + 1
    else -> WATCH_AND_LISTEN.size
}

data class ReceiptOption(
    val appId: String,
    val label: String,
    /** Does only some of what the original does. */
    val partly: Boolean = false,
    /** Gives what the paid plan sells. */
    val saves: Boolean = false,
    /** A patched copy of the original itself. */
    val same: Boolean = false,
    val app: HandsetAppItem,
)

data class SavingsQuote(
    val amount: Double,
    val planBasis: String,
    val isOneTime: Boolean = false,
    /** The plan this is the price of. */
    val service: String = "",
)

data class ReceiptLine(
    val triggerKey: String,
    val appId: String,
    val fromLabel: String,
    val toLabel: String,
    val type: ReceiptLineType,
    val payoffText: String,
    val basisText: String?,
    val priceKey: String?,
    val yearlySavings: Double?,
    val effortTag: String,
    val isUnofficial: Boolean,
    val isOneTime: Boolean = false,
    val excludedByUser: Boolean = false,
    val app: HandsetAppItem,
    val options: List<ReceiptOption> = emptyList(),
    val trackersAvoided: Int = 0,
    /** Package the tracker count was read from, so two lines replacing one app count it once. */
    val trackerSource: String? = null,
    /** The paid plan this line is about, whether or not the chosen app replaces it. */
    val plan: String? = null,
    /** The app on the phone, as package and as people write it. */
    val original: String = "",
    val name: String = "",
) {
    val displayToLabel: String
        get() = if (isUnofficial && !toLabel.endsWith("*")) "$toLabel*" else toLabel
}

data class ReceiptResult(
    val lines: List<ReceiptLine>,
    val totalSavedYearly: Double,
    val currency: String,
    val hasUnofficial: Boolean,
    val includeUnofficialInTotal: Boolean,
    val diagnosis: String,
    val detectedBrand: String?,
    val detectedBrowserLabel: String? = null,
    val totalTrackersAvoided: Int = 0,
    val detectedSafeBloatCount: Int = 0,
    val alreadyUpgradedCount: Int = 0,
) {
    val activeLines: List<ReceiptLine>
        get() = lines.filterNot { it.excludedByUser }

    val hasOneTimeSavings: Boolean
        get() = activeLines.any {
            it.isOneTime && (it.yearlySavings ?: 0.0) > 0.0 && (includeUnofficialInTotal || !it.isUnofficial)
        }
}

data class QuizInput(
    val selectedApps: Set<String> = emptySet(),
    val browser: String? = null,
    val brand: String? = null,
)

object ReceiptEngine {
    const val COUNTED_ONCE = "COUNTED ONCE"

    fun isPriceFresh(lastVerifiedDate: String, today: LocalDate = LocalDate.now()): Boolean {
        return runCatching {
            val verified = LocalDate.parse(lastVerifiedDate)
            ChronoUnit.DAYS.between(verified, today) <= 90L
        }.getOrDefault(false)
    }

    fun computeSavingsDetail(price: PriceEntry?, currency: String): SavingsQuote? {
        if (price == null || !isPriceFresh(price.lastVerifiedDate)) return null
        val exact = price.currencies[currency]
        if (exact != null) {
            val yearly = exact.annual ?: (exact.monthly * 12.0)
            return SavingsQuote(amount = yearly, planBasis = exact.planBasis, isOneTime = exact.oneTime, service = price.serviceLabel)
        }
        val (fallbackCode, fallback) = price.currencies["USD"]?.let { "USD" to it }
            ?: price.currencies.entries.firstOrNull()?.let { it.key to it.value }
            ?: return null
        val fallbackYearly = fallback.annual ?: (fallback.monthly * 12.0)
        val usdYearly = if (fallbackCode == "USD") fallbackYearly else CurrencyCatalog.convertToUsd(fallbackYearly, fallbackCode)
        val converted = CurrencyCatalog.convertFromUsd(usdYearly, currency)
        return SavingsQuote(
            amount = converted,
            planBasis = "${fallback.planBasis} (~converted to $currency)",
            isOneTime = fallback.oneTime,
            service = price.serviceLabel,
        )
    }

    /** YouTube Premium includes music, and nobody pays for two music services, so these count as one. */
    private val MUSIC = setOf("youtube", "yt_music", "spotify", "apple_music")

    /** Of [items] about the same paid plan only the dearest, so that no total holds one plan twice. */
    fun <T> countedOnce(items: List<T>, plan: (T) -> String?, amount: (T) -> Double): List<T> =
        items.filter { amount(it) > 0.0 }.groupBy { item -> plan(item)?.let { if (it in MUSIC) "music" else it } }
            .flatMap { (key, same) -> if (key == null) same else listOf(same.maxBy(amount)) }

    private fun countedLines(receipt: ReceiptResult): List<ReceiptLine> =
        countedOnce(
            receipt.activeLines.filter { receipt.includeUnofficialInTotal || !it.isUnofficial }, { it.priceKey },
        ) { it.yearlySavings ?: 0.0 }

    private fun unpriced(app: HandsetAppItem) = if (app.trustTier == TrustTier.UNOFFICIAL) "PATCHED COPY" else "FREE · OPEN SOURCE"

    fun formatSavingsBadge(amount: Double, currency: String, isOneTime: Boolean): String {
        val money = formatMoney(amount, currency)
        return if (isOneTime) "SAVE $money (ONCE)" else "SAVE $money/YR"
    }

    fun formatSavingsInline(amount: Double, currency: String, isOneTime: Boolean): String {
        val money = formatMoney(amount, currency)
        return if (isOneTime) "Save $money (once)" else "Save $money/yr"
    }

    fun formatMoney(amount: Double, currency: String): String =
        CurrencyCatalog.format(amount, currency)

    /** Installed packages whose trackers a line would leave behind. */
    fun originalPackages(line: ReceiptLine): List<String> =
        line.original.ifEmpty { DeviceScannerEngine.ORIGINAL_PACKAGES[line.triggerKey] }?.let(::listOf) ?: originalPackages(line.app)

    fun originalPackages(app: HandsetAppItem): List<String> =
        app.replaces.filter { it != app.packageName }.ifEmpty {
            // A patched build keeps the original's package name.
            if (MorpheCatalog.isRunnableReleaseBuild(app)) listOf(app.packageName) else emptyList()
        }

    /** Fills in tracker counts from [counts], published numbers keyed by the original's package name. */
    fun withTrackerCounts(receipt: ReceiptResult, counts: Map<String, Int>): ReceiptResult {
        val lines = receipt.lines.map { line ->
            val source = originalPackages(line).firstOrNull { it in counts }
            line.copy(trackersAvoided = counts[source] ?: 0, trackerSource = source)
        }
        return recalculateTotals(receipt.copy(lines = lines))
    }

    fun recalculateTotals(receipt: ReceiptResult): ReceiptResult {
        val counted = countedLines(receipt)
        val total = counted.sumOf { it.yearlySavings ?: 0.0 }
        val lines = receipt.lines.map { line ->
            val amount = line.yearlySavings ?: return@map line
            // A line that adds nothing to the total says so.
            val twice = !line.excludedByUser && (receipt.includeUnofficialInTotal || !line.isUnofficial) && counted.none { it.triggerKey == line.triggerKey }
            line.copy(payoffText = if (twice) COUNTED_ONCE else formatSavingsBadge(amount, receipt.currency, line.isOneTime))
        }
        val trackers = receipt.lines.filter { !it.excludedByUser && it.trackerSource != null }
            .distinctBy { it.trackerSource }
            .sumOf { it.trackersAvoided }
        val hasUnofficial = receipt.lines.any { !it.excludedByUser && it.isUnofficial }
        return receipt.copy(
            lines = lines,
            totalSavedYearly = total,
            totalTrackersAvoided = trackers,
            hasUnofficial = hasUnofficial,
        )
    }

    fun toggleLineExclusion(receipt: ReceiptResult, triggerKey: String): ReceiptResult {
        val updated = receipt.lines.map { line ->
            if (line.triggerKey == triggerKey || line.appId == triggerKey) {
                line.copy(excludedByUser = !line.excludedByUser)
            } else line
        }
        return recalculateTotals(receipt.copy(lines = updated))
    }

    fun selectLineAlternative(
        receipt: ReceiptResult,
        triggerKey: String,
        chosenAppId: String,
        prices: Map<String, PriceEntry>,
        unexclude: Boolean = false,
    ): ReceiptResult {
        val updated = receipt.lines.map { line ->
            if (line.triggerKey != triggerKey) line
            else {
                val opt = line.options.firstOrNull { it.appId == chosenAppId } ?: return@map line
                val chosen = opt.app
                val priced = if (line.type == ReceiptLineType.MONEY) {
                    repriced(line, chosen, prices, receipt.currency)
                } else {
                    line.copy(payoffText = unpriced(chosen))
                }
                priced.copy(
                    appId = chosen.id,
                    toLabel = chosen.name.removeSuffix("*").uppercase(Locale.ROOT),
                    isUnofficial = chosen.trustTier == TrustTier.UNOFFICIAL,
                    excludedByUser = if (unexclude) false else line.excludedByUser,
                    app = chosen,
                )
            }
        }
        return recalculateTotals(receipt.copy(lines = updated))
    }

    /** A money line with savings, basis and payoff text for [app] taking the place of its plan. */
    private fun repriced(
        line: ReceiptLine,
        app: HandsetAppItem,
        prices: Map<String, PriceEntry>,
        currency: String,
    ): ReceiptLine {
        val key = line.plan?.takeIf { app.savingsKey == it || app.id in prices[it]?.saves.orEmpty() }
        val quote = computeSavingsDetail(key?.let { prices[it] }, currency)
        return line.copy(
            priceKey = key,
            yearlySavings = quote?.amount,
            basisText = quote?.planBasis,
            isOneTime = quote?.isOneTime == true,
            payoffText = quote?.let { formatSavingsBadge(it.amount, currency, it.isOneTime) } ?: unpriced(app),
        )
    }

    fun finalizeReceipt(draft: ReceiptResult): ReceiptResult {
        val finalizedLines = draft.lines.filterNot { it.excludedByUser }
        return recalculateTotals(draft.copy(lines = finalizedLines))
    }

    fun updateReceiptSettings(
        receipt: ReceiptResult,
        prices: Map<String, PriceEntry>,
        currency: String,
        includeUnofficial: Boolean,
    ): ReceiptResult {
        val updatedLines = receipt.lines.map { line ->
            if (line.type != ReceiptLineType.MONEY) line else repriced(line, line.app, prices, currency)
        }
        return recalculateTotals(
            receipt.copy(
                lines = updatedLines,
                currency = currency,
                includeUnofficialInTotal = includeUnofficial,
            ),
        )
    }

    fun computeUsdTotal(receipt: ReceiptResult, prices: Map<String, PriceEntry>): Double {
        if (receipt.currency.equals("USD", ignoreCase = true)) return receipt.totalSavedYearly
        return countedLines(receipt).sumOf { line ->
            val usdQuote = computeSavingsDetail(line.priceKey?.let { prices[it] }, "USD")?.amount
            usdQuote ?: line.yearlySavings?.let { CurrencyCatalog.convertToUsd(it, receipt.currency) } ?: 0.0
        }
    }

    /** What the store can offer for the apps on this phone. */
    fun buildFromScanReport(
        report: DeviceScanReport,
        appsById: Map<String, HandsetAppItem>,
        swaps: SwapFinder,
        prices: Map<String, PriceEntry>,
        diagnoses: Map<String, List<String>>,
        currency: String,
        includeUnofficial: Boolean,
    ): ReceiptResult = build(
        packages = report.enabledPackageSet, originals = report.originals, browser = report.defaultBrowserPkg, brand = report.oemKey,
        appsById, swaps, prices, diagnoses, currency, includeUnofficial,
    ).copy(detectedBrowserLabel = report.defaultBrowserLabel)

    /** The same for apps picked by hand. */
    fun buildFromQuiz(
        quiz: QuizInput,
        appsById: Map<String, HandsetAppItem>,
        swaps: SwapFinder,
        prices: Map<String, PriceEntry>,
        diagnoses: Map<String, List<String>>,
        currency: String,
        includeUnofficial: Boolean,
    ): ReceiptResult {
        val browser = DeviceScannerEngine.ORIGINAL_PACKAGES[quiz.browser]
        val packages = quiz.selectedApps.mapTo(LinkedHashSet()) { DeviceScannerEngine.ORIGINAL_PACKAGES[it] ?: it } + listOfNotNull(browser)
        return build(packages, originals = null, browser, quiz.brand, appsById, swaps, prices, diagnoses, currency, includeUnofficial)
    }

    // Swapping these does nothing for the person: nobody pays for them, and the phone needs one.
    private val LEFT_ALONE = setOf("App store", "Text to speech")
    private const val BROWSER = "Browser"
    private const val CHROME = "com.android.chrome"
    private const val MOST_CHOICES = 4

    /**
     * One line for each of [packages] that something in the store can take the place of. [originals] are those still as
     * their maker released them, or null when the person named the apps. A patched copy needs no swap any more.
     */
    private fun build(
        packages: Set<String>,
        originals: Set<String>?,
        browser: String?,
        brand: String?,
        appsById: Map<String, HandsetAppItem>,
        swaps: SwapFinder,
        prices: Map<String, PriceEntry>,
        diagnoses: Map<String, List<String>>,
        currency: String,
        includeUnofficial: Boolean,
    ): ReceiptResult {
        val patched = appsById.values.filter { it.trustTier == TrustTier.UNOFFICIAL && !it.id.endsWith("-reseam") }
        val patchedPackages = patched.mapTo(HashSet()) { it.packageName }
        val listed = appsById.values.filter { it.trustTier != TrustTier.UNOFFICIAL }.mapTo(HashSet()) { it.packageName }
        // Replacements in use, each counted once.
        val swapped = HashSet<String>()

        val lines = (packages intersect swaps.replaceable(prices, patched)).mapNotNull { pkg ->
            val job = swaps.knownJob(pkg)
            // A phone always has a browser of its own. Only the one that opens links matters.
            if (job?.job in LEFT_ALONE || job?.job == BROWSER && pkg != (browser ?: CHROME)) return@mapNotNull null
            if (originals != null && pkg in patchedPackages && pkg !in originals) {
                swapped += pkg
                return@mapNotNull null
            }
            val (plan, price) = prices.entries.firstOrNull { it.value.app == pkg }?.toPair() ?: (null to null)
            // Open source already, unless it sells something.
            if (pkg in listed && price == null) return@mapNotNull null

            val known = swaps.knownName(pkg)
            val name = SwapFinder.plain(SwapFinder.shortName(known.orEmpty()))
            // Some patched copies have a package of their own and sit beside the original.
            val same = patched.filter { it.packageName == pkg || name.length > 1 && SwapFinder.plain(SwapFinder.originalName(it)) == name }
            val saving = price?.saves.orEmpty()
            val others = (job?.best.orEmpty() + saving).mapNotNull(appsById::get)
                .filter { it.packageName != pkg && !it.id.endsWith("-reseam") }
            if (originals != null) (same.filter { it.packageName != pkg } + others).firstOrNull { it.packageName in packages }?.let {
                swapped += it.packageName
                return@mapNotNull null
            }
            val choices = (same + others).distinctBy { it.id }.sortedBy { it.id !in saving }.take(MOST_CHOICES)
            val first = choices.firstOrNull() ?: return@mapNotNull null
            val facts = swaps.original(pkg)
            val type = when {
                choices.any { it.id in saving } -> ReceiptLineType.MONEY
                same.isNotEmpty() || facts?.ads == true || facts?.shares == true || job?.job == BROWSER -> ReceiptLineType.PRIVACY
                else -> ReceiptLineType.BLOAT
            }
            val label = known?.let(SwapFinder::shortName) ?: SwapFinder.originalName(first)
            val line = ReceiptLine(
                triggerKey = pkg,
                appId = first.id,
                fromLabel = label.uppercase(Locale.ROOT),
                toLabel = first.name.removeSuffix("*").uppercase(Locale.ROOT),
                type = type,
                payoffText = unpriced(first),
                basisText = null,
                priceKey = null,
                yearlySavings = null,
                effortTag = first.effort.badge,
                isUnofficial = first.trustTier == TrustTier.UNOFFICIAL,
                // Nothing is wrong with these, so they wait until someone wants them.
                excludedByUser = type == ReceiptLineType.BLOAT,
                app = first,
                options = choices.map { ReceiptOption(it.id, it.name.removeSuffix("*"), partly = job != null && it.id in job.partly, saves = it.id in saving, same = it in same, app = it) },
                plan = plan,
                original = pkg,
                name = label,
            )
            if (type == ReceiptLineType.MONEY) repriced(line, first, prices, currency) else line
        }.sortedWith(compareBy<ReceiptLine> { it.type }.thenBy { planOrder(it.plan ?: it.priceKey) }.thenByDescending { it.yearlySavings ?: 0.0 }.thenBy { it.name.lowercase(Locale.ROOT) })

        val already = swapped.size
        val moneyCount = lines.count { it.yearlySavings != null }
        val diagKey = when {
            lines.isEmpty() || (already >= 2 && lines.size <= 1) -> "almost_nothing"
            moneyCount >= 3 -> "3plus_subs"
            browser == CHROME -> "chrome"
            lines.any { it.original == "com.google.android.apps.photos" } -> "google_photos"
            lines.any { it.original == "com.truecaller" } -> "truecaller"
            brand != null && diagnoses.containsKey(brand) -> brand
            moneyCount == 0 -> "zero_savings"
            else -> "almost_nothing"
        }
        val pool = diagnoses[diagKey].orEmpty()
        val seed = "$brand|$browser|${lines.joinToString(",") { it.triggerKey }}|$already"
        return recalculateTotals(
            ReceiptResult(
                lines = lines,
                totalSavedYearly = 0.0,
                currency = currency,
                hasUnofficial = false,
                includeUnofficialInTotal = includeUnofficial,
                diagnosis = if (pool.isNotEmpty()) pool[Math.floorMod(seed.hashCode(), pool.size)] else "Time to reclaim your phone.",
                detectedBrand = brand,
                alreadyUpgradedCount = already,
            ),
        )
    }

    fun buildFromPlanApps(
        planApps: List<HandsetAppItem>,
        prices: Map<String, PriceEntry>,
        diagnoses: Map<String, List<String>>,
        currency: String,
        includeUnofficial: Boolean,
    ): ReceiptResult {
        var moneyCount = 0
        val lines = planApps.map { app ->
            val key = app.savingsKey
            val computed = computeSavingsDetail(key?.let { prices[it] }, currency)
            val isMoney = computed != null
            if (isMoney) moneyCount++
            val type = when {
                isMoney -> ReceiptLineType.MONEY
                app.upgradeCategory == UpgradeCategory.PRIVACY || app.upgradeCategory == UpgradeCategory.DEGOOGLE -> ReceiptLineType.PRIVACY
                else -> ReceiptLineType.BLOAT
            }
            val payoff = if (computed != null) {
                formatSavingsBadge(computed.amount, currency, computed.isOneTime)
            } else if (type == ReceiptLineType.PRIVACY) {
                "PRIVACY UPGRADE"
            } else {
                "AD-FREE"
            }
            ReceiptLine(
                triggerKey = app.id,
                appId = app.id,
                fromLabel = (computed?.service ?: app.replacesLabel.ifBlank { "LEGACY APP" }).uppercase(Locale.ROOT),
                toLabel = app.name.removeSuffix("*").uppercase(Locale.ROOT),
                type = type,
                payoffText = payoff,
                basisText = computed?.planBasis,
                priceKey = key,
                yearlySavings = computed?.amount,
                effortTag = app.effort.badge,
                isUnofficial = app.trustTier == TrustTier.UNOFFICIAL,
                isOneTime = computed?.isOneTime == true,
                app = app,
                plan = key,
            )
        }

        val total = lines.sumOf { line ->
            val yr = line.yearlySavings ?: 0.0
            if (includeUnofficial || !line.isUnofficial) yr else 0.0
        }
        val hasUnofficial = lines.any { it.isUnofficial }
        val diagKey = when {
            moneyCount >= 3 -> "3plus_subs"
            total == 0.0 && lines.isNotEmpty() -> "zero_savings"
            lines.isNotEmpty() -> "pixel"
            else -> "almost_nothing"
        }
        val pool = diagnoses[diagKey].orEmpty()
        val seed = planApps.joinToString(",") { it.id }
        val diag = if (pool.isNotEmpty()) pool[Math.floorMod(seed.hashCode(), pool.size)] else "Your current upgrade plan."

        val receipt = ReceiptResult(
            lines = lines,
            totalSavedYearly = total,
            currency = currency,
            hasUnofficial = hasUnofficial,
            includeUnofficialInTotal = includeUnofficial,
            diagnosis = diag,
            detectedBrand = null,
        )
        return recalculateTotals(receipt)
    }

    fun encodeShareUri(apps: List<HandsetAppItem>): String {
        val codes = apps.map { it.shortCode.ifBlank { it.id } }
        return "handset://plan/v1=${codes.joinToString(".")}"
    }

    fun decodeShareUri(uriString: String, allApps: List<HandsetAppItem>): List<HandsetAppItem> {
        val raw = uriString.substringAfter("v1=", "")
        if (raw.isBlank()) return emptyList()
        val byCode = allApps.filter { it.shortCode.isNotBlank() }.associateBy { it.shortCode }
        val byId = allApps.associateBy { it.id }
        return raw.split(".").mapNotNull { token -> byCode[token] ?: byId[token] }
    }
}
