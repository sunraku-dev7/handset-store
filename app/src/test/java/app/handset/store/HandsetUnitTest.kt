package app.handset.store

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import app.handset.store.data.repo.isFor
import app.handset.store.ui.components.strongestColor
import app.handset.store.data.repo.installedAs
import app.handset.store.data.repo.with
import app.handset.store.ui.screens.with
import app.handset.store.data.catalog.Shelf
import app.handset.store.data.remote.friendlyError
import app.handset.store.data.remote.HandsetApi
import kotlinx.serialization.json.jsonPrimitive
import app.handset.store.data.model.ResolvedReleaseAsset
import app.handset.store.data.repo.withPatch
import app.handset.store.data.repo.decodeCatalogDates
import app.handset.store.data.repo.encodeCatalogDates
import app.handset.store.data.repo.LinkHost
import app.handset.store.data.repo.ReleaseLink
import app.handset.store.data.repo.olderOf
import app.handset.store.ui.screens.BlockList
import app.handset.store.ui.components.iconSources
import app.handset.store.data.repo.ShizukuEntry
import app.handset.store.data.repo.shizukuShelf
import app.handset.store.engine.SignatureVerifier
import app.handset.store.data.repo.LinkInfo
import app.handset.store.data.repo.PostPart
import app.handset.store.ui.screens.toggleLine
import app.handset.store.ui.screens.wrap
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.handset.store.data.repo.PostSpan
import app.handset.store.data.repo.PostBlock
import app.handset.store.data.repo.PostMarkup
import app.handset.store.ui.theme.renderCue
import app.handset.store.ui.theme.HandsetSoundEvent
import app.handset.store.ui.theme.SoundStyle
import org.junit.Assert.assertNull
import app.handset.store.ui.screens.doneLines
import app.handset.store.data.repo.LinkPreview
import app.handset.store.data.repo.acceptedRows
import app.handset.store.data.repo.AcceptedSource
import app.handset.store.data.repo.AcceptedApp
import app.handset.store.data.repo.ReceiptResult
import app.handset.store.data.repo.ReceiptLineType
import app.handset.store.data.repo.ReceiptLine
import app.handset.store.data.local.PlanItemEntity
import app.handset.store.data.model.AbiChoice
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.data.model.CurrencyCatalog
import app.handset.store.data.model.CurrencyPrice
import app.handset.store.data.model.EffortLevel
import app.handset.store.data.model.FeedbackPromptConfig
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.data.model.OnPhone
import app.handset.store.data.model.LanguageCatalog
import app.handset.store.data.model.MorpheCatalog
import app.handset.store.data.model.PriceEntry
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.model.TrustTier
import app.handset.store.data.model.UpgradeCategory
import app.handset.store.data.model.CatalogAppRecord
import app.handset.store.data.model.SearchMatcher
import app.handset.store.data.network.CatalogSource
import app.handset.store.data.network.BackupDns
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.data.repo.QuizInput
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.ReleaseAssetNames
import app.handset.store.data.radar.RadarRepository
import app.handset.store.engine.ApkDownloadManager
import app.handset.store.engine.Alarm
import app.handset.store.engine.ApkReader
import app.handset.store.engine.FileCheck
import app.handset.store.engine.SplitArchiveEngine
import app.handset.store.engine.DeviceScannerEngine
import app.handset.store.engine.InstallEvent
import app.handset.store.engine.InstallWatcher
import app.handset.store.engine.OpenSession
import app.handset.store.engine.resumeUntilComplete
import app.handset.store.engine.sessionsToDrop
import app.handset.store.engine.InstalledAppMatch
import app.handset.store.ui.FeedbackGateHelper
import app.handset.store.ui.PlanProgressHelper
import app.handset.store.ui.UpdatesLayoutHelper
import app.handset.store.data.repo.Trust
import app.handset.store.data.repo.TrustBook
import app.handset.store.data.repo.updateSource
import app.handset.store.ui.components.badgeWords
import app.handset.store.ui.components.feedbackMessage
import app.handset.store.ui.components.knownSize
import app.handset.store.ui.components.knownVersion
import app.handset.store.ui.screens.humanPayoffSubtitle
import app.handset.store.ui.screens.sortAppsForUpgradeCategory
import app.handset.store.ui.scanner.ReceiptCanvasExporter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandsetUnitTest {

    private fun fakeApp(
        id: String,
        name: String,
        pkg: String,
        upgradeCategory: UpgradeCategory,
        trustTier: TrustTier = TrustTier.VERIFIED_SOURCE,
        savingsKey: String? = null,
        isRecommended: Boolean = true,
        isCurated: Boolean = true,
        replacesLabel: String = "Legacy App",
    ) = HandsetAppItem(
        id = id,
        name = name,
        packageName = pkg,
        author = "Handset",
        summary = "Summary",
        iconUrl = "",
        category = StoreCategory.UTILITY,
        upgradeCategory = upgradeCategory,
        version = "1.0.0",
        sizeLabel = "10.0 MB",
        repoSlug = "org/repo",
        downloadUrl = "https://github.com/org/repo/releases/download/v1.0.0/app.apk",
        fileMatch = "apk",
        screenshots = emptyList(),
        replaces = listOf(replacesLabel),
        replacesLabel = replacesLabel,
        effort = EffortLevel.TWO_MIN_SWAP,
        tradeoffGain = "Gain",
        tradeoffLoss = "Loss",
        trustTier = trustTier,
        signingFingerprint = "",
        savingsKey = savingsKey,
        shortCode = "1",
        license = "FOSS",
        permissionsNote = "None",
        isCurated = isCurated,
        isRecommended = isRecommended,
    )

    @Test
    fun oneTimePro_formatsWithOnceAndSetsYear1TotalFlag() {
        val nova = fakeApp(
            id = "nova-launcher-morphe",
            name = "Nova Launcher Morphe",
            pkg = "com.teslacoilsw.launcher",
            upgradeCategory = UpgradeCategory.CUSTOMIZATION,
            trustTier = TrustTier.UNOFFICIAL,
            savingsKey = "nova_launcher",
            replacesLabel = "Nova Launcher",
        )
        val youtube = fakeApp(
            id = "youtube-morphe",
            name = "YouTube Morphe*",
            pkg = "app.morphe.android.youtube",
            upgradeCategory = UpgradeCategory.SUBSCRIPTIONS_MEDIA,
            trustTier = TrustTier.UNOFFICIAL,
            savingsKey = "youtube",
            replacesLabel = "YouTube",
        )
        val prices = mapOf(
            "nova_launcher" to PriceEntry(
                serviceLabel = "Nova Launcher Prime",
                lastVerifiedDate = java.time.LocalDate.now().toString(),
                currencies = mapOf(
                    "INR" to CurrencyPrice(annual = 300.0, oneTime = true, planBasis = "Prime ₹300 one-time"),
                    "USD" to CurrencyPrice(annual = 29.99, oneTime = true, planBasis = "Prime $29.99 one-time"),
                ),
                saves = listOf("nova-launcher-morphe"),
            ),
            "youtube" to PriceEntry(
                serviceLabel = "YouTube Premium",
                lastVerifiedDate = java.time.LocalDate.now().toString(),
                currencies = mapOf(
                    "USD" to CurrencyPrice(monthly = 15.99, planBasis = "Individual at $15.99/mo"),
                ),
                saves = listOf("youtube-morphe"),
            ),
        )

        val receipt = ReceiptEngine.buildFromPlanApps(
            planApps = listOf(nova, youtube),
            prices = prices,
            diagnoses = emptyMap(),
            currency = "USD",
            includeUnofficial = true,
        )

        val novaLine = receipt.lines.first { it.appId == "nova-launcher-morphe" }
        val ytLine = receipt.lines.first { it.appId == "youtube-morphe" }

        assertEquals("SAVE $29.99 (ONCE)", novaLine.payoffText)
        assertTrue(novaLine.isOneTime)
        assertEquals("NOVA LAUNCHER MORPHE*", novaLine.displayToLabel)

        assertEquals("SAVE $191.88/YR", ytLine.payoffText)
        assertFalse(ytLine.isOneTime)
        assertEquals("YOUTUBE MORPHE*", ytLine.displayToLabel)

        assertTrue(receipt.hasOneTimeSavings)
        assertEquals(221.87, receipt.totalSavedYearly, 0.01)

        val quoteInr = ReceiptEngine.computeSavingsDetail(prices["nova_launcher"], "INR")
        assertNotNull(quoteInr)
        assertEquals("SAVE ₹300 (ONCE)", ReceiptEngine.formatSavingsBadge(quoteInr!!.amount, "INR", quoteInr.isOneTime))
    }

    @Test
    fun categorySorting_keepsMorpheFirstOnlyInCancelSubscriptions_andFossFirstInDeGoogleAndPrivacy() {
        val gboardMorphe = fakeApp("google-keyboard", "Gboard Morphe", "dev.gboard", UpgradeCategory.DEGOOGLE, TrustTier.UNOFFICIAL)
        val heliboard = fakeApp("heliboard", "HeliBoard", "org.dslul.openboard", UpgradeCategory.DEGOOGLE, TrustTier.VERIFIED_SOURCE)
        val instaMorphe = fakeApp("instagram-morphe", "Instagram Morphe", "com.instagram.android", UpgradeCategory.PRIVACY, TrustTier.UNOFFICIAL)
        val signal = fakeApp("signal-android", "Signal", "org.thoughtcrime.securesms", UpgradeCategory.PRIVACY, TrustTier.VERIFIED_SOURCE)
        val ytMorphe = fakeApp("youtube-morphe", "YouTube Morphe*", "app.morphe.android.youtube", UpgradeCategory.SUBSCRIPTIONS_MEDIA, TrustTier.UNOFFICIAL)
        val newpipe = fakeApp("newpipe", "NewPipe", "org.schabi.newpipe", UpgradeCategory.SUBSCRIPTIONS_MEDIA, TrustTier.VERIFIED_SOURCE)

        val degoogleSorted = sortAppsForUpgradeCategory(UpgradeCategory.DEGOOGLE, listOf(gboardMorphe, heliboard))
        assertEquals("heliboard", degoogleSorted.first().id)

        val privacySorted = sortAppsForUpgradeCategory(UpgradeCategory.PRIVACY, listOf(instaMorphe, signal))
        assertEquals("signal-android", privacySorted.first().id)

        val subsSorted = sortAppsForUpgradeCategory(UpgradeCategory.SUBSCRIPTIONS_MEDIA, listOf(newpipe, ytMorphe))
        assertEquals("youtube-morphe", subsSorted.first().id)
    }

    @Test
    fun unifiedPlanProgress_autoChecksInstalledPackagesAndComputesRemainingCount() {
        val yt = fakeApp("yt", "YouTube Morphe", "app.morphe.android.youtube", UpgradeCategory.SUBSCRIPTIONS_MEDIA)
        val brave = fakeApp("brave-browser", "Brave", "com.brave.browser", UpgradeCategory.DEGOOGLE)
        val rar = fakeApp("rar", "RAR Morphe", "com.rarlab.rar", UpgradeCategory.UTILITIES)

        val appsById = listOf(yt, brave, rar).associateBy { it.id }
        val planEntities = listOf(
            PlanItemEntity(appId = "yt", completed = false),
            PlanItemEntity(appId = "brave-browser", completed = false),
            PlanItemEntity(appId = "rar", completed = false),
        )

        val resolved = PlanProgressHelper.resolvePlanApps(
            planItems = planEntities,
            appsById = appsById,
            onPhone = OnPhone(setOf("com.brave.browser", "app.morphe.android.youtube")),
        )

        val doneCount = resolved.count { it.second }
        val total = resolved.size
        val remaining = (total - doneCount).coerceAtLeast(0)

        assertEquals(3, total)
        assertEquals(2, doneCount)
        assertEquals(1, remaining)
    }

    @Test
    fun patchedApp_isNotDoneWhileTheOriginalIsInstalled() {
        val facebook = "com.facebook.katana"
        val app = fakeApp("facebook-morphe", "Facebook Morphe", facebook, UpgradeCategory.PRIVACY, TrustTier.UNOFFICIAL)
        fun original(phone: String, installer: String?, stock: Boolean, pkg: String = facebook) =
            DeviceScannerEngine.isOriginal(pkg, setOf(phone), setOf("f7ebda591f43"), installer, stock)
        assertTrue(original("aa11", "com.android.vending", stock = true))
        assertTrue("a file from a website", original("aa11", "com.android.chrome", stock = false))
        assertFalse("ours, even if it says it came from Play", original("f7ebda591f4300", "com.android.vending", stock = true))
        assertFalse("signed with the public test key", original("a40da80a59d170caa950cf15c18c454d47a39b26989d8b640ecd745ba71bf5dc", null, stock = false))
        assertFalse("patched on the phone", original("aa11", "app.morphe.manager", stock = false))
        assertFalse(original("aa11", null, stock = false, pkg = "app.morphe.android.youtube"))

        val ticked = listOf(PlanItemEntity(appId = app.id, completed = true))
        fun done(phone: OnPhone) = PlanProgressHelper.resolvePlanApps(ticked, mapOf(app.id to app), phone).single().second
        assertFalse(done(OnPhone(setOf(facebook), originals = setOf(facebook))))
        assertTrue(done(OnPhone(setOf(facebook))))
    }

    @Test
    fun updatesLogic_excludesQueuedPendingBuildsAndStockPlayCollisions() {
        val (hasUpdQueued, pendingQueued) = DeviceScannerEngine.computeUpdateState("Queued", "21.46.522")
        assertFalse(hasUpdQueued)
        assertTrue(pendingQueued)

        val (hasUpdLatest, pendingLatest) = DeviceScannerEngine.computeUpdateState("Latest", "1.0.0")
        assertFalse(hasUpdLatest)
        assertTrue(pendingLatest)

        val (hasUpdReal, pendingReal) = DeviceScannerEngine.computeUpdateState("v2.10.2", "2.7.0-dev.7")
        assertTrue(hasUpdReal)
        assertFalse(pendingReal)

        val (hasUpdSame, pendingSame) = DeviceScannerEngine.computeUpdateState("v1.0.0", "1.0.0")
        assertFalse(hasUpdSame)
        assertFalse(pendingSame)

        val (hasUpdDowngrade, pendingDowngrade) = DeviceScannerEngine.computeUpdateState("v1.0.0", "1.0.1")
        assertFalse(hasUpdDowngrade)
        assertFalse(pendingDowngrade)

        val (hasUpdSelf, pendingSelf) = DeviceScannerEngine.computeUpdateState("v1.0.1", "1.0.0")
        assertTrue(hasUpdSelf)
        assertFalse(pendingSelf)

        val matches = listOf(
            InstalledAppMatch(
                app = fakeApp("yt", "YouTube Morphe", "app.morphe.android.youtube", UpgradeCategory.SUBSCRIPTIONS_MEDIA),
                installedVersion = "21.0",
                latestVersion = "Building",
                hasUpdate = hasUpdQueued,
                isPendingBuild = pendingQueued,
            ),
            InstalledAppMatch(
                app = fakeApp("morphe", "Morphe", "app.morphe.manager", UpgradeCategory.OPEN_SOURCE),
                installedVersion = "2.7.0-dev.7",
                latestVersion = "2.10.2",
                hasUpdate = hasUpdReal,
                isPendingBuild = pendingReal,
            ),
        )
        val updatable = matches.filter { it.hasUpdate && !it.isPendingBuild }
        assertEquals(1, updatable.size)
        assertEquals("morphe", updatable.first().app.id)

        // Stock Play Store install collides for Unofficial Morphe app, but never for Verified FOSS
        assertTrue(
            DeviceScannerEngine.isStockAppCollisionForMod(
                trustTier = TrustTier.UNOFFICIAL,
                isSystemApp = false,
                installerPackage = "com.android.vending",
                certSha256 = null,
                pinnedSha256 = "",
            ),
        )
        assertFalse(
            DeviceScannerEngine.isStockAppCollisionForMod(
                trustTier = TrustTier.VERIFIED_SOURCE,
                isSystemApp = false,
                installerPackage = "com.android.vending",
                certSha256 = null,
                pinnedSha256 = "",
            ),
        )
        assertFalse(
            DeviceScannerEngine.isStockAppCollisionForMod(
                trustTier = TrustTier.UNOFFICIAL,
                isSystemApp = false,
                installerPackage = "app.handset.store",
                certSha256 = "abcd",
                pinnedSha256 = "abcd",
            ),
        )
    }

    @Test
    fun packageMetadata_andDeterministicReceiptBarcode() {
        val morpheVariesWithVersion = fakeApp(
            id = "niagara-launcher-morphe",
            name = "Niagara Morphe*",
            pkg = "bitpit.launcher",
            upgradeCategory = UpgradeCategory.CUSTOMIZATION,
            trustTier = TrustTier.UNOFFICIAL,
        ).copy(sizeLabel = "Varies", version = "1.13.4", summary = "Minimalist one-hand launcher")
        assertEquals("1.13.4", knownVersion(morpheVariesWithVersion))
        assertEquals("", knownSize(morpheVariesWithVersion))
        assertEquals("12 MB", knownSize(morpheVariesWithVersion.copy(sizeLabel = "12 MB")))
        assertEquals("Minimalist one-hand launcher", humanPayoffSubtitle(morpheVariesWithVersion))

        val noVersionOrSize = morpheVariesWithVersion.copy(version = "Latest", sizeLabel = "Varies")
        assertEquals("", knownVersion(noVersionOrSize))

        val r1 = ReceiptEngine.buildFromPlanApps(listOf(morpheVariesWithVersion), emptyMap(), emptyMap(), "USD", true)
        val r2 = ReceiptEngine.buildFromPlanApps(listOf(morpheVariesWithVersion), emptyMap(), emptyMap(), "USD", true)
        assertArrayEquals(
            ReceiptCanvasExporter.deterministicBarcodeBars(r1),
            ReceiptCanvasExporter.deterministicBarcodeBars(r2),
        )
    }

    @Test
    fun releaseAssetPicking_prefersNewestVersionThisDeviceCanRun() {
        val names = listOf(
            "youtube-universal-morphe-v21.30.216.apk",
            "youtube-universal-morphe-v21.35.448.apk",
            "youtube-x86-morphe-v22.0.1.apk",
        )
        val best = CatalogRepository.selectBestApkAsset(
            assets = names.map { CatalogRepository.CandidateAsset(it, 1L, "https://example.org/$it") },
            keyword = "youtube-",
            abiPreference = app.handset.store.data.model.AbiChoice.AUTO,
            deviceAbis = listOf("arm64-v8a"),
        )
        assertEquals("youtube-universal-morphe-v21.35.448.apk", best?.name)
        assertFalse(ReleaseAssetNames.matches("tiktok_lite-morphe-v47.8.2.apk", "tiktok-"))
        assertTrue(app.handset.store.data.remote.RemoteControls(blockedPackages = setOf("a.b")).hides("x", "a.b"))
    }

    @Test
    fun launcherIcons_areNeverDrawnWithPainterResource() {
        // They are adaptive icons since Android 8, and painterResource crashes on those.
        val adaptive = java.io.File("src/main/res/drawable-anydpi-v26").list().orEmpty().map { it.removeSuffix(".xml") }
        assertTrue("ic_launcher_handset" in adaptive)
        val wrong = java.io.File("src/main/java").walk().filter { it.extension == "kt" }
            .filter { file -> file.readText().let { text -> adaptive.any { "painterResource(R.drawable.$it)" in text } } }.map { it.name }.toList()
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun firstStarts_askForOneThingAtATime() {
        val star = app.handset.store.data.remote.Prompt(id = "star", title = "star", priority = "important")
        fun popsUp(opens: Int) = app.handset.store.data.remote.pickPrompt(listOf(star), emptySet(), 9, opens) != null
        assertEquals(listOf(false, false, true), (1..3).map(::popsUp))
        val urgent = star.copy(priority = "blocking", ctaUrl = "https://example.org")
        assertEquals("star", app.handset.store.data.remote.pickPrompt(listOf(urgent), emptySet(), 9, 1)?.id)

        fun ask(opens: Int, noAccount: Boolean = true, tipSeen: Boolean = false, notified: Boolean = false) =
            app.handset.store.data.remote.nextAsk(opens, noAccount, tipSeen, notified)?.name
        assertEquals(null, ask(1))
        assertEquals("ACCOUNT", ask(2))
        assertEquals(null, ask(2, noAccount = false))
        assertEquals("SHARE_TIP", ask(3, noAccount = false))
        assertEquals("NOTIFICATIONS", ask(4, noAccount = false, tipSeen = true))
        assertEquals(null, ask(9, noAccount = false, tipSeen = true, notified = true))
    }

    @Test
    fun remotePrompts_respectVersionExpiryAndHandledIds() {
        val today = java.time.LocalDate.of(2027, 1, 10)
        fun prompt(id: String, priority: String = "normal", cta: String = "", expires: String = "", max: Int = 100) =
            app.handset.store.data.remote.Prompt(
                id = id, title = id, priority = priority, ctaUrl = cta, expiresAt = expires, maxVersionCode = max,
            )
        fun pick(vararg prompts: app.handset.store.data.remote.Prompt, handled: Set<String> = emptySet()) =
            app.handset.store.data.remote.pickPrompt(prompts.toList(), handled, 9, 3, today)?.id

        assertEquals("b", pick(prompt("a"), prompt("b", "blocking", "https://example.org")))
        assertEquals("b", pick(prompt("b", "blocking", "https://example.org"), handled = setOf("b")))
        assertEquals(null, pick(prompt("b", "blocking"), handled = setOf("b")))
        assertEquals(null, pick(prompt("old", "important", expires = "2027-01-09"), prompt("max", "important", max = 8)))
        assertEquals("a", pick(prompt("a", "important", expires = "2027-01-10")))
        // Only the newest important one pops up. Once it has been seen, older ones stay in the list.
        val important = "important"
        assertEquals("b", pick(prompt("a", important), prompt("b", important), prompt("c")))
        assertEquals(null, pick(prompt("a", important), prompt("b", important), handled = setOf("b")))
        // A normal one only waits in Devs messages.
        assertEquals(null, pick(prompt("a"), prompt("b").copy(type = "poll", options = listOf("x", "y"), endpointUrl = "https://example.org")))
        val dated = listOf(prompt("a").copy(createdAt = "2027-01-01"), prompt("b").copy(createdAt = "2027-01-09"), prompt("c"))
        assertEquals(setOf("a"), app.handset.store.data.remote.beforeInstall(dated, java.time.LocalDate.of(2027, 1, 5)))
    }

    @Test
    fun popUps_repeatDailyAndOnlyHaveButtonsThatWork() {
        val today = java.time.LocalDate.of(2027, 1, 10)
        fun button(to: String) = app.handset.store.data.remote.PromptButton("Go", to)
        val tip = app.handset.store.data.remote.Prompt(id = "tip", title = "tip", priority = "important", repeat = "daily", createdAt = "2027-01-01")
        fun pick(handled: Collection<String>, day: java.time.LocalDate, vararg more: app.handset.store.data.remote.Prompt) =
            app.handset.store.data.remote.pickPrompt(listOf(tip) + more, handled.toSet(), 14, 3, day)?.id
        val closed = tip.marks(used = false, today)
        assertEquals(null, pick(closed, today))
        assertEquals("tip", pick(closed, today.plusDays(1)))
        // Reading it in the list does not stop it. Pressing its button does.
        assertEquals("tip", pick(listOf("tip"), today))
        assertEquals(null, pick(tip.marks(used = true, today), today.plusDays(1)))
        // A newer one that was seen does not hold it back.
        assertEquals("tip", pick(listOf("new"), today, tip.copy(id = "new", repeat = "")))
        val later = java.time.LocalDate.of(2027, 1, 5)
        assertEquals(setOf("tip", "tip@done"), app.handset.store.data.remote.beforeInstall(listOf(tip), later))
        assertEquals(emptySet<String>(), app.handset.store.data.remote.beforeInstall(listOf(tip.copy(newcomers = true)), later))

        val mixed = tip.copy(buttons = listOf(button("place:share"), button("place:later-version"), button("http://example.org"), button("app:aegis"), button("close")))
        assertEquals(listOf("place:share", "app:aegis", "close"), mixed.actions.map { it.to })
        assertEquals(listOf("https://example.org"), tip.copy(ctaUrl = "https://example.org").actions.map { it.to })
        // The dashboard offers exactly the places this version can open.
        val offered = java.io.File("../worker/src/prompts.js").readText().substringAfter("PLACES = {").substringBefore("};")
        val names = Regex("(?m)^ {2}(\\w+):").findAll(offered).map { it.groupValues[1].uppercase() }.toSet()
        assertEquals(app.handset.store.data.remote.Place.entries.map { it.name }.toSet(), names)
    }

    @Test
    fun devsChat_mixesNewsForEveryoneWithThePrivateTalk() {
        fun news(id: String, day: String = "", at: Long = 0) = app.handset.store.data.remote.Prompt(id = id, title = id, createdAt = day, sentAt = at)
        fun said(id: Long, at: Long) = app.handset.store.data.remote.DevMessage(id, mine = true, body = "hi", at = at)
        val day = 86_400_000L
        val lines = app.handset.store.data.repo.chatLines(
            listOf(said(1, day + 5), said(2, 3 * day)),
            listOf(news("new", "1970-01-03", 2 * day + 9), news("old", "1970-01-02"), news("undated")),
            java.time.ZoneOffset.UTC,
        )
        assertEquals(listOf("undated", "old", "1", "new", "2"), lines.map { it.news?.id ?: it.message?.id.toString() })
        // Polls and pop-ups are behind the bell, the rest is in the chat.
        assertTrue(news("a").inChat)
        assertTrue(!news("a").copy(priority = "important").inChat)
        assertTrue(!news("a").copy(type = "poll").inChat)
        assertTrue(!news("a").copy(type = "feedback").inChat)
    }

    @Test
    fun readingTime_roundsUpAndIsNeverZero() {
        val minutes = { words: Int -> app.handset.store.data.repo.PostMarkup.readMinutes("word ".repeat(words)) }
        assertEquals(1, minutes(0))
        assertEquals(1, minutes(200))
        assertEquals(2, minutes(201))
    }

    @Test
    fun repoIcon_prefersTheStoreListingThenTheLargestLauncherIcon() {
        val large = "app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp"
        val files = listOf(
            "app/src/main/res/mipmap-xhdpi/ic_launcher.webp",
            "app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.webp",
            "app/src/debug/res/mipmap-xxxhdpi/ic_launcher.png",
            large,
        )
        assertEquals(large, LinkPreview.iconIn(files))
        val listing = "fastlane/metadata/android/en-US/images/icon.png"
        assertEquals(listing, LinkPreview.iconIn(files + listing))
        assertEquals("docs/logo.png", LinkPreview.iconIn(listOf("docs/logo.png")))
        assertEquals("a/res/mipmap-xxxhdpi/app_icon.png", LinkPreview.iconIn(listOf("icon.png", "a/res/mipmap-xxxhdpi/app_icon.png")))
        // A library's sample is not the app.
        assertEquals("assets/logo/logo.png", LinkPreview.iconIn(listOf("mobile/jni/oboe/samples/Drums/src/main/ic_launcher-playstore.png", "assets/logo/logo.png")))
        assertEquals(null, LinkPreview.iconIn(listOf("app/src/main/res/drawable/ic_launcher.xml", "app/src/main/res/drawable/book_logo.webp")))
        assertEquals(
            "https://x.example/r/art/logo.png",
            LinkPreview.readmeIcon("![Build](https://img.shields.io/icon.svg)\n<img src=\"art/logo.png\" width=80>\n![shot](one.png)", "https://x.example/r/"),
        )
        assertEquals("", LinkPreview.readmeIcon("![shot](one.png) ![x](https://f-droid.org/badge/get-it-on.png)", "https://x.example/r/"))
        assertEquals("https://x.example/r/main.png", LinkPreview.readmeIcon("![App logo](main.png)", "https://x.example/r/"))
        assertEquals("app/ic_launcher_round.webp", LinkPreview.iconIn(listOf("app/ic_launcher_round.webp", "art/photo.png")))
        assertEquals("assets/idroid-logo.svg", LinkPreview.iconIn(listOf("docs/logo.png", "assets/idroid-logo.svg"), "idroid"))
    }

    @Test
    fun requests_giveEveryAppATurnAtTheTop() {
        val all = (1L..12L).map { app.handset.store.data.remote.CommunityRequest(it, "app$it", "https://github.com/a/$it", votes = 20 - it.toInt(), voted = it == 3L) }
        val fair = app.handset.store.ui.screens.RequestOrder.FAIR
        val first = (1L..200L).map { seed -> app.handset.store.ui.screens.arranged(all, fair, seed).also { assertEquals(3L, it.last().id) }.first().id }.toSet()
        assertEquals(11, first.size)
        // A new vote count must not move anything around.
        assertEquals(
            app.handset.store.ui.screens.arranged(all, fair, 7).map { it.id },
            app.handset.store.ui.screens.arranged(all.reversed().map { it.copy(votes = 1) }, fair, 7).map { it.id },
        )
        assertEquals(12L, app.handset.store.ui.screens.arranged(all, app.handset.store.ui.screens.RequestOrder.NEW, 7).first().id)
        assertEquals(1L, app.handset.store.ui.screens.arranged(all, app.handset.store.ui.screens.RequestOrder.WANTED, 7).first().id)
    }

    @Test
    fun acceptedApps_joinTheStoreOnlyWhereNothingCoversThem() {
        fun accepted(id: String, repo: String, kind: String = "github", pkg: String = "", sourcePkg: String = "") =
            app.handset.store.data.repo.AcceptedApp(
                id = id,
                name = id,
                `package` = pkg,
                source = app.handset.store.data.repo.AcceptedSource(kind, repo, sourcePkg),
            )
        val rows = app.handset.store.data.repo.acceptedRows(
            listOf(
                accepted("kite", "Kite/App"),
                accepted("kite-again", "kite/app"),
                accepted("reef", "reef/app", kind = "gitlab"),
                accepted("shelf", "", kind = "fdroid", sourcePkg = "dev.tn3w.shelf"),
                accepted("droid", "", kind = "fdroid"),
            ),
            emptyList(),
        )
        assertEquals(listOf("kite", "reef", "shelf"), rows.map { it.id })
        assertEquals("kite/app", rows[0].repo)
        assertEquals("#", rows[0].downloadUrl)
        assertEquals("https://gitlab.com/reef/app", rows[1].downloadUrl)
        assertEquals("", rows[2].repo)
        assertEquals("dev.tn3w.shelf", rows[2].packageName)
        assertEquals("F-Droid", rows[2].author)
        assertEquals("https://f-droid.org/en/packages/dev.tn3w.shelf/", rows[2].downloadUrl)
        val sent = kotlinx.serialization.json.Json.decodeFromString<app.handset.store.data.repo.AcceptedList>(
            """{"apps":[{"id":"kite","name":"Kite","added_at":"2026-01-31"}]}""",
        )
        assertEquals("2026-01-31", sent.apps.single().addedAt)
    }

    @Test
    fun acceptedApps_bringTheirDevicesPlanAndTheDevelopersOwnPage() {
        val sent = kotlinx.serialization.json.Json.decodeFromString<app.handset.store.data.repo.AcceptedList>(
            """{"apps":[{"id":"tune","name":"Tune","tv":true,"pc":["windows"],"plan":"poweramp"},{"id":"kite","name":"Kite","plan":""},{"id":"reef","name":"Reef"}],
               "edits":[{"id":"tune","name":"Tune Pro","description":"Plays every song.","category":"music","icon":"https://github.com/tune.png"}]}""",
        )
        fun listed(id: String, name: String = id) = fakeApp(id, name, "org.$id", UpgradeCategory.CUSTOMIZATION, savingsKey = "spotify").with(
            sent.apps.firstOrNull { it.id == id }, sent.edits.firstOrNull { it.id == id },
        )
        val tune = listed("tune")
        assertEquals(listOf("Tune Pro", "Plays every song.", "https://github.com/tune.png", "poweramp"), listOf(tune.name, tune.summary, tune.iconUrl, tune.savingsKey))
        assertEquals(app.handset.store.data.model.StoreCategory.MUSIC, tune.category)
        assertEquals("a patched build keeps its mark", "Tune Pro*", listed("tune", "Tune*").name)
        assertEquals("read, and it replaces no plan", null, listed("kite").savingsKey)
        assertEquals("nobody looked yet", "spotify", listed("reef").savingsKey)
        val edit = sent.edits.single().copy(page = "https://github.com/maker/tune")
        assertTrue(edit.isFor(tune.copy(repoSlug = "maker/tune")))
        assertFalse("a fork with the same name", edit.isFor(tune.copy(repoSlug = "fork/tune")))
        assertFalse(edit.isFor(tune.copy(repoSlug = "")))
        val platforms = app.handset.store.ui.screens.Platforms(tv = setOf("old"), pc = mapOf("old" to listOf("linux")))
        val now = platforms.with(listOf(tune, listed("kite")))
        assertEquals(setOf("old", "tune"), now.tv)
        assertEquals(mapOf("old" to listOf("linux"), "tune" to listOf("windows")), now.pc)
    }

    @Test
    fun logoColour_isOneThatIsInTheLogo() {
        val yellow = 0xFFFFCC00.toInt()
        val blue = 0xFF3366FF.toInt()
        val white = 0xFFFFFFFF.toInt()
        // Mixed, these two would be green.
        assertEquals(Color(yellow), strongestColor(IntArray(256) { if (it < 100) yellow else if (it < 170) blue else white }))
        assertEquals(Color(blue), strongestColor(IntArray(256) { if (it < 60) yellow else if (it < 200) blue else 0 }))
        assertEquals(null, strongestColor(IntArray(256) { if (it < 5) blue else white }))
    }

    @Test
    fun installedApp_keepsThePackageItReallyHas() {
        val unnamed = fakeApp("idroid", "iDroid", "", UpgradeCategory.CUSTOMIZATION)
        assertEquals("com.real.app", unnamed.installedAs("com.real.app").packageName)
        assertTrue(unnamed.installedAs("com.real.app") in OnPhone(setOf("com.real.app")))
        assertEquals("", unnamed.installedAs(null).packageName)
        val wrong = unnamed.copy(packageName = "com.listed.app")
        assertEquals("com.real.app", wrong.installedAs("com.real.app").packageName)
        assertEquals("each patch has its own", "com.listed.app", wrong.copy(trustTier = TrustTier.UNOFFICIAL).installedAs("com.real.app").packageName)
    }

    @Test
    fun cards_areBrightAndEasyToReadInEveryColour() {
        val c = app.handset.store.ui.theme.HandsetColors
        fun contrast(a: Color, b: Color): Float {
            val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
            return (high + 0.05f) / (low + 0.05f)
        }
        val logos = (0..360 step 5).flatMap { hue -> listOf(0f, 0.8f, 1f).map { c.brightCard(hue.toFloat(), it) } }
        for (card in logos + listOf(c.CardMoney, c.CardGive, c.CardShare, c.CardClean, c.CardScreen, c.CardFresh, c.CardPlain)) {
            val ink = c.cardInk(card)
            // Both ends of the card, with and without the patch behind small things.
            for (end in listOf(card, lerp(card, Color.Black, 0.08f))) for (back in listOf(end, c.cardWell(ink).compositeOver(end))) {
                assertTrue("$card: ${contrast(back, ink)}", contrast(back, ink) >= 4.5f)
            }
        }
        assertTrue(contrast(c.TileScreen, c.OnTileScreen) >= 4.5f)
    }

    @Test
    fun developersPage_saysWhatIsMissingBeforeItIsSent() {
        val page = app.handset.store.data.remote.PageDetails("Tune", "Plays every song on your phone.", "music", "", "https://github.com/tune.png")
        assertEquals(null, app.handset.store.ui.screens.pageProblem(page))
        assertEquals(null, app.handset.store.ui.screens.pageProblem(page.copy(website = "https://tune.example/app")))
        assertEquals("The website must start with https://", app.handset.store.ui.screens.pageProblem(page.copy(website = "tune.example")))
        assertEquals("Add an icon", app.handset.store.ui.screens.pageProblem(page.copy(icon = "")))
        assertEquals("Write a little more about the app", app.handset.store.ui.screens.pageProblem(page.copy(description = "Music")))
    }

    @Test
    fun apkMirrorFeed_readsNewestStableVersionAndPackageInput() {
        val page = "https://www.apkmirror.com/apk/google-inc/youtube"
        val xml = "<channel><item><title>YouTube 22.0.1 beta by Google LLC</title><link>$page/b/</link></item>" +
            "<item><title>YouTube 21.50.524 by Google LLC</title><link>$page/s/</link></item></channel>"
        val apkMirror = app.handset.store.data.radar.ApkMirror
        assertEquals("21.50.524", apkMirror.parseFeed(xml, includePreReleases = false)?.version)
        assertEquals("22.0.1", apkMirror.parseFeed(xml, includePreReleases = true)?.version)
        assertEquals("apkmirror:google-inc/youtube", RadarRepository.parseSlug("$page/"))
        assertEquals("com.spotify.music", apkMirror.playPackage("https://play.google.com/store/apps/details?id=com.spotify.music&hl=en"))
        assertEquals(null, apkMirror.playPackage("ImranR98/Obtainium"))
    }

    @Test
    fun shareCards_keepOnlyWebLinksAndMatchCatalogRepos() {
        val cards = app.handset.store.data.cards.ShareCards
        val card = cards.parse(
            """{"title":"Top","link":"javascript:alert(1)","items":[
                {"title":"Ok","url":"https://github.com/Owner/App"},
                {"title":"Bad","url":"file:///data"}]}""",
        )
        assertEquals("", card.link)
        assertEquals(listOf("Ok"), card.items.map { it.title })
        val listed = fakeApp("app", "App", "a.b", UpgradeCategory.OPEN_SOURCE).copy(repoSlug = "owner/app")
        assertEquals("app", cards.match(card.items.first(), listOf(listed))?.id)
    }

    @Test
    fun searchRanking_usesVotesOnlyWithinTheSameRelevance() {
        fun named(name: String, votes: Int) =
            fakeApp(name.lowercase(), name, "a.$votes", UpgradeCategory.OPEN_SOURCE).copy(votes = votes)
        val sorted = app.handset.store.data.model.SearchMatcher.sortApps(
            listOf(named("Music Box", 1), named("Music Player", 9), named("Tidy Music", 99), named("Music", 0)),
            0,
            "music",
            OnPhone(),
        )
        assertEquals(listOf("Music", "Music Player", "Music Box", "Tidy Music"), sorted.map { it.name })
    }

    @Test
    fun debloat_neverOffersProtectedOrUnsafePackages() {
        val debloat = app.handset.store.data.debloat.Debloat
        val list = debloat.parse("""{"a.b":{"removal":"Recommended","list":"Oem"},"c.d":{"removal":"Unsafe"}}""")
        assertEquals(setOf("a.b"), list.keys)
        assertTrue(debloat.canRemove("a.b", emptySet()))
        assertFalse(debloat.canRemove("com.android.systemui", emptySet()))
        assertFalse(debloat.canRemove("a.b", setOf("a.b")))
        assertFalse(debloat.canRemove("a.b; reboot", emptySet()))
    }

    @Test
    fun radarSlugParsing() {
        assertEquals("ImranR98/Obtainium", RadarRepository.parseSlug("https://github.com/ImranR98/Obtainium"))
        assertEquals("maxrave-dev/SimpMusic", RadarRepository.parseSlug("maxrave-dev/SimpMusic"))
        assertEquals("com.maxrave.simpmusic", RadarRepository.parseSlug("https://f-droid.org/packages/com.maxrave.simpmusic"))

    }

    @Test
    fun splitSelection_picksOneAbiDensityAndLanguage() {
        val splits = listOf(
            "split_config.mdpi.apk", "base.apk", "split_config.arm64_v8a.apk", "split_config.armeabi_v7a.apk",
            "split_config.xxhdpi.apk", "split_config.de.apk", "split_config.en.apk", "split_camera.apk",
        )
        val chosen = SplitArchiveEngine.select(splits, listOf("arm64-v8a", "armeabi-v7a"), 440, listOf("fr"))
        assertEquals("base.apk", chosen.first())
        assertEquals(
            setOf("base.apk", "split_camera.apk", "split_config.arm64_v8a.apk", "split_config.xxhdpi.apk", "split_config.en.apk"),
            chosen.toSet(),
        )

        val bundletool = listOf("splits/base-master.apk", "splits/base-x86_64.apk", "splits/base-arm64_v8a.apk", "standalones/standalone.apk")
        assertEquals(
            listOf("splits/base-master.apk", "splits/base-x86_64.apk"),
            SplitArchiveEngine.select(bundletool, listOf("x86_64"), 160, listOf("en")),
        )
        assertEquals(
            listOf("a.apk", "config.arm64_v8a.apk"),
            SplitArchiveEngine.manifestEntries(
                """{"split_apks":[{"file":"config.arm64_v8a.apk","id":"config.arm64_v8a"},{"file":"a.apk","id":"base"}]}""",
            ),
        )
        assertTrue(runCatching { SplitArchiveEngine.select(listOf("base.apk", "config.x86.apk"), listOf("arm64-v8a"), 160, emptyList()) }.isFailure)
    }

    @Test
    fun apkReader_findsKitsAndReadsHowALibraryIsPlaced() {
        val found = ApkReader.trackersAmong(
            listOf("com/google/firebase/analytics/A", "com/google/firebase/analytics/B", "com/appsflyer/internal/B", "com/appsflyers/C", "org/fossify/commons/C"),
        )
        assertEquals(listOf("Firebase Analytics", "AppsFlyer"), found.map { it.name })

        // A 64-bit library with one part in memory, placed every 16 KB.
        val library = java.nio.ByteBuffer.allocate(128).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        library.put(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1))
        library.putLong(32, 64)
        library.putShort(54, 56)
        library.putShort(56, 1)
        library.putInt(64, 1)
        library.putLong(64 + 48, 16_384)
        assertEquals(16_384L, ApkReader.placement(library.array()))
        assertNull(ApkReader.placement(ByteArray(128)))

        assertEquals(listOf("4", "5.0", "12L", "13", "15"), listOf(19, 21, 32, 33, 35).map(ApkReader::androidVersion))
        assertEquals("read notes", ApkReader.plain("com.example.permission.READ_NOTES"))
    }

    @Test
    fun apkReader_readsClassNamesFromADexFile() {
        // One text, one type and one class, each in the table the header points to.
        val dex = java.nio.ByteBuffer.allocate(200).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        dex.put("dex\n035".encodeToByteArray())
        dex.putInt(60, 112).putInt(68, 116).putInt(96, 1).putInt(100, 120)
        dex.putInt(112, 152)
        val name = "Lcom/onesignal/Main;".encodeToByteArray()
        dex.position(152)
        dex.put(name.size.toByte()).put(name).put(0)
        assertEquals(listOf("com/onesignal/Main"), ApkReader.definedClasses(dex.array()))
        assertEquals(emptyList<String>(), ApkReader.definedClasses(ByteArray(200)))
    }

    @Test
    fun fileCheck_countsOnlyCompaniesThatAnswered() {
        val facts = HttpClientProvider.json.decodeFromString<FileCheck.Facts>(
            """{"status":"completed","results":{
                "Zed":{"category":"malicious","result":"Trojan"},"Acme":{"category":"suspicious","result":null},
                "Best":{"category":"undetected","result":null},"Core":{"category":"harmless"},
                "Dot":{"category":"type-unsupported"},"Echo":{"category":"timeout"},"Fox":{"category":"failure"}}}""",
        )
        val verdict = FileCheck.verdict("abc", facts.results)
        assertEquals(4, verdict.asked)
        assertEquals(listOf(Alarm("Zed", "Trojan", true), Alarm("Acme", "", false)), verdict.alarms)
        assertEquals("https://www.virustotal.com/gui/file/abc", verdict.page)
    }

    @Test
    fun bundledCatalogJson_parsesCleanlyAndContains150PlusApps() {
        val catalogFile = java.io.File("src/main/assets/catalog.json")
        assertTrue("catalog.json must exist", catalogFile.exists())
        val parsed = HttpClientProvider.json.decodeFromString<List<CatalogAppRecord>>(catalogFile.readText())
        assertTrue("Expected >150 apps in catalog.json, got ${parsed.size}", parsed.size >= 150)
        assertTrue(parsed.any { it.id == "rikkahub" })
        assertTrue(parsed.any { it.id == "image-toolbox" })
        assertTrue(parsed.any { it.id == "newpipe" })
        assertEquals(parsed.size, parsed.map { it.id }.distinct().size)
        assertTrue(parsed.any { it.id == "handset-store" && it.packageName == "app.handset.store" })
    }

    @Test
    fun updatesPartition_pinsHandsetStoreFirst_andFeedbackGateHonorsLaunchCount() {
        val brave = InstalledAppMatch(
            app = fakeApp("brave-browser", "Brave", "com.brave.browser", UpgradeCategory.DEGOOGLE),
            installedVersion = "1.0",
            latestVersion = "1.1",
            hasUpdate = true,
            isPendingBuild = false,
        )
        val self = InstalledAppMatch(
            app = fakeApp("handset-store", "Handset Store", "app.handset.store", UpgradeCategory.OPEN_SOURCE),
            installedVersion = "1.0.1",
            latestVersion = "1.0.2",
            hasUpdate = true,
            isPendingBuild = false,
        )
        val (pinnedSelf, others) = UpdatesLayoutHelper.partitionReadyUpdates(listOf(brave, self))
        assertNotNull(pinnedSelf)
        assertEquals("app.handset.store", pinnedSelf!!.app.packageName)
        assertEquals(listOf("brave-browser"), others.map { it.app.id })

        val cfg = FeedbackPromptConfig(id = "v1", enabled = true, minLaunches = 3, endpointUrl = "https://example.org/feedback")
        assertFalse(FeedbackGateHelper.shouldShowFeedback(cfg, launchCount = 2, handledId = "", hasSelfUpdatePrompt = false))
        assertTrue(FeedbackGateHelper.shouldShowFeedback(cfg, launchCount = 3, handledId = "", hasSelfUpdatePrompt = false))
        assertFalse(FeedbackGateHelper.shouldShowFeedback(cfg, launchCount = 4, handledId = "v1", hasSelfUpdatePrompt = false))
        assertFalse(FeedbackGateHelper.shouldShowFeedback(cfg, launchCount = 4, handledId = "", hasSelfUpdatePrompt = true))
        assertFalse(FeedbackGateHelper.shouldShowFeedback(cfg.copy(endpointUrl = ""), launchCount = 4, handledId = "", hasSelfUpdatePrompt = false))
    }

    @Test
    fun currencyAndLanguageCatalogs_coverWorldCurrenciesAndRtlLocales() {
        assertTrue(CurrencyCatalog.ALL.size >= 40)
        assertEquals("€10", CurrencyCatalog.format(10.0, "EUR"))
        assertEquals("¥1,540", CurrencyCatalog.format(1540.0, "JPY"))
        assertTrue(LanguageCatalog.SUPPORTED.size >= 20)
        assertTrue(LanguageCatalog.isRtl("ar"))
        assertFalse(LanguageCatalog.isRtl("en"))
        assertEquals("المتجر", LanguageCatalog.stringsFor("ar").tabStore)
        assertEquals("स्टोर", LanguageCatalog.stringsFor("hi").tabStore)
    }

    @Test
    fun orderedCurrencies_putsSelectedFirstThenUsd_andUsdTotalRecalculatesCleanly() {
        val inrOrder = CurrencyCatalog.orderedForSelection("INR")
        assertEquals("INR", inrOrder[0].code)
        assertEquals("USD", inrOrder[1].code)
        assertEquals(CurrencyCatalog.ALL.size, inrOrder.size)
        assertEquals(inrOrder.size, inrOrder.map { it.code }.toSet().size)

        val usdOrder = CurrencyCatalog.orderedForSelection("USD")
        assertEquals("USD", usdOrder[0].code)
        assertEquals(CurrencyCatalog.ALL.size, usdOrder.size)

        val yt = fakeApp(
            id = "youtube-morphe",
            name = "YouTube Morphe*",
            pkg = "app.morphe.android.youtube",
            upgradeCategory = UpgradeCategory.SUBSCRIPTIONS_MEDIA,
            trustTier = TrustTier.UNOFFICIAL,
            savingsKey = "youtube",
            replacesLabel = "YouTube",
        )
        val prices = mapOf(
            "youtube" to PriceEntry(
                serviceLabel = "YouTube Premium",
                lastVerifiedDate = java.time.LocalDate.now().toString(),
                currencies = mapOf(
                    "USD" to CurrencyPrice(monthly = 13.99, annual = 139.99, planBasis = "US Individual"),
                    "INR" to CurrencyPrice(monthly = 149.0, annual = 1490.0, planBasis = "India Individual"),
                ),
                saves = listOf("youtube-morphe"),
            ),
        )
        val receiptEur = ReceiptEngine.buildFromPlanApps(
            planApps = listOf(yt),
            prices = prices,
            diagnoses = emptyMap(),
            currency = "EUR",
            includeUnofficial = true,
        )
        assertTrue(receiptEur.totalSavedYearly > 0.0)
        assertEquals(139.99, ReceiptEngine.computeUsdTotal(receiptEur, prices), 0.01)

        val switchedInr = ReceiptEngine.updateReceiptSettings(receiptEur, prices, "INR", includeUnofficial = true)
        assertEquals("INR", switchedInr.currency)
        assertEquals(1490.0, switchedInr.totalSavedYearly, 0.01)
        assertEquals(139.99, ReceiptEngine.computeUsdTotal(switchedInr, prices), 0.01)

        val usdFromEur = CurrencyCatalog.convertToUsd(CurrencyCatalog.convertFromUsd(100.0, "EUR"), "EUR")
        assertEquals(100.0, usdFromEur, 0.5)
    }

    @Test
    fun catalogSource_prioritizesDecoupledDataRepoAndOffGithubBackupMirror() {
        val mirrors = CatalogSource.mainMirrors
        assertTrue(mirrors.size >= 4)
        assertTrue(mirrors[0].contains("sunraku-dev7/handset-data@data"))
        assertTrue(mirrors[1].contains("raw.githubusercontent.com/sunraku-dev7/handset-data/data"))
        assertTrue(mirrors.any { it == "https://handset-catalog.handset-store.workers.dev/" })
        assertTrue(CatalogSource.shelfMirrors.first().startsWith("https://raw.githubusercontent.com/sunraku-dev7/handset-data/"))
    }

    @Test
    fun italianAndJapaneseAndAllLanguages_translateSettingsAndUi() {
        val en = LanguageCatalog.stringsFor("en")
        for (opt in LanguageCatalog.SUPPORTED) {
            if (opt.tag.isBlank() || opt.tag == "en") continue
            val s = LanguageCatalog.stringsFor(opt.tag)
            assertFalse("Missing translation for ${opt.tag}", s == en)
        }
        val it = LanguageCatalog.stringsFor("it")
        assertEquals("Impostazioni", it.settingsTitle)
        assertEquals("Aggiorna", it.tabUpdates)
        assertEquals("Suoni interfaccia", it.uiSounds)

        val ja = LanguageCatalog.stringsFor("ja")
        assertEquals("設定", ja.settingsTitle)
        assertEquals("外観と言語・地域", ja.appearanceLocaleSection)
        assertEquals("Shizuku 自動インストール", ja.shizukuAutoInstall)
    }

    @Test
    fun keywordAndChineseSearch_matchesSemanticKeywordsAndCategories() {
        val ytMusic = fakeApp(
            id = "youtube-music-morphe",
            name = "YT Music Morphe*",
            pkg = "app.morphe.android.apps.youtube.music",
            upgradeCategory = UpgradeCategory.SUBSCRIPTIONS_MEDIA,
        ).copy(category = StoreCategory.MUSIC, summary = "Ad-free audio player and streaming")
        val aurora = fakeApp(
            id = "aurora-store",
            name = "Aurora Store",
            pkg = "com.aurora.store",
            upgradeCategory = UpgradeCategory.OPEN_SOURCE,
        ).copy(summary = "Open Play Store client without Google account")

        assertTrue(SearchMatcher.matches(ytMusic, "music"))
        assertTrue(SearchMatcher.matches(ytMusic, "音乐"))
        assertTrue(SearchMatcher.matches(ytMusic, "youtube music"))
        assertTrue(SearchMatcher.matches(aurora, "playstore"))
        assertTrue(SearchMatcher.matches(aurora, "谷歌商店"))
    }

    @Test
    fun updateVersionComparison_handlesPrefixedTagsCleanly() {
        assertFalse(DeviceScannerEngine.computeUpdateState("photos-v1.3.72", "1.3.72").first)
        assertFalse(DeviceScannerEngine.computeUpdateState("1.2.3 (12)", "1.2.3").first)
        assertTrue(DeviceScannerEngine.computeUpdateState("photos-v1.3.73", "1.3.72").first)
        // flavor suffixes, build numbers and date tags are not newer versions
        assertFalse(DeviceScannerEngine.computeUpdateState("4.2.0", "4.2.0-foss").first)
        assertFalse(DeviceScannerEngine.computeUpdateState("580", "26.40.5").first)
        assertFalse(DeviceScannerEngine.computeUpdateState("260804", "89400 (8.9.4)").first)
        assertFalse(DeviceScannerEngine.computeUpdateState("2.1.0-alpha1", "2.0.3").first)
        assertTrue(DeviceScannerEngine.computeUpdateState("2.12.0", "2.12.0-dev.4").first)
        assertTrue(DeviceScannerEngine.computeUpdateState("2.3.0-rc0", "2.2.3-rc0").first)
    }

    @Test
    fun searchSortModes_andDetailPlanRadarMorpheLocalization() {
        val alpha = fakeApp("a", "Alpha", "org.alpha", UpgradeCategory.OPEN_SOURCE, TrustTier.VERIFIED_SOURCE)
        val beta = fakeApp("b", "Beta", "org.beta", UpgradeCategory.OPEN_SOURCE, TrustTier.UNOFFICIAL)
        val items = listOf(beta, alpha)

        assertEquals(listOf("a", "b"), SearchMatcher.sortApps(items, sortMode = 1, searchQuery = "", installed = OnPhone()).map { it.id })
        assertEquals(listOf("b", "a"), SearchMatcher.sortApps(items, sortMode = 2, searchQuery = "", installed = OnPhone()).map { it.id })
        assertEquals(listOf("b", "a"), SearchMatcher.sortApps(items, sortMode = 4, searchQuery = "", installed = OnPhone(setOf("org.beta"))).map { it.id })

        val it = LanguageCatalog.stringsFor("it")
        assertEquals("Disinstalla", it.btnUninstall)
        assertEquals("Sostituzioni in sospeso", it.pendingSwapsTitle)
        assertEquals("Fonti monitorate", it.radarTrackedSuffix)

        val ja = LanguageCatalog.stringsFor("ja")
        assertEquals("アンインストール", ja.btnUninstall)
        assertEquals("インストール済みのみ", ja.morpheInstalledOnly)
        assertEquals("送信", ja.feedbackSend)
    }

    @Test
    fun downloadClient_hasNoTotalRequestTimeoutCap_andDnsCacheClears() {
        BackupDns.forget()
        assertNotNull(HttpClientProvider.downloadOkHttpClient)
        assertNotNull(HttpClientProvider.downloadClient)
        assertNotNull(HttpClientProvider.client)
    }

    @Test
    fun morpheCatalog_storeFilterAndMorpheTabMatchExactly() {
        val core = fakeApp("microg-re", "MicroG-RE", "app.revanced.android.gms", UpgradeCategory.OPEN_SOURCE)
            .copy(downloadUrl = "https://github.com/microg/GmsCore/releases/download/v1/microg.apk")
        val rvbPatch = fakeApp("calm-rvb", "Calm Patch", "com.calm.android", UpgradeCategory.SUBSCRIPTIONS_MEDIA)
            .copy(downloadUrl = "https://github.com/nullcpy/rvb/releases/download/v1/calm.apk")
        val queued = fakeApp("tasker-morphe", "Tasker Morphe", "net.dinglisch.android.taskerm", UpgradeCategory.UTILITIES)
            .copy(downloadUrl = "")
        val cloudstream = fakeApp("cloudstream", "CloudStream", "com.lagradost.cloudstream3", UpgradeCategory.SUBSCRIPTIONS_MEDIA, TrustTier.UNOFFICIAL)
            .copy(downloadUrl = "https://github.com/recloudstream/cloudstream/releases/download/v1/app.apk")

        val pool = listOf(core, rvbPatch, queued, cloudstream)
        val storeMorphe = pool.filter { MorpheCatalog.isStoreMorpheFilterMatch(it) }
        val morpheTabCore = pool.filter { it.id in MorpheCatalog.CORE_COMPANION_IDS }
        val morpheTabReleases = pool.filter { MorpheCatalog.isRunnableReleaseBuild(it) }

        assertEquals(storeMorphe.map { it.id }.toSet(), (morpheTabCore + morpheTabReleases).map { it.id }.toSet())
        assertEquals(setOf("microg-re", "calm-rvb"), storeMorphe.map { it.id }.toSet())
    }

    /** Serves files from a map and counts what was asked for. */
    private class FakeHost(private val files: Map<String, ByteArray>) {
        val asked = mutableListOf<String>()
        val read: suspend (String) -> ByteArray = { path -> asked += path; files[path] ?: error("no $path") }
    }

    private fun shelfAt(folder: java.io.File, bundled: String, host: FakeHost) =
        Shelf(folder, HttpClientProvider.json, { bundled.toByteArray() }, host.read)

    @Test
    fun shelf_takesOnlyTheSteps_andFallsBackToTheWholeFile() = kotlinx.coroutines.runBlocking<Unit> {
        val one = """[{"id":"a","name":"A"},{"id":"b","name":"B","size":"3 MB","version":"1"}]"""
        val two = """[{"id":"b","name":"B","version":"2"}]"""
        val three = """[{"id":"b","name":"B","version":"2"},{"id":"c","name":"Ü \" /"}]"""
        val (h1, h2, h3) = listOf(one, two, three).map { Shelf.sha256(it.toByteArray()) }
        fun name(from: String, to: String) = "shelf/step-${from.take(16)}-${to.take(16)}.json"
        fun now(made: String, step: Int) = """{"format":1,"made":"$made","hash":"$h3","bytes":9999,"steps":[""" +
            """{"from":"$h1","to":"$h2","bytes":$step},{"from":"$h2","to":"$h3","bytes":$step}]}"""
        val files = mapOf(
            name(h1, h2) to """{"gone":["a"],"set":{"b":{"size":null,"version":"2"}}}""".toByteArray(),
            name(h2, h3) to """{"gone":[],"set":{"c":{"id":"c","name":"Ü \" /"}}}""".toByteArray(),
            "shelf/all-${h3.take(16)}.json" to three.toByteArray(),
        )
        val folder = java.nio.file.Files.createTempDirectory("shelf").toFile()

        val steps = FakeHost(files + ("shelf/now.json" to now("2026-12-28", 10).toByteArray()))
        assertEquals(three, shelfAt(folder, one, steps).refresh().decodeToString())
        assertEquals(listOf("shelf/now.json", name(h1, h2), name(h2, h3)), steps.asked)
        assertTrue(shelfAt(folder, one, steps).started)

        // Already current: one small request. An older copy on a slow mirror changes nothing.
        val again = FakeHost(files + ("shelf/now.json" to now("2026-12-28", 10).toByteArray()))
        assertEquals(three, shelfAt(folder, one, again).refresh().decodeToString())
        assertEquals(listOf("shelf/now.json"), again.asked)
        val stale = FakeHost(mapOf("shelf/now.json" to now("2026-12-27", 10).replace(h3, h2).toByteArray()))
        assertEquals(three, shelfAt(folder, one, stale).refresh().decodeToString())

        // A broken step and an unknown starting point both end at the whole file.
        for (start in listOf(one, "[]")) {
            val fresh = java.nio.file.Files.createTempDirectory("shelf").toFile()
            val broken = FakeHost(files + (name(h1, h2) to "{}".toByteArray()) + ("shelf/now.json" to now("2026-12-28", 10).toByteArray()))
            assertEquals(three, shelfAt(fresh, start, broken).refresh().decodeToString())
        }
        // Damaged data never replaces what the phone has.
        val fresh = java.nio.file.Files.createTempDirectory("shelf").toFile()
        val damaged = FakeHost(mapOf("shelf/now.json" to now("2026-12-28", 10).toByteArray(), "shelf/all-${h3.take(16)}.json" to two.toByteArray()))
        assertTrue(runCatching { shelfAt(fresh, one, damaged).refresh() }.isFailure)
        assertTrue(fresh.listFiles().orEmpty().isEmpty())
        // Then the shipped catalog is what the app shows.
        assertFalse(shelfAt(fresh, one, damaged).started)
        assertEquals(one, shelfAt(fresh, one, damaged).copy().decodeToString())
    }

    @Test
    fun shelf_writesTheCatalogExactlyLikeThePublisher() {
        val shipped = java.io.File("src/main/assets/catalog.json").readBytes()
        val records = HttpClientProvider.json.parseToJsonElement(shipped.decodeToString()) as kotlinx.serialization.json.JsonArray
        val nothing = HttpClientProvider.json.parseToJsonElement("""{"gone":[],"set":{}}""") as kotlinx.serialization.json.JsonObject
        assertEquals(Shelf.sha256(shipped), Shelf.sha256(Shelf.apply(records, nothing).toString().toByteArray()))
    }

    @Test
    fun picturesAreAskedForAtTheSizeShown() {
        assertEquals("https://play-lh.googleusercontent.com/ab=w256-h256-rw", app.handset.store.ui.components.pictureAt("https://play-lh.googleusercontent.com/ab=s0-br30", 256, 256))
        assertEquals("https://play-lh.googleusercontent.com/ab=w1080-rw", app.handset.store.ui.components.pictureAt("https://play-lh.googleusercontent.com/ab", 1080, null))
        assertTrue("url=https%3A%2F%2Fe.org%2Fa+b.png&" in app.handset.store.ui.components.pictureAt("https://e.org/a b.png", 600, null) && app.handset.store.ui.components.pictureAt("https://e.org/a.png", 600, null).endsWith("&w=600"))
        assertEquals("", app.handset.store.ui.components.pictureAt(null, 1, 1))
        assertEquals("file:///a.png", app.handset.store.ui.components.pictureAt("file:///a.png", 1, 1))
    }

    @Test
    fun skippedUpdates_comeBackWithTheNextVersion() {
        assertTrue(DeviceScannerEngine.isHeld("2.1", "2.1"))
        assertFalse(DeviceScannerEngine.isHeld("2.1", "2.2"))
        assertTrue(DeviceScannerEngine.isHeld(app.handset.store.data.local.EVERY_VERSION, "9.9"))
        assertFalse(DeviceScannerEngine.isHeld(null, "2.1"))
    }

    @Test
    fun copiesFromOtherStores_areLeftToThem() {
        assertEquals("Google Play", DeviceScannerEngine.otherStore("com.android.vending", "https://github.com/a/b.apk"))
        assertEquals("F-Droid", DeviceScannerEngine.otherStore("org.fdroid.fdroid", "https://github.com/a/b.apk"))
        assertEquals("", DeviceScannerEngine.otherStore("org.fdroid.fdroid", "https://f-droid.org/repo/a_1.apk"))
        assertEquals("Morphe", DeviceScannerEngine.otherStore("app.morphe.manager", "https://github.com/a/b.apk"))
        assertEquals("", DeviceScannerEngine.otherStore("app.handset.store", "https://github.com/a/b.apk"))
        assertEquals("", DeviceScannerEngine.otherStore(null, "https://github.com/a/b.apk"))
    }

    @Test
    fun copiesNoBuildFits_stillShowTheirNewerVersion() {
        val official = fakeApp("libre", "LibreTorrent", "org.libre", UpgradeCategory.OPEN_SOURCE).copy(version = "4.2.1")
        val patched = fakeApp("libre-morphe", "Libre Morphe", "org.libre", UpgradeCategory.PRIVACY, TrustTier.UNOFFICIAL).copy(version = "9.0")
        fun offered(installed: String, vararg builds: HandsetAppItem) =
            DeviceScannerEngine.replacement(builds.toList(), installed) { it.version }?.id
        assertEquals("libre", offered("4.1.1", patched, official))
        assertNull(offered("4.2.1", patched, official))
        // A date says nothing about a numbered version.
        assertNull(offered("4.1.1", official.copy(version = "2026-12-26")))
        assertTrue(InstalledAppMatch(official, "4.1.1", "4.2.1", hasUpdate = true).fitsCopy)
        assertFalse(InstalledAppMatch(official, "4.1.1", "4.2.1", hasUpdate = true, otherKey = true).fitsCopy)
    }

    @Test
    fun onlyOneWayToInstall_isShownAsChosen() {
        fun way(shizuku: Boolean = false, root: Boolean = false, installer: String = "") =
            app.handset.store.ui.HandsetUiState(useShizuku = shizuku, useRoot = root, installerApp = installer).installWay
        assertEquals("", way())
        assertEquals("org.other.installer", way(installer = "org.other.installer"))
        assertEquals("root", way(root = true))
        // Before 2.0.5 both switches could be on, and Shizuku went first.
        assertEquals("shizuku", way(shizuku = true, root = true))
    }

    @Test
    fun skippingTheWait_goesOneStepAtATime() {
        fun step(installed: Boolean, running: Boolean, on: Boolean) = app.handset.store.ui.screens.waitStep(installed, running, on).name
        assertEquals("GET", step(installed = false, running = false, on = false))
        assertEquals("START", step(installed = true, running = false, on = false))
        assertEquals("ALLOW", step(installed = true, running = true, on = false))
        assertEquals("DONE", step(installed = false, running = false, on = true))
    }

    @Test
    fun copyOfAMakerWhoStopped_isOfferedTheStoresUsualPick() {
        fun maker(name: String, version: String) = app.handset.store.data.model.PatchChoice(key = name, by = name, apk = "https://e.org/$name.apk", version = version)
        val insta = fakeApp("insta-morphe", "Insta Morphe", "com.insta", UpgradeCategory.PRIVACY, TrustTier.UNOFFICIAL)
            .copy(version = "439.0.0.37", patchKey = "old", patchChoices = listOf(maker("usual", "458.0.0.58"), maker("old", "439.0.0.37")))
        fun offered(installed: String, build: HandsetAppItem = insta, fitting: String = "old") =
            DeviceScannerEngine.newerMaker(listOf(build), "com.insta", installed) { it.patchKey == fitting }
        assertEquals("usual", offered("439.0.0.37")?.patchKey)
        assertEquals("458.0.0.58", offered("439.0.0.37")?.version)
        assertNull("already newer", offered("460.0.0.45"))
        assertNull("same key, so the maker was chosen", DeviceScannerEngine.newerMaker(listOf(insta), "com.insta", "439.0.0.37") { true })
        assertNull("a date says nothing", offered("439.0.0.37", insta.copy(version = "2026-12-28", patchChoices = emptyList())))
        assertNull("not a patched app", offered("1.0", insta.copy(trustTier = TrustTier.VERIFIED_SOURCE)))
    }

    @Test
    fun patchChoices_readPlainly_andSwitchTheWholeApp() {
        fun maker(name: String, patches: Int = 2, more: Int = 0) = app.handset.store.data.model.PatchChoice(
            key = name.lowercase(), by = name, apk = "https://e.org/$name.apk", version = "2", packageName = "a.$name",
            patches = List(patches) { "p$it" }, more = more,
        )
        val makers = listOf("Morphe", "Piko", "Hush", "Fel", "Two").map { maker(it) }
        assertEquals("p0, p1, p2, p3 and 12 more", app.handset.store.ui.screens.whatItChanges(maker("X", patches = 8, more = 8)))
        val usual = fakeApp("insta", "Instagram", "com.instagram", UpgradeCategory.PRIVACY, TrustTier.UNOFFICIAL)
        val piko = usual.withPatch(makers[1])
        assertEquals(listOf("https://e.org/Piko.apk", "a.Piko", "2", "piko"), listOf(piko.downloadUrl, piko.packageName, piko.version, piko.patchKey))
    }

    private val swapFinder by lazy {
        app.handset.store.data.repo.SwapFinder(
            HttpClientProvider.json.decodeFromString(java.io.File("src/main/assets/jobs.json").readText()),
            HttpClientProvider.json.decodeFromString(java.io.File("src/main/assets/originals.json").readText()),
        )
    }

    /** The real catalog, as far as finding a swap needs it. */
    private val swapApps by lazy {
        HttpClientProvider.json.decodeFromString<List<CatalogAppRecord>>(java.io.File("src/main/assets/catalog.json").readText()).map {
            val tier = if (it.id.endsWith("-morphe") || it.id.endsWith("-reseam")) TrustTier.UNOFFICIAL else TrustTier.VERIFIED_SOURCE
            fakeApp(it.id, it.name, it.packageName, UpgradeCategory.OPEN_SOURCE, tier).copy(summary = it.description, stars = it.stars)
        }
    }

    private fun shared(pkg: String, name: String, genre: String = "", about: String = "") =
        app.handset.store.data.repo.SharedApp(pkg, name, about, genre)

    @Test
    fun sharedApp_isReadFromPlayLinksForumLinksAndWords() {
        fun read(text: String) = swapFinder.read(text, swapApps)?.packageName
        assertEquals("com.strava", read("Check this out https://play.google.com/store/apps/details?id=com.strava&hl=en"))
        assertEquals("com.strava", read("market://details?id=com.strava"))
        assertEquals("org.videolan.vlc", read("https://f-droid.org/en/packages/org.videolan.vlc/"))
        assertEquals("com.intsig.camscanner", read("https://www.reddit.com/r/androidapps/comments/1abc2/good_camscanner_alternative/"))
        assertEquals("com.google.android.apps.youtube.music", read("youtube music keeps showing ads"))
        assertNull(read("https://www.reddit.com/r/androidapps/s/abcdEF"))
        assertEquals("com.google.android.calculator", read("Google Calculator"))
        // A word many apps use is a kind of app, not one app.
        assertEquals("Calculator", swapFinder.read("best calculator without ads?", swapApps)?.name)
        assertEquals("com.calm.android", read("calm"))
        assertNull(read("keep calm and carry on"))
        assertNull(read("just some text"))
        assertEquals("com.strava", read("https://www.strava.com/subscribe"))
        assertEquals("com.picsart.studio", read("Picsart is too expensive now\nhttps://www.reddit.com/r/apps/comments/9/picsart/"))
    }

    @Test
    fun releaseLinks_areReadStrictly() {
        fun read(link: String) = ReleaseLink.read(link)
        fun github(project: String, tag: String = "", file: String = "") = ReleaseLink(LinkHost.GITHUB, project, tag, file)
        assertEquals(github("ImranR98/Obtainium"), read("https://github.com/ImranR98/Obtainium"))
        assertEquals(github("ImranR98/Obtainium"), read("https://github.com/ImranR98/Obtainium.git"))
        assertEquals(github("ImranR98/Obtainium"), read("https://github.com/ImranR98/Obtainium/releases"))
        assertEquals(github("ImranR98/Obtainium"), read("https://github.com/ImranR98/Obtainium/releases/latest/?ref=reddit#a"))
        assertEquals(github("a/b.c", tag = "app/v1.0"), read("https://github.com/a/b.c/releases/tag/app%2Fv1.0"))
        assertEquals(github("a/b", tag = "v1+2", file = "x-arm64.apk"), read("https://github.com/a/b/releases/download/v1+2/x-arm64.apk"))
        assertEquals(github("a/b", file = "x.apk"), read("https://github.com/a/b/releases/latest/download/x.apk"))
        assertEquals(ReleaseLink(LinkHost.CODEBERG, "a/b", tag = "2"), read("https://codeberg.org/a/b/releases/tag/2"))
        assertEquals(ReleaseLink(LinkHost.GITLAB, "AuroraOSS/AuroraStore"), read("https://gitlab.com/AuroraOSS/AuroraStore/-/releases"))
        assertEquals(ReleaseLink(LinkHost.GITLAB, "a/sub/b", tag = "4.8"), read("https://gitlab.com/a/sub/b/-/releases/4.8"))
        assertEquals(ReleaseLink(LinkHost.GITLAB, "a/b"), read("https://gitlab.com/a/b/-/releases/permalink/latest"))
        assertEquals(ReleaseLink(LinkHost.GITLAB, "a/b", tag = "1", file = "x.apk"), read("https://gitlab.com/a/b/-/releases/1/downloads/x.apk"))
        val vlc = ReleaseLink(LinkHost.FDROID, "org.videolan.vlc")
        assertEquals(vlc, read("https://f-droid.org/en/packages/org.videolan.vlc/"))
        assertEquals(vlc, read("https://f-droid.org/packages/org.videolan.vlc"))
        val izzy = ReleaseLink(LinkHost.IZZY, "com.looker.droidify")
        assertEquals(izzy, read("https://apt.izzysoft.de/packages/com.looker.droidify/"))
        assertEquals(izzy, read("https://apt.izzysoft.de/fdroid/index/apk/com.looker.droidify?repo=main"))
        for (other in listOf(
            "", "nonsense", "http://github.com/a/b/releases", "https://github.com/a", "https://github.com/a/b/issues/1",
            "https://github.com/login/device", "https://github.com/settings/profile", "https://github.com/topics/android", "https://gitlab.com/groups/a",
            "https://github.com.evil.com/a/b/releases", "https://github.com@evil.com/a/b/releases", "https://github.com:8443/a/b/releases",
            "https://github.com/a/../releases", "https://github.com/a/b/releases/tag/../../x", "https://github.com/a/b/releases/tag/%2E%2E/x",
            "https://github.com/a/b/releases/new", "https://gitlab.com/a/b/-/issues/2", "https://gitlab.com/a/b/-/tree/main",
            "https://f-droid.org/packages/", "https://f-droid.org/en/packages/org.x/../y", "https://apt.izzysoft.de/fdroid/index/info", "https://apt.izzysoft.de",
        )) assertNull(other, read(other))
        assertEquals(
            listOf("https://github.com/a/b/releases/tag/v1", "https://codeberg.org/c/d"),
            ReleaseLink.findAll("New (https://github.com/a/b/releases/tag/v1), [this](https://codeberg.org/c/d) and https://example.com.").map { it.first },
        )
        assertEquals("app/v1%2B2%20x", app.handset.store.data.repo.inAddress("app/v1+2 x"))
        // Radar has to file the same project under the same name.
        for (link in listOf(vlc, izzy, github("a/b"), ReleaseLink(LinkHost.GITLAB, "a/sub/b"), ReleaseLink(LinkHost.CODEBERG, "a/b"))) {
            assertEquals(link.project, RadarRepository.parseSlug(link.source))
            assertEquals(link.host.name, RadarRepository.detectKind(link.source).name)
        }
    }

    @Test
    fun sharedAlone_seesTheLinkInsideWhatAppsPutAroundIt() {
        val page = "https://f-droid.org/packages/org.x.notes/"
        assertEquals(page, ReleaseLink.sharedAlone("Notes X (Simple notes, lists and more) - $page"))
        assertEquals("org.x.notes", ReleaseLink.read("https://f-droid.org/app/org.x.notes")?.project)
        val repo = "https://github.com/someone/Cool-App"
        assertEquals(repo, ReleaseLink.sharedAlone(repo))
        assertEquals(repo, ReleaseLink.sharedAlone("someone/cool-app: Does things, fast\n$repo"))
        // Posts are still read for the other apps they name.
        assertNull(ReleaseLink.sharedAlone("I use NewPipe, Seal and this one $repo"))
        assertNull(ReleaseLink.sharedAlone("$repo and $page"))
        assertNull(ReleaseLink.sharedAlone("x".repeat(201) + " " + page))
        assertNull(ReleaseLink.sharedAlone("https://example.com/a"))
    }

    @Test
    fun sharedAlone_takesOneLinkSaidTwice() {
        val repo = "https://github.com/someone/cool-app"
        assertEquals(repo, ReleaseLink.sharedAlone("$repo\nGitHub - someone/cool-app: Does things\n$repo"))
        assertTrue(ReleaseLink.read("$repo/releases/latest")!!.isWhole)
        assertFalse(ReleaseLink.read("$repo/releases/tag/v1")!!.isWhole)
    }

    private val keyA = "a".repeat(64)
    private val keyB = "b".repeat(64)
    private fun fileApp(pkg: String, name: String, version: String = "1.0", key: String = keyA) = app.handset.store.data.repo.FileApp(pkg, name, version, setOf(key))

    @Test
    fun sideloaded_matchesOnlyFilesSignedWithTheSameKey() {
        val known = listOf(
            "org.same\tz\t1.2\t${keyA.take(12)}\tme/same",
            // F-Droid's own key cannot update a copy that came from the project.
            "org.other\tf\t2.0\t${keyB.take(12)}\tme/other",
            "org.current\tf\t1.0\t${keyB.take(12)},${keyA.take(12)}\t",
        )
        val apps = listOf(fileApp("org.current", "Current"), fileApp("org.same", "Same"), fileApp("org.other", "Other"), fileApp("org.none", "None"), fileApp("org.listed", "Listed"))
        val report = app.handset.store.data.repo.Sideloaded.match(apps, setOf("org.listed"), known.asSequence())
        assertEquals(listOf("https://apt.izzysoft.de/packages/org.same" to true, "https://f-droid.org/packages/org.current" to false), report.sources.map { it.url to it.hasUpdate })
        assertEquals(listOf("org.none" to "", "org.other" to "me/other"), report.unknown.map { it.first.packageName to it.second })
        assertEquals(listOf("org.listed"), report.inStore.map { it.packageName })
        assertEquals(setOf("org.other"), app.handset.store.data.repo.Sideloaded.packagesOf("Me/Other", known.asSequence()))
        // A renamed project is still the same app.
        val renamed = fakeApp("a", "A", "a.b", UpgradeCategory.OPEN_SOURCE).copy(repoSlug = "me/old", downloadUrl = "https://github.com/me/new/releases/download/1/a.apk")
        assertEquals("a", ReleaseLink.read("https://github.com/Me/New")?.listedIn(listOf(renamed))?.id)
        assertNull(ReleaseLink.read("https://github.com/me/ne")?.listedIn(listOf(renamed)))
        // The list shipped with the app can be read.
        val shipped = java.io.File("src/main/assets/known_apps.txt").readLines()
        assertTrue(shipped.size > 4000 && shipped.all { it.count { c -> c == '\t' } == 4 })
    }

    @Test
    fun sideloaded_takesAGithubProjectOnlyWithTheSameKey() = kotlinx.coroutines.runBlocking {
        fun repo(path: String, stars: Int) = app.handset.store.data.repo.WebApp(path.substringAfter('/'), "", "", "https://github.com/$path", stars)
        val apps = listOf(fileApp("com.openvuture.palvera", "Palvera") to "", fileApp("x.y", "Borealis!") to "", fileApp("io.github.me.tool", "Tool") to "")
        val asked = mutableListOf<String>()
        val answers = java.util.concurrent.ConcurrentHashMap<String, app.handset.store.data.repo.Lookup>()
        app.handset.store.data.repo.Sideloaded.onGithub(
            apps = apps,
            newest = { "2.0" to "$it/a.apk" },
            signersOf = { if ("open-vuture" in it || "/me/tool" in it) setOf(keyA) else setOf(keyB) },
            search = { asked += it; listOf(repo("big/palvera", 900), repo("open-vuture/palvera", 3), repo("other/borealis", 5)) },
            onAnswer = { file, answer -> answers[file.packageName] = answer },
        )
        assertEquals(listOf("\"Palvera\" OR \"Borealis\" OR \"Tool\" in:name"), asked)
        assertEquals(mapOf("com.openvuture.palvera" to "https://github.com/open-vuture/palvera", "io.github.me.tool" to "https://github.com/me/tool"), answers.mapNotNull { (pkg, answer) -> (answer as? app.handset.store.data.repo.Lookup.Found)?.let { pkg to it.source.url } }.toMap())
        assertEquals(app.handset.store.data.repo.Lookup.None, answers["x.y"])
        // GitHub refusing to answer is not the same as finding nothing.
        app.handset.store.data.repo.Sideloaded.onGithub(
            apps = apps,
            newest = { if ("palvera" in it) error("HTTP 429") else null },
            signersOf = { emptySet() },
            search = { listOf(repo("big/palvera", 900), repo("other/borealis", 5)) },
            onAnswer = { file, answer -> answers[file.packageName] = answer },
        )
        assertEquals(app.handset.store.data.repo.Lookup.Unreached, answers["com.openvuture.palvera"])
        assertEquals(app.handset.store.data.repo.Lookup.None, answers["x.y"])
        val page = """<a href="/a/b/releases/download/v2%2B1/b-arm64.apk">b</a><a href="/a/b/releases/download/v2%2B1/b-arm64.apk">b</a><a href="/a/b/archive/v2.zip">x</a>"""
        assertEquals(listOf("https://github.com/a/b/releases/download/v2%2B1/b-arm64.apk"), app.handset.store.data.repo.GithubPage.files(page).map { it.url })
    }

    @Test
    fun sideloaded_asksInFewSearches() {
        val apps = (1..13).map { fileApp("a.b$it", "Application $it") } + fileApp("a.short", "X")
        val asked = app.handset.store.data.repo.Sideloaded.questions(apps)
        assertEquals(4, asked.size)
        assertEquals(apps.size, asked.sumOf { it.second.size })
        assertTrue(asked.all { it.first.length <= 256 && it.first.split(" OR ").size <= 6 })
        assertEquals("", asked.last().first)
    }

    @Test
    fun updateSource_keepsToTheKeyOnThePhone() {
        val piko = fakeApp("twitter-morphe", "X Morphe", "com.twitter.android", UpgradeCategory.OPEN_SOURCE, TrustTier.UNOFFICIAL)
        val reseam = piko.copy(id = "twitter-reseam")
        val book = TrustBook(sequenceOf("twitter-morphe\t\t${keyA.take(12)}\tb", "twitter-reseam\t\t${keyB.take(12)}\tbc", "damaged line"))
        val builds = listOf(reseam, piko)
        fun pick(chosen: String?, phone: Set<String>) = updateSource(builds, chosen) { book.fits(it, phone) }?.id
        // A copy signed by Morphe is never offered the other maker's file, not even when that one was picked.
        assertEquals("twitter-morphe", pick(null, setOf(keyA)))
        assertEquals("twitter-morphe", pick("twitter-reseam", setOf(keyA)))
        assertEquals("twitter-reseam", pick(null, setOf(keyB)))
        assertNull(pick(null, setOf("c".repeat(64))))
        // With nothing known about the copy, the picked one counts.
        assertEquals("twitter-morphe", pick("twitter-morphe", emptySet()))
    }

    @Test
    fun trust_saysOnlyWhatWasChecked() {
        val official = fakeApp("a", "A", "a.b", UpgradeCategory.OPEN_SOURCE).copy(downloadUrl = "https://github.com/a/b/releases/download/1/a.apk")
        assertEquals(listOf("GitHub", "Official"), badgeWords(official, null))
        val clean = Trust(setOf("x"), signerOnRecord = true, noAds = true, noTrackers = true, adsBlocked = false, trackersBlocked = false)
        assertEquals(listOf("GitHub", "Official", "No ads", "No trackers"), badgeWords(official, clean))
        assertEquals(listOf("GitHub", "Community"), badgeWords(official.copy(summary = "A fork of Mihon"), null))
        val patched = official.copy(id = "a-morphe", trustTier = TrustTier.UNOFFICIAL, author = "A (Piko)")
        assertEquals(listOf("Morphe", "By Piko", "Ads blocked"), badgeWords(patched, clean.copy(noAds = false, noTrackers = false, adsBlocked = true)))
        // The list shipped with the app can be read, and nearly every build has its signer.
        val shipped = java.io.File("src/main/assets/trust.txt").readLines().map { it.split('\t') }
        assertTrue(shipped.size > 1200 && shipped.all { it.size == 4 })
        assertTrue(shipped.count { it[2].isNotEmpty() } > shipped.size * 9 / 10)
    }

    @Test
    fun feedbackMessage_carriesTopicAndCredit() {
        assertEquals("[Design] Bigger icons", feedbackMessage("Design", " Bigger icons ", "  "))
        assertEquals("[New app] Tool\nCredit: sam", feedbackMessage("New app", "Tool", " sam "))
    }

    @Test
    fun apkSigners_readsTheCertificateFromTheSigningBlock() {
        fun little(size: Int) = java.nio.ByteBuffer.allocate(size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        fun sized(vararg parts: ByteArray) = parts.fold(ByteArray(0)) { all, part -> all + little(4).putInt(part.size).array() + part }
        fun numbered(id: Int, body: ByteArray) = little(12).putLong(4L + body.size).putInt(id).array() + body
        val certificate = "certificate".encodeToByteArray()
        val signed = sized(ByteArray(9), sized(certificate), ByteArray(0))
        val block = numbered(0x42726577, ByteArray(30)) + numbered(0x7109871a, sized(sized(sized(signed, ByteArray(5), ByteArray(7)))))
        val wanted = java.security.MessageDigest.getInstance("SHA-256").digest(certificate).joinToString("") { "%02x".format(it) }
        assertEquals(setOf(wanted), app.handset.store.engine.ApkSigners.inBlock(block))
        assertEquals(emptySet<String>(), app.handset.store.engine.ApkSigners.inBlock(ByteArray(40)))
        val end = little(22).putInt(0x06054b50).apply { putInt(16, 1234) }.array()
        assertEquals(1234L, app.handset.store.engine.ApkSigners.directoryStart(ByteArray(50) + end))
        // A whole file, once small enough for one read and once with a block that starts before the first one.
        for ((contents, extra) in listOf(500 to 0, 90_000 to 40_000)) {
            val parts = numbered(0x42726577, ByteArray(extra)) + block
            val length = parts.size + 24L
            val signedBlock = little(8).putLong(length).array() + parts + little(8).putLong(length).array() + "APK Sig Block 42".encodeToByteArray()
            val directory = contents + signedBlock.size
            val listing = ByteArray(if (extra == 0) 100 else 60_000)
            val file = ByteArray(contents) + signedBlock + listing + little(22).putInt(0x06054b50).apply { putInt(16, directory) }.array()
            val read = app.handset.store.engine.ApkSigners.read(file.size.toLong()) { first, last -> file.copyOfRange(first.toInt(), last.toInt() + 1) }
            assertEquals(setOf(wanted), read)
        }
    }

    @Test
    fun fdroidRecipe_namesTheBuildForThisPhone() {
        val pages = app.handset.store.data.remote.FdroidPage
        fun recipe(vararg builds: Pair<String, String>, version: String = "2.0") =
            "AutoName: X\n\nBuilds:\n" + builds.withIndex().joinToString("\n") { (n, b) -> "  - versionName: ${b.first}\n    versionCode: ${n + 1}\n    build: ${b.second}\n" } +
                "\nCurrentVersion: $version\nCurrentVersionCode: 9\n# arm64 x86\n"
        fun newest(text: String, cpus: List<String>) = pages.newestBuilds(text, cpus).firstOrNull()?.takeIf { it.version == "2.0" }
        val one = newest(recipe("1.0" to "a", "'2.0'" to "b", "3.0-beta" to "c"), listOf("arm64-v8a"))!!
        assertEquals(listOf("X", "2.0", "2", "universal"), listOf(one.app, one.version, one.code, one.cpu))
        val split = recipe("2.0" to "include armeabi-v7a", "2.0" to "--target-platform=android-arm64", "2.0" to "x86", "2.0" to "x86_64")
        assertEquals("2" to "arm64-v8a", newest(split, listOf("arm64-v8a", "armeabi-v7a"))!!.let { it.code to it.cpu })
        assertEquals("1", newest(split, listOf("armeabi-v7a"))?.code)
        assertEquals("4", newest(split, listOf("x86_64"))?.code)
        // The current version may not be published yet, so the one before it is known too. Betas are not.
        val history = recipe("1.0" to "a", "1.9" to "b", "2.0-rc1" to "c", "2.0" to "d", "2.1" to "e")
        assertEquals(listOf("4", "2", "1"), pages.newestBuilds(history, listOf("arm64-v8a")).map { it.code })
        // Unclear or missing builds are left to F-Droid's own page.
        assertNull(newest(recipe("2.0" to "a", "2.0" to "b"), listOf("arm64-v8a")))
        assertNull(newest(recipe("1.0" to "a"), listOf("arm64-v8a")))
        assertNull(newest(recipe("2.0" to "x86_64"), listOf("arm64-v8a")))
        assertNull(newest(recipe("2.0" to "a\n    disable: broken"), listOf("arm64-v8a")))
        assertEquals("https://mirror.fcix.net/fdroid/repo/a_1.apk", pages.mirrorOf("https://f-droid.org/repo/a_1.apk"))
        assertEquals("", pages.mirrorOf("https://github.com/a/b/releases/download/1/a.apk"))
    }

    @Test
    fun firstAnswer_doesNotWaitForASlowSite() = kotlinx.coroutines.runBlocking {
        val pages = app.handset.store.data.remote.FdroidPage
        suspend fun slow(): String { kotlinx.coroutines.delay(5_000); return "page" }
        val started = System.currentTimeMillis()
        assertEquals("data", pages.firstAnswer(50, { slow() }, { "data" }))
        assertEquals("data", pages.firstAnswer(50, { error("502") }, { "data" }))
        var asked = false
        assertEquals("page", pages.firstAnswer(500, { "page" }, { asked = true; "data" }))
        assertNull(pages.firstAnswer<String>(500, { null }, { asked = true; "data" }))
        assertTrue(!asked)
        assertEquals("late", pages.firstAnswer(20, { kotlinx.coroutines.delay(100); "late" }, { null }))
        assertEquals("502", runCatching { pages.firstAnswer<String>(20, { error("502") }, { error("404") }) }.exceptionOrNull()?.message)
        assertTrue(System.currentTimeMillis() - started < 3_000)
    }

    @Test
    fun appsInText_findsWhatACommentRecommends() {
        val apps = HttpClientProvider.json.decodeFromString<List<CatalogAppRecord>>(java.io.File("src/main/assets/catalog.json").readText()).map {
            val tier = if (it.id.endsWith("-morphe") || it.id.endsWith("-reseam")) TrustTier.UNOFFICIAL else TrustTier.VERIFIED_SOURCE
            fakeApp(it.id, it.name, it.packageName, UpgradeCategory.OPEN_SOURCE, tier).copy(stars = it.stars, repoSlug = it.repo, downloadUrl = it.downloadUrl)
        }
        fun find(text: String) = app.handset.store.data.repo.AppsInText.find(text, apps)
        fun names(text: String) = find(text).map { it.app?.name ?: it.link?.project }
        val thread = names("My setup: newpipe for videos, Kvaesitso as launcher, Aegis for 2FA and Seal to download.")
        assertEquals(thread.toString(), 4, thread.size)
        assertEquals("NewPipe", thread[0])
        val links = find(
            "- [NewPipe](https://github.com/TeamNewPipe/NewPipe)\n- https://f-droid.org/packages/org.videolan.vlc/ (VLC)\n" +
                "- https://codeberg.org/nobody/unheard-of/releases\n- https://play.google.com/store/apps/details?id=org.thoughtcrime.securesms",
        )
        assertEquals(listOf("org.schabi.newpipe", "org.videolan.vlc", null, "org.thoughtcrime.securesms"), links.map { it.app?.packageName })
        assertEquals("nobody/unheard-of", links[2].link?.project)
        // AntennaPod's own releases hold no APK, so its F-Droid page stands in. A stranger's project of that name gets nothing.
        val onFdroid = apps.map { app -> if (app.id == "antennapod") app.copy(author = "AntennaPod") else app }
        assertEquals("de.danoeh.antennapod", ReleaseLink.read("https://github.com/AntennaPod/AntennaPod/releases")?.onFdroid(onFdroid)?.project)
        assertNull(ReleaseLink.read("https://github.com/someone/AntennaPod")?.onFdroid(onFdroid))
        assertNull(ReleaseLink.read("https://github.com/AntennaPod/AntennaPod/releases/tag/3.1")?.onFdroid(onFdroid))
        // Plain talk about music, notes and files names no app.
        assertEquals(emptyList<String>(), names("Music and Notes sync fine. My Files are in the Gallery, just seal the box, no signal here. Next, Package it. Grace. I keep Weather and Camera."))
        assertEquals(emptyList<String>(), names(""))
        assertTrue(find("CamScanner and Spotify are full of ads").isEmpty())
        val start = System.nanoTime()
        find("some long comment about nothing in particular ".repeat(440))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2_000)
    }

    @Test
    fun fdroidPage_givesTheFileForThisProcessor() {
        fun version(name: String, code: Int, cpus: List<String>, suggested: Boolean = false) =
            """<li class="package-version"><b>Version $name</b> ($code)${if (suggested) "<span class=\"suggested-badge\">" else ""}""" +
                cpus.joinToString("") { """<code class="package-nativecode">$it</code>""" } +
                """<a href="https://f-droid.org/repo/org.x_$code.apk"> Download APK </a></b> 47 MiB</li>"""
        val head = """<meta property="og:title" content="X &amp; Y | F-Droid - Free"><div class="new-in-version">New in version 2</div><div dir="auto">Faster<br>- Fixed &lt;b&gt;</div>"""
        val split = head + version("3-beta", 40, emptyList()) + version("2", 34, listOf("x86_64"), suggested = true) +
            version("2", 33, listOf("armeabi-v7a")) + version("2", 32, listOf("arm64-v8a")) + version("1", 20, emptyList())
        fun pick(page: String, vararg cpus: String) = app.handset.store.data.remote.FdroidPage.parse(page, cpus.toList())
        val arm = pick(split, "arm64-v8a", "armeabi-v7a", "armeabi")!!
        assertEquals("https://f-droid.org/repo/org.x_32.apk", arm.file.downloadUrl)
        assertEquals(listOf("X & Y", "47 MB", "2", "arm64-v8a"), listOf(arm.name, arm.sizeLabel, arm.file.versionTag, arm.file.abiMatch))
        assertTrue(arm.news, arm.news.startsWith("Faster\nFixed"))
        assertEquals("org.x_33.apk", pick(split, "armeabi-v7a")?.file?.assetName)
        // Nothing of version 2 runs here, so the newest version that does.
        assertEquals("org.x_20.apk", pick(split, "riscv64")?.file?.assetName)
        assertNull(pick(head + version("2", 34, listOf("x86_64"), suggested = true), "arm64-v8a"))
        assertNull(pick("", "arm64-v8a"))
        val izzy = """<META property="og:image" content="/fdroid/repo/org.x/icon.png" /><h2>Droid-ify</h2><div class="whatsnew"><p><b>WhatsNew:</b></p><p>Fixed:<br />
            |- Root</p></div>""".trimMargin() + listOf("2" to "x86_64", "2" to "arm64-v8a", "1" to "").withIndex().joinToString("") { (n, v) ->
            """<h4 class='toggle' toggle='pkg$n'>Version ${v.first} (2026-09-13)</h4><li>ABIs: ${v.second}</li><a class='paddedlink' href='/fdroid/repo/org.x_$n.apk'>Download</a>"""
        }
        val found = app.handset.store.data.remote.FdroidPage.parseIzzy(izzy, listOf("arm64-v8a"))!!
        assertEquals(listOf("Droid-ify", "2", "https://apt.izzysoft.de/fdroid/repo/org.x_1.apk"), listOf(found.name, found.file.versionTag, found.file.downloadUrl))
        assertEquals("https://apt.izzysoft.de/fdroid/repo/org.x/icon.png", found.icon)
        assertEquals("Fixed:\nRoot", found.news)
    }

    @Test
    fun swaps_putThePatchedCopyAndOurPicksFirst() {
        val scan = swapFinder.find(shared("com.intsig.camscanner", "CamScanner"), swapApps)
        assertEquals(listOf("camscanner-morphe"), scan.patched.map { it.id })
        assertEquals("oss-documentscanner", scan.others.first().id)
        // Reseam copies stay in the store, but a swap never offers one.
        val reseam = swapApps.filter { it.id.endsWith("-reseam") }
        assertTrue(reseam.isNotEmpty())
        assertTrue(reseam.none { app -> swapFinder.find(shared(app.packageName, app.name.substringBefore(" (")), swapApps).let { app in it.patched + it.others || app == it.listed } })
        val music = swapFinder.find(shared("com.spotify.music", "Spotify: Music and Podcasts", "MUSIC_AND_AUDIO"), swapApps)
        assertTrue(music.others.any { it.id == "bitchord" } || swapFinder.jobOf("bitchord", "BitChord", "A modern YouTube music client")?.job == "Music streaming")
        // An app we have never heard of is placed by what Play says about it.
        val unknown = swapFinder.find(shared("x.scan", "Super Scan", "PRODUCTIVITY", "Scan any document to PDF in seconds"), swapApps)
        assertEquals("Document scanner", unknown.job?.job)
        // Any calculator is matched by its name, whoever made it.
        for (app in listOf(shared("com.google.android.calculator", "Calculator", "TOOLS"), shared("x.calc", "CALCU™ Stylish Calculator", "TOOLS"))) {
            assertEquals(listOf("opencalc", "fossify-calculator-beta"), swapFinder.find(app, swapApps).others.take(2).map { it.id })
        }
        assertEquals("Private photo vault", swapFinder.jobFor(shared("x.lock", "Calculator Lock - Hide Photos", "TOOLS"))?.job)
        assertEquals("PDF reader", swapFinder.read("pdf", swapApps)?.name)
        assertNull(swapFinder.jobFor(shared("x.kids", "Kids Calculator Math Game", "GAME_EDUCATIONAL")))
        // Nothing in common at all gives an honest empty answer.
        assertTrue(swapFinder.find(shared("x.y", "Zzyx", "GAME_CASUAL", "Zzyx qwerty"), swapApps).isEmpty)
        // An app that is already open source is offered itself.
        assertEquals("signal-android", swapFinder.find(shared("org.thoughtcrime.securesms", "Signal"), swapApps).listed?.id)
    }

    private fun newApp(name: String, about: String) =
        fakeApp("new", name, "x.new", UpgradeCategory.OPEN_SOURCE, TrustTier.VERIFIED_SOURCE).copy(summary = about)

    @Test
    fun savingsCard_oneStyleForEveryApp() {
        val str = app.handset.store.data.model.HandsetStrings()
        fun card(cost: app.handset.store.data.repo.SavingsQuote?, original: app.handset.store.data.repo.Original?, trackers: Int?, patched: Boolean = false, blocks: BlockList? = null) =
            app.handset.store.ui.screens.savingOf(str, cost, original, trackers, patched, blocks)
        // Without a checked plan there is no money on the card, however much the other app sells.
        val evernote = requireNotNull(swapFinder.original("com.evernote"))
        val notes = requireNotNull(card(null, evernote, 5))
        assertNull(notes.amount)
        assertEquals("INSTEAD OF EVERNOTE", notes.title)
        assertEquals(listOf("Ads gone", "5 trackers gone", "Data sharing gone"), listOf(notes.big) + notes.chips)
        val yearly = app.handset.store.data.repo.SavingsQuote(1490.0, "", false, "YouTube Premium")
        val paid = requireNotNull(card(yearly, null, null))
        assertEquals(listOf("YOU SAVE", "%s a year"), listOf(paid.title, paid.big))
        assertTrue(paid.line, "YouTube Premium" in paid.line)
        // A patched copy says only what its own patches do.
        val blocks = BlockList(ads = listOf("a", "b"), trackers = listOf("c"), extras = listOf("Downloads"), more = 4)
        val free = requireNotNull(card(null, evernote, 5, true, blocks))
        assertNull(free.amount)
        assertEquals("BUILT IN", free.title)
        assertEquals(listOf("Ads gone", "Tracking blocked", "Downloads", "4 more changes"), listOf(free.big) + free.chips)
        assertNull(card(null, evernote, 5, patched = true))
        assertNull(card(null, null, null))
        // Every Reseam copy in the store has something to show.
        val shipped = HttpClientProvider.json.decodeFromString<Map<String, BlockList>>(java.io.File("src/main/assets/blocks.json").readText())
        assertEquals(emptyList<String>(), swapApps.map { it.id }.filter { it.endsWith("-reseam") && it !in shipped })
    }

    private val shippedPrices by lazy {
        HttpClientProvider.json.decodeFromString<Map<String, PriceEntry>>(java.io.File("src/main/assets/prices.json").readText())
    }

    @Test
    fun prices_areClaimedOnlyByAppsThatReplaceThePlan() {
        val ids = swapApps.mapTo(HashSet()) { it.id }
        assertEquals(emptyList<String>(), shippedPrices.values.flatMap { it.saves }.filter { it !in ids })
        assertEquals(emptyList<String>(), shippedPrices.filterValues { it.app.isEmpty() || it.currencies.isEmpty() }.keys.toList())
        val paid = shippedPrices.values.flatMapTo(HashSet()) { it.saves }
        // None of these gives what a paid plan sells, so none may show money.
        for (id in listOf("image-toolbox", "kodi", "instagram-morphe", "instagram-reseam", "jellyfin-android", "termux", "ente-photos", "signal-android", "fossify-contacts")) {
            assertFalse(id, id in paid)
        }
        assertEquals(listOf("adguard"), shippedPrices.filterValues { "rethink-app" in it.saves }.keys.toList())
        // Wrong originals must not come back either.
        fun insteadOf(id: String) = swapApps.first { it.id == id }.let { swapFinder.originalOf(it, swapFinder.jobOf(it.id, it.name, it.summary))?.first }
        assertNull(insteadOf("image-toolbox"))
        assertFalse("com.whatsapp" == insteadOf("rethink-app"))
    }

    @Test
    fun receipt_pricesALineOnlyForAnAppThatReplacesThePlan() {
        fun one(id: String, key: String?) = fakeApp(id, id, "x.$id", UpgradeCategory.SUBSCRIPTIONS_MEDIA, savingsKey = key)
        val apps = listOf(one("newpipe", "youtube"), one("metrolist", "yt_music"), one("spotube", "spotify"), one("image-toolbox", null))
        val receipt = ReceiptEngine.buildFromPlanApps(apps, shippedPrices, emptyMap(), "INR", includeUnofficial = true)
        // YouTube Premium includes music, so three music plans are not added up.
        assertEquals(139.0 * 12, receipt.totalSavedYearly, 0.01)
        assertEquals(2, receipt.lines.count { it.payoffText == "COUNTED ONCE" })
        assertNull(receipt.lines.first { it.appId == "image-toolbox" }.yearlySavings)
    }

    @Test
    fun jobs_onlyNameAppsAndPricesThatExist() {
        val jobs = HttpClientProvider.json.decodeFromString<List<app.handset.store.data.repo.SwapJob>>(java.io.File("src/main/assets/jobs.json").readText())
        val ids = swapApps.mapTo(HashSet()) { it.id }
        assertEquals(emptyList<String>(), jobs.flatMap { it.best + it.skip + it.partly }.filter { it !in ids })
        assertEquals("VPN", swapFinder.jobOf("nymvpn", "NymVPN", "Email-free VPN app")?.job)
        assertEquals(jobs.size, jobs.map { it.job }.toSet().size)
        // An app nobody has listed yet gets its place from its own words.
        assertEquals("com.spotify.music", swapFinder.originalOf(newApp("New Tunes", "Free music streaming from YouTube Music"), swapFinder.jobOf("new", "New Tunes", "Free music streaming from YouTube Music"))?.first)
        assertEquals("com.intsig.camscanner", swapFinder.originalOf(swapApps.first { it.id == "camscanner-morphe" }, null)?.first)
    }

    @Test
    fun playPage_givesOnlyWhatItSays() {
        val page = """<meta property="og:title" content="Strava: Run, Bike &amp; Walk - Apps on Google Play"><meta itemprop="description" content="Track runs">""" +
            """{"applicationCategory":"HEALTH_AND_FITNESS"} ["₹149.00 - ₹14,000.00 per item"] <span>Contains ads</span><span>In-app purchases</span> This app may share these data types with third parties"""
        val strava = app.handset.store.data.remote.PlayPage.parse("com.strava", page)!!
        assertEquals(listOf("Strava: Run, Bike & Walk", "HEALTH_AND_FITNESS"), listOf(strava.name, strava.genre))
        assertTrue(strava.ads && strava.sharesData)
        assertNull(app.handset.store.data.remote.PlayPage.parse("x", "<html>Not found</html>"))
    }

    @Test
    fun missingMicroG_isOfferedOnlyWhenThatExactOneIsMissing() {
        val photos = fakeApp("photos", "Photos", "a.photos", UpgradeCategory.PRIVACY, TrustTier.UNOFFICIAL).copy(needs = "app.revanced.android.gms")
        val seven = fakeApp("microg-7", "MicroG 7.6", "app.revanced.android.gms", UpgradeCategory.OPEN_SOURCE, TrustTier.VERIFIED_SOURCE)
        val eight = fakeApp("microg-re", "MicroG-RE", "app.morphe.android.gms", UpgradeCategory.OPEN_SOURCE, TrustTier.VERIFIED_SOURCE)
        val listed = listOf(photos, eight, seven)
        assertEquals("microg-7", app.handset.store.engine.missingHelper(photos, listed, setOf("app.morphe.android.gms"))?.id)
        assertNull(app.handset.store.engine.missingHelper(photos, listed, setOf("app.revanced.android.gms")))
        assertNull(app.handset.store.engine.missingHelper(photos.copy(needs = ""), listed, emptySet()))
    }

    @Test
    fun releaseNotes_loseTheirMarkup() {
        val notes = app.handset.store.data.repo.readableNotes(
            "## Fixed\n* **Login** works again ([#12](https://x.y/12)) (a1b2c3d4)\nAnko 43721177 defaced\n![shot](https://x.y/a.png)\n<br>\n**Full Changelog**: https://x.y\nhttps://x.y",
        )
        assertEquals("Fixed\nLogin works again (#12)\nAnko 43721177 defaced", notes.replace(Regex(" +\n"), "\n").trim())
    }

    @Test
    fun releaseNotes_areReadFromTheFeedAndTheChangelog() {
        fun entry(tag: String, html: String) = "<entry><link href=\"https://github.com/a/b/releases/tag/$tag\"/><content type=\"html\">$html</content></entry>"
        val feed = "<feed>" + entry("v1.2.3", "&lt;h2&gt;New&lt;/h2&gt;&lt;ul&gt;&lt;li&gt;Cats &amp;amp; dogs&lt;/li&gt;&lt;/ul&gt;") + entry("v1.2", "&lt;p&gt;Old&lt;/p&gt;") + entry("v1", "No content.")
        assertEquals("New\nCats & dogs", app.handset.store.data.repo.feedNotes(feed, "", "Latest"))
        assertEquals("Old", app.handset.store.data.repo.feedNotes(feed, "", "1.2"))
        assertEquals("", app.handset.store.data.repo.feedNotes(feed, "v1", "1.2"))
        assertEquals("", app.handset.store.data.repo.feedNotes("<feed></feed>", "", "1"))
        val log = "# Changelog\n\n## Unreleased\n- Soon\n\n## [2.0] - 2026-01-01\n### Added\n- Maps\n\n## 1.9\n- Fixes\n"
        assertEquals("Fixes", app.handset.store.data.repo.changelogNotes(log, "1.9"))
        assertEquals("", app.handset.store.data.repo.changelogNotes("Nothing here", "1.9"))
    }

    @Test
    fun forgeCard_prefersTheOpenBuild() {
        fun order(project: String, vararg files: String) = files.sortedBy { CatalogRepository.flavorRank(it, project) }
        assertEquals("app-foss-arm64.apk", order("app", "app-gplay-universal.apk", "app-arm64.apk", "app-foss-arm64.apk").first())
        assertEquals("Molly-FOSS.apk", order("Molly", "Molly-gms.apk", "Molly-FOSS.apk").first())
        assertEquals(listOf("x-arm64.apk", "x-fdroid.apk", "x-play-release.apk"), order("x", "x-play-release.apk", "x-fdroid.apk", "x-arm64.apk"))
        // The project's own name says nothing about the build.
        assertEquals(1, CatalogRepository.flavorRank("GooglePlayTool-1.0.apk", "GooglePlayTool"))
    }

    @Test
    fun installOrder_startsWithWhatIsMissing() {
        fun app(id: String, pkg: String, needs: String = "") =
            fakeApp(id, id, pkg, UpgradeCategory.OPEN_SOURCE, TrustTier.VERIFIED_SOURCE).copy(needs = needs)
        val microg = app("microg", "app.gms")
        val apps = listOf(app("notes", "a"), app("youtube", "b", needs = "app.gms"), app("music", "c", needs = "app.gms"))
        fun order(installed: Set<String>, picked: List<HandsetAppItem> = apps) =
            app.handset.store.engine.withHelpersFirst(picked, apps + microg, installed).map { it.id }
        assertEquals(listOf("microg", "notes", "youtube", "music"), order(emptySet()))
        assertEquals(listOf("notes", "youtube", "music"), order(setOf("app.gms")))
        assertEquals(listOf("microg", "notes", "youtube", "music"), order(emptySet(), apps + microg))
    }

    @Test
    fun projectLink_namesTheRightSite() {
        val app = fakeApp("a", "A", "a", UpgradeCategory.OPEN_SOURCE, TrustTier.VERIFIED_SOURCE).copy(repoSlug = "comaps/comaps", downloadUrl = "#")
        assertEquals("https://github.com/comaps/comaps", app.projectUrl)
        assertEquals("https://codeberg.org/comaps/comaps", app.copy(downloadUrl = "https://codeberg.org/comaps/comaps/x.apk").projectUrl)
        // Files on the maker's own server say nothing about the project.
        assertEquals("https://gitlab.com/CoMaps/comaps", app.copy(page = "https://gitlab.com/CoMaps/comaps", downloadUrl = "https://files.example.org/x.apk").projectUrl)
        assertEquals("https://github.com/comaps/comaps", app.copy(page = "https://example.org/").projectUrl)
        assertEquals("", app.copy(repoSlug = "").projectUrl)
    }

    @Test
    fun redditShare_isSeenAsALinkWithoutWords() {
        val text = app.handset.store.data.repo.AppsInText
        listOf(
            "https://www.reddit.com/r/androidapps/s/AbC123", "Best apps?\nhttps://reddit.com/r/a/comments/1abc/title/xyz/?utm_source=share",
            "https://redd.it/1abc",
        ).forEach { assertTrue(it, text.isFromReddit(it)) }
        listOf("NewPipe and Aegis", "https://notreddit.com/r/a", "https://github.com/a/reddit.com").forEach { assertFalse(it, text.isFromReddit(it)) }
        val copied = text.withoutReddit("Try NewPipe, see https://www.reddit.com/r/a/s/x and https://github.com/a/b")
        assertFalse(text.isFromReddit(copied))
        assertTrue("NewPipe" in copied && "https://github.com/a/b" in copied)
    }

    @Test
    fun redditAddress_namesThePostOrTheComment() {
        val reddit = app.handset.store.data.repo.RedditThread
        fun of(url: String) = reddit.address(url)?.let { it.path to it.comment }
        assertEquals("/r/fossdroid/comments/1abc/best_apps" to "", of("https://www.reddit.com/r/fossdroid/comments/1abc/best_apps/?utm_source=share&share_id=x"))
        assertEquals("/r/fossdroid/comments/1abc/best_apps/k9xyz" to "k9xyz", of("https://old.reddit.com/r/fossdroid/comments/1abc/best_apps/k9xyz/"))
        assertEquals("/r/fossdroid/comments/1abc/comment/k9xyz" to "k9xyz", of("https://www.reddit.com/r/fossdroid/comments/1abc/comment/k9xyz/"))
        assertEquals("/comments/1abc" to "", of("https://redd.it/1abc"))
        listOf(
            "https://www.reddit.com/r/fossdroid/s/AbC123", "https://www.reddit.com/r/fossdroid/", "https://i.redd.it/pic.png",
            "https://reddit.com.example.org/r/a/comments/1abc/x/", "https://example.org/comments/1abc", "not a link",
        ).forEach { assertNull(it, of(it)) }
    }

    @Test
    fun redditPage_givesOnlyTheWordsThatWereShared() {
        val reddit = app.handset.store.data.repo.RedditThread
        fun comment(id: String, body: String, replies: String = "\"\"") = """{"kind":"t1","data":{"id":"$id","body":"$body","replies":$replies}}"""
        fun listing(vararg items: String) = """{"kind":"Listing","data":{"children":[${items.joinToString(",")}]}}"""
        val post = """{"kind":"t3","data":{"id":"1abc","title":"Best apps?","selftext":"I use Aegis","url":"https://www.reddit.com/r/a/comments/1abc/x/"}}"""
        val meant = comment("two", "[Seal](https://github.com/JunkFood02/Seal) and NewPipe", listing(comment("sub", "Also Kvaesitso", listing(comment("deep", "Far below")))))
        val page = kotlinx.serialization.json.Json.parseToJsonElement(
            "[${listing(post)},${listing(comment("one", "AntennaPod", listing(meant)), comment("three", "[deleted]"), """{"kind":"more","data":{"id":"m","count":4}}""")}]",
        )
        val one = reddit.words(page, "two")!!
        assertEquals("[Seal](https://github.com/JunkFood02/Seal) and NewPipe\n\nAlso Kvaesitso", one)
        assertEquals(listOf("https://github.com/JunkFood02/Seal"), ReleaseLink.findAll(one).map { it.first })
        assertEquals("Best apps?\n\nI use Aegis\n\n \n\nAntennaPod".replace("\n\n \n\n", "\n\n"), reddit.words(page, "")!!.replace(Regex("\n\\s*\n"), "\n\n"))
        assertNull(reddit.words(page, "gone"))
        assertNull(reddit.words(kotlinx.serialization.json.Json.parseToJsonElement("""{"error":403}"""), ""))
        assertNull(reddit.words(kotlinx.serialization.json.Json.parseToJsonElement("[]"), ""))
        assertEquals("", reddit.words(kotlinx.serialization.json.Json.parseToJsonElement("[${listing()},${listing(comment("x", "[removed]"))}]"), "x"))
    }

    @Test
    fun webPageApps_extractsArticleLinksAcrossPlatforms() {
        val web = app.handset.store.data.repo.WebPageApps
        assertEquals(
            "https://itsfoss.com/open-source-android-apps/",
            web.findUrl("Check out this guide: https://itsfoss.com/open-source-android-apps/."),
        )
        listOf(
            "https://www.reddit.com/r/fossdroid/s/AbC123",
            "https://github.com/TeamNewPipe/NewPipe",
            "https://play.google.com/store/apps/details?id=org.videolan.vlc",
            "http://127.0.0.1:8080/admin",
            "http://localhost/test",
            "https://192.168.1.1/blog",
        ).forEach { assertNull(it, web.findUrl(it)) }

        val html = """
            <html>
              <head><meta property="og:title" content="Top FOSS &amp; Useful Android Apps"></head>
              <body>
                <nav><a href="https://github.com/ignored/navbar-repo">Nav Link</a></nav>
                <article>
                  <script>var ignored = "https://github.com/bad/script";</script>
                  <p>Start with <a href="https://www.google.com/url?q=https%3A%2F%2Fgithub.com%2FTeamNewPipe%2FNewPipe">NewPipe</a> for videos.</p>
                  <p>Install <a href="https://gitlab.com/AuroraOSS/AuroraStore/-/releases">Aurora Store</a> and <a href="https://f-droid.org/packages/org.videolan.vlc">VLC</a>.</p>
                  <p>Or replace <a href="https://l.facebook.com/l.php?u=https%3A%2F%2Fplay.google.com%2Fstore%2Fapps%2Fdetails%3Fid%3Dcom.intsig.camscanner">CamScanner</a>.</p>
                  <p>Plus <a href="https://codeberg.org/unlisted/tool/releases">Unlisted Tool</a>.</p>
                </article>
              </body>
            </html>
        """.trimIndent()
        val parsed = web.extract(html, "https://blog.example.org/foss-apps")
        assertEquals("Top FOSS & Useful Android Apps", parsed.title)
        assertEquals("blog.example.org", parsed.host)
        assertFalse("navbar-repo" in parsed.text)
        assertFalse("bad/script" in parsed.text)

        val appsWithRepos = HttpClientProvider.json.decodeFromString<List<CatalogAppRecord>>(java.io.File("src/main/assets/catalog.json").readText()).map {
            val tier = if (it.id.endsWith("-morphe") || it.id.endsWith("-reseam")) TrustTier.UNOFFICIAL else TrustTier.VERIFIED_SOURCE
            fakeApp(it.id, it.name, it.packageName, UpgradeCategory.OPEN_SOURCE, tier).copy(summary = it.description, stars = it.stars, repoSlug = it.repo, downloadUrl = it.downloadUrl)
        }
        val found = app.handset.store.data.repo.AppsInText.find(parsed.text, appsWithRepos, swapFinder)
        assertEquals(listOf("newpipe", "aurora-store", "vlc", "camscanner-morphe", "radar:unlisted/tool"), found.map { it.id })
        assertEquals("GitHub", found[0].via)
        assertEquals("F-Droid", found[2].via)
        assertEquals("Instead of CamScanner", found[3].via)
        assertEquals("Codeberg", found[4].via)
    }

    @Test
    fun playApps_installFromPlayAndLiveInRadarOnly() {
        val radar = app.handset.store.data.radar.RadarRepository
        val page = "https://play.google.com/store/apps/details?id=org.Example.App&hl=en&gl=US"
        assertEquals(app.handset.store.data.radar.RadarSourceKind.PLAY, radar.detectKind(page))
        assertEquals("play:org.Example.App", radar.parseSlug(page))
        val link = ReleaseLink(LinkHost.PLAY, "org.Example.App")
        // The same package on F-Droid is signed with another key, so the two must stay apart.
        assertEquals("radar:play:org.example.app", link.id)
        assertTrue(link.id != ReleaseLink(LinkHost.FDROID, "org.Example.App").id)
        assertNull(ReleaseLink.read(page))
        assertEquals("play:org.Example.App", radar.parseSlug(link.source))

        val free = com.aurora.gplayapi.model.App(
            packageName = "org.example.app", displayName = "Example", versionName = "2.1", versionCode = 21, isFree = true, size = 5L * 1024 * 1024,
            fileList = listOf(com.aurora.gplayapi.model.AppFile(name = "base.apk")),
        )
        fun refusal(one: com.aurora.gplayapi.model.App) = app.handset.store.data.remote.PlayOffer(one).refusal
        assertNull(refusal(free))
        assertEquals(app.handset.store.data.repo.PlayRefusal.PAID, refusal(free.copy(isFree = false)))
        // An app from another country installs like any other.
        val abroad = app.handset.store.data.remote.PlayOffer(free.copy(restriction = com.aurora.gplayapi.model.Restriction.UNAVAILABLE_COUNTRY))
        assertEquals(null to null, abroad.refusal to abroad.caution)
        val tablet = app.handset.store.data.remote.PlayOffer(free, asTablet = true)
        assertEquals(null to app.handset.store.data.repo.PlayRefusal.DEVICE, tablet.refusal to tablet.caution)
        assertNull(app.handset.store.data.remote.PlayOffer(free).caution)
        // Play sends no version for an app it will not give this phone.
        assertEquals(app.handset.store.data.repo.PlayRefusal.DEVICE, refusal(free.copy(versionCode = 0, restriction = com.aurora.gplayapi.model.Restriction.UNAVAILABLE_DEVICE_HARDWARE)))
        for (language in listOf("en", "ja")) assertEquals(app.handset.store.data.repo.PlayRefusal.entries.size, app.handset.store.data.model.LanguageCatalog.stringsFor(language).playRefused.size)
        val refused = app.handset.store.data.repo.FoundApp(null, link, "Google Play", app.handset.store.data.repo.PlayApp("org.Example.App", "Example", refusal = app.handset.store.data.repo.PlayRefusal.DEVICE))
        val open = refused.from(ReleaseLink(LinkHost.FDROID, "org.Example.App"))
        assertEquals(listOf("radar:org.example.app", "Example", "F-Droid", "true"), listOf(open.id, open.name, open.via, "${open.play?.canInstall}"))
        fun canInstall(one: com.aurora.gplayapi.model.App) = app.handset.store.data.remote.PlayOffer(one).canInstall
        assertTrue(canInstall(free))
        assertFalse(canInstall(free.copy(isFree = false)))
        assertFalse(canInstall(free.copy(isFree = false, restriction = com.aurora.gplayapi.model.Restriction.UNAVAILABLE_COUNTRY)))
        assertFalse(canInstall(free.copy(restriction = com.aurora.gplayapi.model.Restriction.UNAVAILABLE_REMOVED)))
        assertFalse(canInstall(free.copy(fileList = listOf(com.aurora.gplayapi.model.AppFile(type = com.aurora.gplayapi.model.AppFile.Type.OBB)))))
        val entry = app.handset.store.data.remote.PlayOffer(free).entry
        assertEquals(listOf("radar:play:org.example.app", "2.1", "5.0 MB"), listOf(entry.id, entry.latestVersion, entry.sizeLabel))

        val waiting = app.handset.store.engine.WaitingApp(link.id, "Example", packageName = "org.Example.App", link = link)
        assertEquals(listOf(waiting), app.handset.store.engine.WifiQueue.decode(app.handset.store.engine.WifiQueue.encode(listOf(waiting))))
        assertEquals("Example", waiting.playApp()?.name)

        // Play sends a language file for each language Google thinks the phone could want.
        assertEquals(
            listOf("base.apk", "config.arm64_v8a.apk", "config.xxhdpi.apk", "config.hi.apk"),
            app.handset.store.engine.SplitArchiveEngine.select(
                listOf("config.bn.apk", "base.apk", "config.arm64_v8a.apk", "config.en.apk", "config.hi.apk", "config.xxhdpi.apk"),
                listOf("arm64-v8a"), 480, listOf("hi"),
            ),
        )
    }

    @Test
    fun paidPlayApp_hasAnotherFreeAnswer() {
        val answers = swapFinder.find(app.handset.store.data.repo.SharedApp("com.flyersoft.moonreaderp", "Moon+ Reader Pro"), swapApps).others
        assertTrue("${answers.map { it.id }}", answers.size > 1 && answers.none { it.trustTier == TrustTier.UNOFFICIAL })
    }

    @Test
    fun article_listsEveryPlayLink() {
        fun play(pkg: String) = "https://play.google.com/store/apps/details?id=$pkg"
        fun find(text: String) = app.handset.store.data.repo.AppsInText.find(text, swapApps, swapFinder)
        val found = find("One ${play("org.example.unheard_of")} two ${play("com.spotify.music")} three ${play("org.schabi.newpipe")} again ${play("org.example.unheard_of")} four ${play("com.example.second.android")}")
        assertEquals(4, found.size)
        assertEquals("radar:play:org.example.unheard_of" to "Unheard of", found[0].id to found[0].play?.name)
        assertEquals("Instead of Spotify", found[1].via)
        assertEquals("Second", found[3].play?.name)
        // Two apps with one and the same swap: the second still shows.
        val swap = found[1].app!!
        assertEquals(2, find("${play("com.spotify.music")} and ${play(swap.packageName + ".x")}").size)
        val named = find("${swap.name.removeSuffix("*")} is nice. ".repeat(2) + play("com.spotify.music"))
        assertTrue("${named.map { it.id }}", named.isNotEmpty())
        // Shops wrap the store's address in their own.
        val html = """<article>${"Words. ".repeat(40)}<a href="https://go.example.com/?id=9&url=https%3A%2F%2Fplay.google.com%2Fstore%2Fapps%2Fdetails%3Fid%3Dorg.example.wrapped">Get it</a></article>"""
        // Many draw the button from a script.
        val widget = """<article>${"Words. ".repeat(40)}<script>w="&lt;a href=\\&quot;https:\\/\\/play.google.com\\/store\\/apps\\/details?id=org.example.scripted\\&quot;"</script><div data-app="https://play.google.com/store/apps/details?hl=en&amp;id=org.example.attribute">x</div></article>"""
        assertEquals(listOf("radar:play:org.example.scripted", "radar:play:org.example.attribute"), find(app.handset.store.data.repo.WebPageApps.extract(widget, "https://blog.example.org/a").text).map { it.id })
        // The same app by its project and by Play is one row.
        assertEquals(1, find("Get it from https://github.com/example/keepnotes or ${play("org.example.keepnotes")}").size)
        assertEquals(listOf("radar:play:org.example.wrapped"), find(app.handset.store.data.repo.WebPageApps.extract(html, "https://blog.example.org/a").text).map { it.id })
    }

    @Test
    fun article_findsPaidAppsNamedWithoutALink() {
        fun via(text: String) = app.handset.store.data.repo.AppsInText.find(text, swapApps, swapFinder).associate { it.via to it.app?.name }
        val filler = "Every phone needs a few good tools and we tried many of them. ".repeat(40)
        val found = via("Best apps. Spotify streams songs. $filler Duolingo teaches words. Share on Facebook, GitHub, Google Play. We play Music.")
        assertTrue("$found", "Instead of Spotify" in found && "Instead of Duolingo" in found)
        assertTrue("$found", found.keys.none { "Facebook" in it || "GitHub" in it || "Google Play" in it || "Music" in it })
        // In a comment, a paid app is the one somebody left.
        assertEquals(emptyMap<String, String?>(), via("I stopped paying for Spotify last year."))
    }

    @Test
    fun webPage_neverContactsAPrivateAddress() {
        val web = app.handset.store.data.repo.WebPageApps
        listOf("https://example.org/a", "http://example.org", "https://93.184.216.34/", "https://[2606:4700::1111]/").forEach { assertTrue(it, web.isPublicWebUrl(it)) }
        listOf(
            "https://192.168.1.1/", "https://10.0.0.1/", "https://127.0.0.1/", "https://169.254.169.254/", "https://0.0.0.0/", "https://[::1]/",
            "https://[fd00::1]/", "https://[fe80::1]/", "https://[::ffff:192.168.1.1]/", "https://localhost./", "https://printer.local/", "file:///etc/hosts", "nonsense",
        ).forEach { assertFalse(it, web.isPublicWebUrl(it)) }
        fun ip(text: String) = java.net.InetAddress.getByName(text)
        assertEquals(1, web.publicOnly("a.org", listOf(ip("93.184.216.34"))).size)
        assertTrue(runCatching { web.publicOnly("a.org", listOf(ip("93.184.216.34"), ip("192.168.0.1"))) }.isFailure)

        // A site that answers each address with the next one, and no real network.
        fun visit(vararg steps: Pair<String, String>): Pair<Boolean, List<String>> {
            val asked = mutableListOf<String>()
            val client = okhttp3.OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
                val url = chain.request().url.toString().also(asked::add)
                val next = steps.toMap()[url]
                okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).message("")
                    .code(if (next == null) 200 else 302).apply { if (next != null) header("Location", next) }.build()
            }.build()
            return runCatching { web.open("https://a.org/", client).close() }.isSuccess to asked
        }
        assertEquals(true to listOf("https://a.org/", "https://a.org/list", "https://b.org/x"), visit("https://a.org/" to "/list", "https://a.org/list" to "https://b.org/x"))
        assertEquals(false to listOf("https://a.org/"), visit("https://a.org/" to "https://192.168.1.1/reboot"))
        assertEquals(false to 6, visit("https://a.org/" to "https://a.org/").let { it.first to it.second.size })
    }

    @Test
    fun webPage_readsTheStoryAndNotATeaser() {
        fun page(html: String) = app.handset.store.data.repo.WebPageApps.extract(html, "https://example.org/best").text
        val story = "Aegis keeps your codes. ".repeat(30)
        assertTrue("Aegis" in page("<main><article>${"Teaser. ".repeat(30)}</article><article>$story</article></main>"))
        assertTrue("Aegis" in page("<main><article>${"Teaser. ".repeat(30)}</article>${"<p>$story</p>".repeat(4)}</main>"))
        // Long lists are read to the end.
        assertTrue(page("<article>${"word ".repeat(12_000)} NewPipe</article>").endsWith("NewPipe"))
    }

    @Test
    fun linkSetup_makesOwnersLetGoFirst() {
        val sites = listOf(
            app.handset.store.engine.LinkSite(listOf("github.com", "gitlab.com"), true, null, ""),
            app.handset.store.engine.LinkSite(listOf("play.google.com"), false, "com.android.vending", "Google Play"),
        )
        assertEquals(
            listOf(
                "pm set-app-links-allowed --user 0 --package com.android.vending false",
                "pm set-app-links-allowed --user 0 --package me true",
                "pm set-app-links-user-selection --user 0 --package me true github.com gitlab.com play.google.com",
            ),
            app.handset.store.engine.LinkSetup.commands(sites, "me", 0).map { it.joinToString(" ") },
        )
    }

    @Test
    fun wifiQueue_survivesARestart() {
        val items = listOf(
            app.handset.store.engine.WaitingApp("newpipe", "NewPipe", packageName = "org.schabi.newpipe"),
            app.handset.store.engine.WaitingApp.of(ReleaseLink(LinkHost.GITLAB, "a/b/c", "v1", "x = 1.apk")).copy(file = "/nowhere/x.apk"),
        )
        val queue = app.handset.store.engine.WifiQueue
        assertEquals(items, queue.decode(queue.encode(items)))
        assertNull(items[1].ready())
        assertEquals(emptyList<Any>(), queue.decode(""))
        assertEquals(emptyList<Any>(), queue.decode("{broken"))
    }

    @Test
    fun repositoryLinks_areReadStrictly() {
        val repo = app.handset.store.data.remote.RepoIndex
        val key = "3bf0d6abfeae2f401707b6d966be743bf0eee49c2561b9ba39073711f628937a"
        val izzy = repo.read("fdroidrepos://apt.izzysoft.de/fdroid/repo/?fingerprint=${key.uppercase()}")!!
        assertEquals("https://apt.izzysoft.de/fdroid/repo", izzy.url)
        assertEquals(key, izzy.fingerprint)
        assertEquals("https://example.org:8443/repo", repo.read("fdroidrepo://example.org:8443/repo")?.url)
        listOf(
            "https://apt.izzysoft.de/fdroid/repo", "fdroidrepos://user@x.org/repo", "fdroidrepos://x.org/../repo",
            "fdroidrepos://x.org/repo?fingerprint=123", "fdroidrepos://localhost/repo", "fdroidrepos:///repo",
        ).forEach { assertNull(it, repo.read(it)) }
    }

    @Test
    fun repositoryList_offersOnlyWhatRunsHere() {
        fun release(code: Int, cpu: String, sdk: Int = 21, channel: String = "") =
            """"$code$cpu":{"file":{"name":"/a_$code$cpu.apk","size":5},"manifest":{"versionName":"$code","versionCode":$code,"nativecode":[${if (cpu.isEmpty()) "" else "\"$cpu\""}],"usesSdk":{"minSdkVersion":$sdk},"signer":{"sha256":["ff"]}},"releaseChannels":[$channel],"added":1}"""
        val list = """{"repo":{"name":{"en-US":"Test"},"address":"x"},"packages":{
            "org.a":{"metadata":{"name":{"en-US":"A"},"summary":{"en-US":"s"},"icon":{"en-US":{"name":"/i.png"}},"lastUpdated":1},"versions":{
                ${release(9, "arm64-v8a", channel = "\"Beta\"")},${release(8, "", sdk = 99)},${release(7, "x86_64")},${release(6, "armeabi-v7a")},${release(6, "arm64-v8a")}}},
            "org.b":{"metadata":{"lastUpdated":5},"versions":{${release(1, "")}}},
            "org.c":{"metadata":{},"versions":{${release(1, "x86")}}}}}"""
        val repo = app.handset.store.data.remote.RepoIndex.parse(list.byteInputStream(), "https://x.org/repo", listOf("arm64-v8a", "armeabi-v7a"), 35)
        assertEquals("Test", repo.name)
        assertEquals(listOf("org.b", "A"), repo.apps.map { it.name })
        assertEquals("https://x.org/repo/a_6arm64-v8a.apk", repo.apps[1].file.downloadUrl)
        assertEquals("https://x.org/repo/i.png", repo.apps[1].icon)
        assertEquals("ff", repo.apps[1].signer)
    }

    @Test
    fun webSearch_readsBothPlaces() {
        val fdroid = app.handset.store.data.repo.WebSearch.readFdroid("""{"apps":[{"name":"A","summary":"s","icon":"i","url":"https://f-droid.org/en/packages/a"}]}""")
        val github = app.handset.store.data.repo.WebSearch.readGithub("""{"total_count":1,"items":[{"name":"b","description":null,"html_url":"https://github.com/a/b","stargazers_count":1500,"owner":{"avatar_url":"x"}}]}""")
        assertEquals("A", fdroid.single().name)
        assertEquals(1500, github.single().stars)
        assertEquals(listOf("940", "1.5k", "2k", "98k"), listOf(940, 1500, 2000, 98000).map({ app.handset.store.ui.screens.shortCount(it) }))
    }

    @Test
    fun pmInstall_abandonsTheSessionWhenAPartFails() {
        fun run(failOn: String): Pair<String, List<String>> {
            val asked = mutableListOf<String>()
            val result = app.handset.store.engine.PmInstaller { argv, input ->
                input?.close()
                asked += argv[1]
                if (argv[1] == failOn) 1 to "Failure" else 0 to if (argv[1] == "install-create") "Success: created install session [42]" else "Success"
            }.install(listOf(3L, 4L)) { ByteArray(3).inputStream() }
            return result to asked
        }
        assertEquals("" to listOf("install-create", "install-write", "install-write", "install-commit"), run("none"))
        assertEquals("Failure" to listOf("install-create", "install-write", "install-abandon"), run("install-write"))
        assertEquals("Failure" to listOf("install-create", "install-write", "install-write", "install-commit", "install-abandon"), run("install-commit"))
    }

    @Test
    fun cartridgesWrittenForOlderVersions_stillRead() {
        val app = HttpClientProvider.json.decodeFromString<CatalogAppRecord>(
            """{"id":"a","description":"text","downloadUrl":"https://e.org/a.apk","packageName":"a.b","repoUrl":"https://github.com/x/y"}""",
        )
        assertEquals(listOf("text", "https://e.org/a.apk", "a.b", "https://github.com/x/y"), listOf(app.description, app.downloadUrl, app.packageName, app.officialSite))
    }

    @Test
    fun bundledCatalog_hasLinksAndTheRightPackages() {
        val apps = HttpClientProvider.json.decodeFromString<List<CatalogAppRecord>>(java.io.File("src/main/assets/catalog.json").readText())
        assertEquals(emptyList<String>(), apps.filter { !it.downloadUrl.startsWith("https://") }.map { it.id })
        assertEquals(emptyList<String>(), apps.filter { it.id.endsWith("-reseam") && it.packageName.isBlank() }.map { it.id })
        assertEquals("de.tutao.tutanota", apps.first { it.id == "tutanota" }.packageName)
    }

    @Test
    fun installCacheKey_sanitizesSlashes_andFixedPackageNamesMatch() {
        assertEquals("radar_imranr98_obtainium", ApkDownloadManager.cacheKey("radar:imranr98/obtainium"))
        assertEquals("radar_FossifyOrg_File-Manager", ApkDownloadManager.cacheKey("radar:FossifyOrg/File-Manager"))

        val parsed = HttpClientProvider.json.decodeFromString<List<CatalogAppRecord>>(
            java.io.File("src/main/assets/catalog.json").readText(),
        ).associateBy { it.id }

        assertEquals("me.rerere.rikkahub", parsed["rikkahub"]?.packageName)
        assertEquals("org.fossify.filemanager", parsed["fossify-file-manager"]?.packageName)
        assertEquals("dev.patrickgold.florisboard", parsed["florisboard"]?.packageName)
        assertEquals("com.donnnno.arcticons", parsed["arcticons"]?.packageName)
    }

    @Test
    fun abiSelection_respectsPreferenceAndDeviceRecommendation() {
        assertEquals(AbiChoice.ARM64, AbiChoice.recommendedForDevice(listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals(AbiChoice.ARMV7, AbiChoice.recommendedForDevice(listOf("armeabi-v7a")))
        assertEquals(AbiChoice.X86_64, AbiChoice.recommendedForDevice(listOf("x86_64")))
        assertEquals(AbiChoice.UNIVERSAL, AbiChoice.recommendedForDevice(emptyList()))

        val assets = listOf(
            CatalogRepository.CandidateAsset("app-armeabi-v7a.apk", 10L, "https://example.com/v7.apk"),
            CatalogRepository.CandidateAsset("app-arm64-v8a.apk", 12L, "https://example.com/v8.apk"),
            CatalogRepository.CandidateAsset("app-universal.apk", 18L, "https://example.com/uni.apk"),
        )
        assertEquals(
            "app-universal.apk",
            CatalogRepository.selectBestApkAsset(assets, "apk", AbiChoice.UNIVERSAL, listOf("arm64-v8a"))?.name,
        )
        assertEquals(
            "app-armeabi-v7a.apk",
            CatalogRepository.selectBestApkAsset(assets, "apk", AbiChoice.ARMV7, listOf("arm64-v8a"))?.name,
        )
        assertEquals(
            "app-arm64-v8a.apk",
            CatalogRepository.selectBestApkAsset(assets, "apk", AbiChoice.AUTO, listOf("arm64-v8a", "armeabi-v7a"))?.name,
        )

        val ranked = CatalogRepository.rankApkAssets(assets, "apk", AbiChoice.AUTO, listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals(3, ranked.size)
        assertEquals("arm64-v8a", ranked.first().abiLabel)
        assertEquals(setOf("arm64-v8a", "armeabi-v7a", "universal"), ranked.map { it.abiLabel }.toSet())
    }

    @Test
    fun licenses_keepEveryWordAndFitAPhone() {
        val words = Regex("\\s+")
        listOf("NOTICE", "LICENSE").forEach { name ->
            val text = java.io.File("../$name").readText()
            val shown = app.handset.store.ui.screens.licenseParts(text)
            assertEquals(text.trim().split(words).filterNot { word -> word.length > 9 && word.all { it == '-' } }, shown.flatMap { it.split(words) })
        }
        val notice = java.io.File("../NOTICE").readText()
        listOf("Google Inc.", "QOS.ch", "RikkaW", "Copyright 2025 Kyant", "APACHE LICENSE", "SIL OPEN FONT LICENSE").forEach { assertTrue(it, it in notice) }
        val parts = app.handset.store.ui.screens.licenseParts(notice)
        val retired = parts.indexOfFirst { it.startsWith("Retired: catalog data up to version 2.0.3, and early inspiration\n") }
        assertTrue("after every other credit", retired > parts.indexOfFirst { it.startsWith("Bundled fonts") })
        assertEquals(listOf("One\nhttps://a.test"), app.handset.store.ui.screens.licenseParts("One\n    https://a.test\n"))
    }

    @Test
    fun everyCredit_hasAPersonAndAnIdea() {
        val people = HttpClientProvider.json.decodeFromString<List<app.handset.store.data.repo.Credit>>(java.io.File("src/main/assets/credits.json").readText())
        assertTrue(people.isNotEmpty() && people.all { (it.name.isNotBlank() || it.device.isNotBlank()) && it.idea.isNotBlank() })
        assertEquals(people.size, people.toSet().size)
    }

    @Test
    fun appsTheStoreHas_areFoundFromTheirLink() {
        val aegis = fakeApp("aegis", "Aegis", "com.beem.aegis", UpgradeCategory.entries.first()).copy(page = "https://github.com/Beem/Aegis")
        val followed = aegis.copy(id = "radar:github:o/r", packageName = "org.o.r", page = "https://github.com/o/r")
        fun found(link: String, pkg: String = "") = LinkPreview.listed(link, pkg, listOf(followed, aegis))?.id
        assertEquals("aegis", found("https://github.com/beem/aegis.git"))
        assertEquals("aegis", found("https://github.com/beem/renamed", "com.beem.aegis"))
        assertEquals("aegis", found("https://f-droid.org/packages/com.beem.aegis/"))
        assertNull(found("https://github.com/other/aegis", "com.beem.aegis"))
        assertNull(found("https://github.com/beem/another"))
        assertNull(found("https://github.com/o/r", "org.o.r"))
    }

    @Test
    fun buildsForWatchesTvsAndStores_loseToThePhoneFile() {
        fun best(vararg names: String) = CatalogRepository.selectBestApkAsset(
            names.map { CatalogRepository.CandidateAsset(it, 1L, "https://example.org/$it") }, "", AbiChoice.AUTO, listOf("arm64-v8a", "armeabi-v7a"),
        )?.name
        assertEquals("OctoGram_universal.apk", best("OctoGram-Wear_universal.apk", "OctoGram_universal.apk"))
        assertEquals("GymMane-arm64-v8a.apk", best("GymMane-WearOS.apk", "GymMane-arm64-v8a.apk", "GymMane-x86_64.apk"))
        assertEquals("Dhizuku_v2.14.0.apk", best("Dhizuku_v2.14.0-testkey.apk", "Dhizuku_v2.14.0.apk"))
        assertEquals("azahar-vanilla.apk", best("azahar-googleplay.apk", "azahar-vanilla.apk"))
        assertEquals("app-google-play.apk", best("app-google-play.apk", "app-x86_64.apk"))
        assertEquals("jellyfin-androidtv.apk", best("jellyfin-androidtv.apk"))
        assertNull(best("apksim-testapp-0.109.0.apk"))
    }

    @Test
    fun themeStyles_cachedFilenames_andConflictDetectionWork() {
        assertTrue(AppThemeStyle.fromId("liquid_glass").usesGlassBlur)
        // The Normal theme was removed: a saved choice of it now loads Liquid Glass.
        assertEquals(AppThemeStyle.LIQUID_GLASS, AppThemeStyle.fromId("normal"))
        assertFalse(AppThemeStyle.fromId("material").usesGlassBlur)
        assertEquals(AppThemeStyle.LIQUID_GLASS, AppThemeStyle.fromId("unknown"))

        val cachedName = ApkDownloadManager.buildCachedFileName("youtube-morphe", "v20.14.43", "arm64-v8a", "yt-arm64.apk")
        assertTrue(ApkDownloadManager.matchesCachedFileName(cachedName, "youtube-morphe", "v20.14.43", "arm64-v8a"))
        assertFalse(ApkDownloadManager.matchesCachedFileName(cachedName, "youtube-morphe", "v20.15.00", "arm64-v8a"))
        assertFalse(ApkDownloadManager.matchesCachedFileName(cachedName, "youtube-morphe", "v20.14.43", "universal"))

        val conflict = InstallEvent.Failure("org.example", "INSTALL_FAILED_UPDATE_INCOMPATIBLE", "id", statusCode = 5)
        assertTrue(conflict.isSignatureConflict)
    }

    @Test
    fun scan_offersWhatTheStoreHasForTheAppsOnThePhone() {
        val prices = HttpClientProvider.json.decodeFromString<Map<String, PriceEntry>>(java.io.File("src/main/assets/prices.json").readText())
        val byId = swapApps.associateBy { it.id }
        fun scan(vararg packages: String, originals: Set<String> = packages.toSet(), browser: String? = null) = ReceiptEngine.buildFromScanReport(
            app.handset.store.engine.DeviceScanReport("other", "", emptyList(), packages.toSet(), browser, "", originals),
            byId, swapFinder, prices, emptyMap(), "USD", true,
        )
        val found = scan("com.truecaller", "com.whatsapp", "com.google.android.calendar", "com.android.vending", "com.example.unknown")
        assertEquals(listOf("com.truecaller", "com.whatsapp", "com.google.android.calendar"), found.lines.map { it.original })
        val (caller, chat, calendar) = found.lines
        assertEquals(ReceiptLineType.MONEY to "truecaller-morphe", caller.type to caller.appId)
        assertTrue(caller.yearlySavings!! > 0 && caller.options.any { !it.app.id.endsWith("-morphe") })
        assertEquals("WhatsApp" to ReceiptLineType.PRIVACY, chat.name to chat.type)
        assertTrue(chat.options.any { it.appId == "whatsapp-morphe" } && chat.options.any { it.appId == "signal-android" })
        assertTrue(calendar.excludedByUser)
        assertEquals(2, found.activeLines.size)

        assertEquals(setOf("truecaller-morphe"), caller.options.filter { it.same }.map { it.appId }.toSet())
        assertTrue(scan("com.netflix.mediaclient").lines.single().options.none { it.same })

        // Patched already, or replaced already.
        val done = scan("com.truecaller", "com.whatsapp", byId.getValue("signal-android").packageName, originals = setOf("com.whatsapp"))
        assertEquals(emptyList<String>() to 2, done.lines.map { it.original } to done.alreadyUpgradedCount)

        assertEquals(1, scan("com.android.chrome", browser = "com.android.chrome").lines.size)
        assertEquals(0, scan("com.android.chrome", browser = "org.mozilla.firefox").lines.size)
        assertTrue(found.lines.all { line -> line.options.size in 1..4 && line.options.none { it.app.packageName == "com.android.vending" } })

        val picked = ReceiptEngine.buildFromQuiz(QuizInput(setOf("netflix", "spotify"), "samsung", null), byId, swapFinder, prices, emptyMap(), "USD", true)
        assertEquals(setOf("Netflix", "Spotify", "Samsung Internet"), picked.lines.map { it.name }.toSet())
    }

    @Test
    fun receiptTrackers_countEachReplacedAppOnce() {
        fun line(key: String, original: String = "") = ReceiptLine(
            triggerKey = key, original = original, appId = key, fromLabel = key, toLabel = key, type = ReceiptLineType.PRIVACY,
            payoffText = "", basisText = null, priceKey = null, yearlySavings = null, effortTag = "",
            isUnofficial = false,
            app = fakeApp(key, key, "new.$key", UpgradeCategory.UTILITIES, replacesLabel = "com.google.android.youtube"),
        )
        val receipt = ReceiptResult(listOf(line("youtube"), line("second"), line("gmail", "com.google.android.gm")), 0.0, "USD", false, true, "", null)
        val counted = ReceiptEngine.withTrackerCounts(receipt, mapOf("com.google.android.youtube" to 4))
        assertEquals(4, counted.totalTrackersAvoided)
        val none = ReceiptEngine.toggleLineExclusion(ReceiptEngine.toggleLineExclusion(counted, "youtube"), "second")
        assertEquals(0, none.totalTrackersAvoided)
    }

    @Test
    fun linkPreview_readsSupportedLinksAndScreenshotsOnly() {
        assertEquals("app.apk", LinkPreview.apkIn("""[{"assets":[{"name":"notes.txt"}]},{"assets":[{"name":"app.apk"}]}]"""))
        assertEquals("", LinkPreview.apkIn("""[{"assets":[]}]"""))
        assertNull(LinkPreview.apkIn("""{"message":"Not Found"}"""))
        assertEquals("github.com" to "a/b", LinkPreview.target("https://github.com/a/b.git/releases"))
        assertEquals("gitlab.com" to "org/sub/app", LinkPreview.target("https://gitlab.com/org/sub/app/-/releases"))
        assertEquals("f-droid.org" to "org.example", LinkPreview.target("https://f-droid.org/en/packages/org.example/"))
        assertNull(LinkPreview.target("http://github.com/a/b"))
        assertNull(LinkPreview.target("https://evil.example/a/b"))
        val readme = """![build](https://img.shields.io/screenshot.png) ![one](docs/screenshots/1.png)
            <img src="https://github.com/a/b/blob/main/preview.jpg"> ![logo](logo.png)
            ## Screenshots
            ![shot](https://github.com/user-attachments/assets/abc-123)
            ## Build
            ![diagram](art/diagram.png)"""
        assertEquals(
            listOf(
                "https://x.example/r/docs/screenshots/1.png",
                "https://raw.githubusercontent.com/a/b/main/preview.jpg",
                "https://github.com/user-attachments/assets/abc-123",
            ),
            LinkPreview.readmeImages(readme, "https://x.example/r/"),
        )
        assertEquals(
            listOf("https://b/fastlane/metadata/android/en-US/images/phoneScreenshots/2.png", "https://b/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png"),
            LinkPreview.treeShots(
                listOf(
                    "src/test/screenshots/bad.png",
                    "fastlane/metadata/android/en-US/images/phoneScreenshots/10.png",
                    "fastlane/metadata/android/en-US/images/phoneScreenshots/2.png",
                ),
                "https://b/",
            ),
        )
        val fdroidHtml = """<li class="js_slide"><img src="https://f-droid.org/repo/dev.tn3w.shelf/en-US/phoneScreenshots/1_home.jpg" /></li>"""
        assertEquals(
            listOf("https://f-droid.org/repo/dev.tn3w.shelf/en-US/phoneScreenshots/1_home.jpg"),
            LinkPreview.fdroidImages(fdroidHtml, "https://f-droid.org/en/packages/dev.tn3w.shelf/"),
        )
        val playHtml = """<img src="https://play-lh.googleusercontent.com/abc123=w526" alt="Screenshot 1 of 5">"""
        assertEquals(listOf("https://play-lh.googleusercontent.com/abc123=w720"), LinkPreview.playImages(playHtml))
    }

    @Test
    fun soundStyles_renderEveryCueAudibly() {
        SoundStyle.entries.forEach { style ->
            HandsetSoundEvent.entries.forEach { event ->
                val samples = renderCue(style, event)
                assertTrue("$style $event is silent", samples.any { kotlin.math.abs(it.toInt()) > 200 })
                assertEquals("$style $event starts with a click", 0, samples.first().toInt())
            }
        }
    }

    @Test
    fun dateVersions_compareByTheWholeDate() {
        assertEquals(true to false, DeviceScannerEngine.computeUpdateState("2026-10-01", "2026-09-17"))
        assertEquals(false to false, DeviceScannerEngine.computeUpdateState("2026-09-17", "v2026-09-17-release"))
    }

    @Test
    fun postMarkup_readsBlocksLinksAndTheCover() {
        val body = "## Title\nfirst line\nsecond **bold**\n\n- [site](https://a.example/x)\n![cat](https://a.example/c.jpg)"
        val blocks = PostMarkup.blocks(body)
        assertEquals(PostBlock.Heading("Title"), blocks[0])
        assertEquals(PostBlock.Paragraph("first line\nsecond **bold**"), blocks[1])
        assertEquals("https://a.example/x", PostMarkup.spans((blocks[2] as PostBlock.Item).text).single().url)
        assertEquals("https://a.example/c.jpg", PostMarkup.cover(body))
        assertEquals("first line\nsecond bold", PostMarkup.summary(body))
        assertTrue(PostMarkup.spans("[x](javascript:alert(1))").single().url.isEmpty())
    }

    @Test
    fun linkPreview_readsTheDescriptionFromARepositoryPage() {
        fun page(text: String) = """<meta property="og:description" content="$text" />"""
        assertEquals("Reads &this", LinkPreview.githubDescription(page("Reads &amp;this - Owner/App"), "owner/app"))
        assertEquals("", LinkPreview.githubDescription(page("Contribute to owner/app development on GitHub."), "owner/app"))
    }

    @Test
    fun postMarkup_readsQuotesNumbersDividersAndNestedStyles() {
        val blocks = PostMarkup.blocks("### Small\n> said\n\n2. two\n---")
        assertEquals(
            listOf(PostBlock.Heading("Small", small = true), PostBlock.Quote("said"), PostBlock.Item("two", 2), PostBlock.Divider),
            blocks,
        )
        assertEquals(
            listOf(PostSpan("bold ", bold = true), PostSpan("both", bold = true, italic = true)),
            PostMarkup.spans("**bold *both***"),
        )
    }

    @Test
    fun postParts_keepPicturesBetweenTextAndJoinBack() {
        val body = "Hello\n\n![cap](https://x.test/a.jpg)\n\nBye"
        val parts = PostMarkup.parts(body)
        assertEquals(
            listOf(PostPart.Words("Hello"), PostPart.Photo("https://x.test/a.jpg", "cap"), PostPart.Words("Bye")),
            parts,
        )
        assertEquals(body, PostMarkup.join(parts))
        assertEquals(listOf(PostPart.Words("")), PostMarkup.parts(""))
    }

    @Test
    fun editorTools_toggleALineAndWrapASelection() {
        val heading = toggleLine(TextFieldValue("a\nb", TextRange(3)), "## ")
        assertEquals("a\n## b", heading.text)
        assertEquals("a\nb", toggleLine(heading, "## ").text)
        assertEquals("**hi** there", wrap(TextFieldValue("hi there", TextRange(0, 2)), "**", "**").text)
    }

    @Test
    fun soundStyle_isWaterDropsUnlessAnotherWasPicked() {
        assertEquals(SoundStyle.BUBBLE, SoundStyle.fromId(""))
        assertEquals(SoundStyle.TAP, SoundStyle.fromId("tap"))
    }

    @Test
    fun linkCategory_followsTheProjectsOwnWords() {
        fun of(description: String, topics: String = "") =
            LinkPreview.category(LinkInfo("App", description, emptyList(), topics = topics))
        assertEquals(StoreCategory.MANGA, of("Free and open source manga reader"))
        assertEquals(StoreCategory.MUSIC, of("A player", topics = "music android"))
        assertEquals(StoreCategory.BROWSERS, of("Privacy focused web browser", topics = "browser"))
        assertEquals(null, of("Does a thing"))
    }

    @Test
    fun addedFeed_cannotReplaceAListedApp() {
        val byId = mapOf("brave-browser" to "curated")
        val byPackage = mapOf("com.brave.browser" to "curated")
        fun overlay(feed: String?) =
            CatalogRepository.overlayFor(feed, "feed:brave", "com.brave.browser", byId, byPackage)
        assertEquals("curated", overlay(null))
        assertNull(overlay("Someone's feed"))
    }

    @Test
    fun signingPin_needsTheWholeFingerprint() {
        val actual = "AB:".repeat(31) + "AB"
        assertTrue(SignatureVerifier.matches(actual, "ab".repeat(32)))
        assertFalse(SignatureVerifier.matches(actual, "ab".repeat(16)))
        assertFalse(SignatureVerifier.matches("UNREADABLE", "ab".repeat(32)))
    }

    @Test
    fun shippedPins_areRealSha256OrEmpty() {
        val pins = Regex(""""signingFingerprint"\s*:\s*"([^"]*)"""")
            .findAll(java.io.File("src/main/assets/handset_overlay.json").readText())
            .map { it.groupValues[1].replace(":", "") }
            .toList()
        assertTrue(pins.isNotEmpty())
        assertFalse("icons come from the catalog alone", "IconUrl" in java.io.File("src/main/assets/handset_overlay.json").readText())
        assertTrue(pins.all { it.isEmpty() || it.matches(Regex("[0-9A-Fa-f]{64}")) })
    }

    @Test
    fun shizukuShelf_keepsTheStoresOwnAppAndPutsPicksFirst() {
        val entries = listOf(
            ShizukuEntry("Popular", "a/popular", "Audio", stars = 900),
            ShizukuEntry("Picked", "a/picked", "Audio", pick = true, stars = 1),
            ShizukuEntry("Twice", "A/Picked", "Games"),
        )
        val own = shizukuShelf(entries, emptyList()).single()
        assertEquals("Audio", own.first)
        assertEquals(listOf("sz-a-picked", "sz-a-popular"), own.second.map { it.id })
        val stored = own.second.last().copy(id = "popular", packageName = "org.popular")
        assertEquals("popular", shizukuShelf(entries, listOf(stored)).single().second.last().id)
    }

    @Test
    fun shippedShizukuList_hasValidEntries() {
        val text = java.io.File("src/main/assets/shizuku.json").readText()
        val entries = kotlinx.serialization.json.Json.decodeFromString<List<ShizukuEntry>>(text)
        assertTrue(entries.size > 100)
        assertTrue(entries.all { it.repo.count { c -> c == '/' } == 1 && it.category.isNotBlank() })
    }

    @Test
    fun shippedCatalog_takesPatchedBuildsFromTheCurrentSourceOnly() {
        val catalog = java.io.File("src/main/assets/catalog.json").readText()
        assertTrue(catalog.contains("\"repo\":\"${CatalogRepository.DEFAULT_MORPHE_BUILDS_REPO}\""))
        CatalogRepository.RETIRED_BUILD_REPOS.forEach { assertFalse(it, catalog.lowercase().contains(it)) }
        assertTrue(MorpheCatalog.matchesMorpheNaming("waze", "Waze", CatalogRepository.DEFAULT_MORPHE_BUILDS_REPO))
    }

    @Test
    fun logos_areFetchedDirectFirstExceptSvgAndPlayPictures() {
        val png = "https://raw.githubusercontent.com/a/b/HEAD/icon.png"
        assertEquals(png, iconSources(png).first())
        val svg = "https://raw.githubusercontent.com/a/b/HEAD/logo.svg"
        assertEquals(svg, iconSources(svg).last())
        val play = "https://play-lh.googleusercontent.com/abc=w512"
        assertTrue(iconSources(play).first().endsWith("=w256-h256-rw"))
    }

    @Test
    fun shippedBlockLists_belongToListedApps() {
        val ids = HttpClientProvider.json
            .decodeFromString<List<CatalogAppRecord>>(java.io.File("src/main/assets/catalog.json").readText())
            .mapTo(HashSet()) { it.id }
        val lists = kotlinx.serialization.json.Json
            .decodeFromString<Map<String, BlockList>>(java.io.File("src/main/assets/blocks.json").readText())
        assertTrue(lists.isNotEmpty())
        assertTrue(lists.keys.all { it in ids })
    }

    @Test
    fun olderReleases_skipTheNewestAndUnfinishedOnes() {
        val releases = HttpClientProvider.json.decodeFromString<kotlinx.serialization.json.JsonArray>(
            """[{"tag_name":"4","prerelease":true},{"tag_name":"3"},{"tag_name":"2","draft":true},{"tag_name":"1"}]""",
        )
        val older = olderOf(releases) { release ->
            val tag = release.getValue("tag_name").jsonPrimitive.content
            ResolvedReleaseAsset(tag, "a.apk", "https://x/a.apk", 1, "", "")
        }
        assertEquals(listOf("1"), older.map { it.versionTag })
    }

    @Test
    fun installSessions_dropLeftoversBeforeTheLimit() {
        val few = listOf(OpenSession(1, "a.b", false), OpenSession(2, "c.d", false), OpenSession(3, "a.b", true))
        assertEquals(listOf(1), sessionsToDrop(few, "a.b"))
        assertEquals(emptyList<Int>(), sessionsToDrop(few, ""))
        val many = List(20) { OpenSession(it, null, it == 0) }
        assertEquals((1..19).toList(), sessionsToDrop(many, "a.b"))
    }

    @Test
    fun installWatcher_clearsPromptedAndSystemScreenInstalls() {
        val untouched = InstallWatcher.Pending("app", "pkg.a", 100L, usedSystemScreen = false, prompted = false)
        val systemUi = untouched.copy(usedSystemScreen = true)
        val promptedSession = untouched.copy(prompted = true)
        assertFalse(InstallWatcher.shouldClearAsUnfinished(untouched))
        assertTrue(InstallWatcher.shouldClearAsUnfinished(systemUi))
        assertTrue(InstallWatcher.shouldClearAsUnfinished(promptedSession))

        val promptEvent = InstallEvent.PendingUserAction(
            packageName = "pkg.a",
            appId = "app",
            backgroundNotificationPosted = false,
            promptTransitionSeq = 4L,
        )
        assertFalse(promptEvent.backgroundNotificationPosted)
        assertEquals(4L, promptEvent.promptTransitionSeq)
    }

    @Test
    fun splitArchiveEngine_handlesBundleExtensionsAndHyphenatedAbis() {
        assertTrue(SplitArchiveEngine.isSingleApkFile("Sample.APK"))
        assertFalse(SplitArchiveEngine.isSingleApkFile("Sample.xapk"))
        assertTrue(SplitArchiveEngine.isSupportedPackageFile("app.xapk"))
        assertTrue(SplitArchiveEngine.isSupportedPackageFile("app.apkm"))
        assertTrue(SplitArchiveEngine.isSupportedPackageFile("app.apks"))
        assertTrue(SplitArchiveEngine.isSupportedPackageFile("app.zip"))
        assertFalse(SplitArchiveEngine.isSupportedPackageFile("notes.pdf"))

        val picked = SplitArchiveEngine.select(
            entries = listOf(
                "base.apk",
                "split_config.arm64-v8a.apk",
                "split_config.armeabi-v7a.apk",
                "split_config.xxhdpi.apk",
                "split_config.en.apk",
            ),
            deviceAbis = listOf("arm64-v8a"),
            dpi = 480,
            languages = listOf("en"),
        )
        assertTrue("base.apk" in picked)
        assertTrue("split_config.arm64-v8a.apk" in picked)
        assertFalse("split_config.armeabi-v7a.apk" in picked)

        val xapkCacheName = ApkDownloadManager.buildCachedFileName("camscanner", "7.2", "arm64", "bundle.xapk")
        assertTrue(ApkDownloadManager.matchesCachedFileName(xapkCacheName, "camscanner"))

        val permFailure = InstallEvent.Failure(
            packageName = "pkg.a",
            message = "Need permission",
            appId = "app",
            needsUnknownSourcesPermission = true,
        )
        assertTrue(permFailure.needsUnknownSourcesPermission)
    }

    @Test
    fun catalogDates_roundTripPreservesAddedAndUpdatedDates() {
        val raw = encodeCatalogDates(
            mapOf("photon-gallery" to ("2026-12-25" to "2026-12-24")),
            HttpClientProvider.json,
        )
        val restored = decodeCatalogDates(raw, HttpClientProvider.json)
        assertEquals("2026-12-25" to "2026-12-24", restored["photon-gallery"])
        assertEquals("cdn.jsdelivr.net", HttpClientProvider.hostOf("https://cdn.jsdelivr.net/gh/a/b/"))
    }

    @Test
    fun acceptedFdroidApps_keepTheirVersion_andGitlabSubgroupsKeepTheirPath() {
        val shelf = AcceptedApp(
            id = "shelf",
            name = "Shelf",
            source = AcceptedSource(kind = "fdroid", `package` = "dev.tn3w.shelf"),
            version = "1.8.0",
        )
        assertEquals("1.8.0", acceptedRows(listOf(shelf), emptyList()).single().version)
        assertEquals("group/sub/app", LinkPreview.target("https://gitlab.com/group/sub/app")?.second)
    }

    @Test
    fun treeShots_preferEnglishCopies() {
        val paths = listOf("a-en", "a-zh", "b-zh-cn", "b-en", "c-de").map { "docs/img/$it.webp" }
        assertEquals(listOf("x/a-en.webp", "x/b-en.webp", "x/c-de.webp"), LinkPreview.treeShots(paths, "x/").map { it.replace("docs/img/", "") })
    }

    @Test
    fun droppedDownloadPart_continuesWhereItStopped() = kotlinx.coroutines.runBlocking {
        val asked = mutableListOf<Long>()
        resumeUntilComplete(10, pause = {}) { done, onBytes ->
            asked += done
            onBytes(4.coerceAtMost((10 - done).toInt()))
            if (done == 0L) throw java.io.IOException("reset")
        }
        assertEquals(listOf(0L, 4L, 8L), asked)

        var tries = 0
        val gaveUp = runCatching { resumeUntilComplete(10, pause = {}) { _, _ -> tries++ } }
        assertTrue(gaveUp.exceptionOrNull() is java.io.IOException)
        assertEquals(4, tries)
    }

    @Test
    fun fileInPieces_arrivesWholeEvenWhenConnectionsDrop() = kotlinx.coroutines.runBlocking {
        val content = ByteArray(5_300_001) { (it * 31 % 251).toByte() }
        val pieces = app.handset.store.engine.piecesOf(content.size.toLong())
        assertEquals(content.size.toLong(), pieces.sumOf { it.last - it.first + 1 })
        assertTrue(pieces.zipWithNext().all { (a, b) -> a.last + 1 == b.first })
        val asked = java.util.concurrent.atomic.AtomicInteger()
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.createContext("/") { call ->
            val (from, to) = call.requestHeaders.getFirst("Range").removePrefix("bytes=").split('-').map { it.toInt() }
            call.sendResponseHeaders(206, (to - from + 1).toLong())
            // Every third answer stops halfway.
            val end = if (asked.incrementAndGet() % 3 == 0) (from + to) / 2 else to + 1
            runCatching { call.responseBody.write(content, from, end - from) }
            call.close()
        }
        server.start()
        val file = java.io.File.createTempFile("pieces", ".apk")
        try {
            var last = 0L
            app.handset.store.engine.downloadPieces(
                HttpClientProvider.apkOkHttpClient, "http://127.0.0.1:${server.address.port}/a.apk", file, content.size.toLong(),
            ) { done, _ -> last = done }
            assertArrayEquals(content, file.readBytes())
            assertEquals(content.size.toLong(), last)
        } finally {
            server.stop(0)
            file.delete()
        }
    }

    @Test
    fun onlyReleaseListings_useTheServerCopy() {
        val server = "https://s.example"
        assertEquals("$server/gh/a/b/releases", HandsetApi.releaseCache("https://api.github.com/repos/a/b/releases?per_page=8", server))
        assertEquals("$server/gh/a/b/releases/latest", HandsetApi.releaseCache("https://api.github.com/repos/a/b/releases/latest", server))
        assertNull(HandsetApi.releaseCache("https://api.github.com/repos/a/b/git/trees/HEAD", server))
        assertNull(HandsetApi.releaseCache("https://gitlab.com/api/v4/projects/a/releases", server))
    }

    @Test
    fun failures_neverShowCodesOrAddresses() {
        val busy = friendlyError(IllegalStateException("HTTP 403 for https://api.github.com/x"), "f")
        assertEquals("The site is busy. Try again in a few minutes.", busy)
        assertEquals("f", friendlyError(IllegalStateException("Too many active sessions for UID 11712"), "f"))
        assertEquals("f", friendlyError(IllegalStateException("HTTP 500"), "f"))
        assertTrue(friendlyError(java.net.UnknownHostException("api.example"), "f").startsWith("The connection dropped"))
        assertEquals("That username is taken", friendlyError(IllegalStateException("That username is taken"), "f"))
    }

    @Test
    fun downgrade_stillOffersACleanReinstall() {
        val failure = app.handset.store.engine.InstallEvent.Failure(
            "a.b",
            "A newer version is already installed.",
            detail = "INSTALL_FAILED_VERSION_DOWNGRADE: Downgrade detected",
        )
        assertTrue(failure.isSignatureConflict)
    }

    @Test
    fun cpuNames_areReadHoweverTheyAreWritten() {
        val cpus = app.handset.store.data.repo.ReleaseAssetNames::cpus
        listOf("app-arm64.apk", "app-arm64-v8a.apk", "AutoPie-aarch64.apk", "app_v8a.apk", "ARMSX3-armv8.2.apk", "Bravearm64Universal.apk").forEach {
            assertEquals(it, setOf("arm64-v8a"), cpus(it))
        }
        listOf("app-armeabi-v7a.apk", "app-armv7.apk", "hiddify-arm7.apk", "jelly-arm32.apk", "arm_ChromePublic.apk").forEach {
            assertEquals(it, setOf("armeabi-v7a"), cpus(it))
        }
        listOf("x64_ChromePublic.apk", "app-x86_64.apk", "app-amd64.apk").forEach { assertEquals(it, setOf("x86_64"), cpus(it)) }
        assertEquals(setOf("x86"), cpus("app-x86.apk"))
        assertEquals(setOf("riscv64"), cpus("app-riscv64.apk"))
        listOf("harmonymusic-1.0.apk", "Infinity-v8.4.1.apk", "commitment-lock-v8.apk", "Arman-VPN-universal.apk", "alarm.apk", "amber-v7.2.0.apk").forEach {
            assertEquals(it, emptySet<String>(), cpus(it))
        }
    }

    @Test
    fun tvFiles_areToldFromPhoneFiles() {
        val names = app.handset.store.data.repo.ReleaseAssetNames
        listOf("AnantPlay-TV.apk", "Mizuki-tv-armeabi-v7a.apk", "app-androidtv.apk").forEach { assertTrue(it, names.isForTv(it)) }
        listOf("cleanmytv.apk", "App-arm64.apk", "activity.apk").forEach { assertFalse(it, names.isForTv(it)) }
        val files = listOf("tv-arm64-v8a.apk", "tv-armeabi-v7a.apk").map { CatalogRepository.CandidateAsset(it, 1L, "https://x.y/$it") }
        assertEquals("tv-armeabi-v7a.apk", CatalogRepository.selectBestApkAsset(files, "", AbiChoice.ARMV7, listOf("arm64-v8a", "armeabi-v7a"))?.name)
    }

    @Test
    fun autoCpu_picksTheFileForThisPhone() {
        fun pick(phone: List<String>, vararg files: String) = CatalogRepository.selectBestApkAsset(
            files.map { CatalogRepository.CandidateAsset(it, 1L, "https://x.y/$it") }, "", AbiChoice.AUTO, phone,
        )?.name
        val new = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
        val old = listOf("armeabi-v7a", "armeabi")
        assertEquals("app-arm64.apk", pick(new, "app-armv7.apk", "app-arm64.apk", "app-x64.apk"))
        assertEquals("app-armv7.apk", pick(old, "app-arm64.apk", "app-armv7.apk", "app-x64.apk"))
        assertEquals("arm64_ChromePublic.apk", pick(new, "arm_ChromePublic.apk", "arm64_ChromePublic.apk", "x64_ChromePublic.apk"))
        assertEquals("gproxy-android-aarch64.apk", pick(new, "gproxy-linux-aarch64-musl.apk", "gproxy-android-aarch64.apk"))
        assertEquals("muslim-prayer.apk", pick(new, "muslim-prayer.apk"))
        assertEquals("SFA-arm64-v8a.apk", pick(new, "sing-box_1.14_openwrt_aarch64_generic.apk", "sing-box_1.14_linux_aarch64.apk", "SFA-arm64-v8a.apk"))
        assertEquals("BraveMonoarm.apk", pick(old, "Bravearm64Universal.apk", "BraveMonoarm.apk", "BraveMonoarm64.apk"))
        assertEquals("g-fdroid-universal.apk", pick(old, "g-fdroid-universal.apk", "g-android-aarch64.apk"))
        assertEquals("openwrt_manager.apk", pick(new, "openwrt_manager.apk"))
        val fit = { file: String, phone: List<String> -> app.handset.store.data.radar.RadarRepository.cpuFit(file, phone) }
        assertEquals("a-arm7.apk", listOf("a-arm64.apk", "a-arm7.apk", "a-x86.apk").maxByOrNull { fit(it, old) })
        assertEquals("a-universal.apk", listOf("a-arm7.apk", "a-universal.apk").maxByOrNull { fit(it, new) })
        val radar = app.handset.store.data.radar.RadarRepository::bestFile
        assertEquals("a-fdroid-arm64-v8a.apk", radar(listOf("a-x86_64.apk", "a-fdroid-arm64-v8a.apk"), new))
        assertEquals("a-arm64.apk", radar(listOf("a-fdroid-arm64.apk", "a-arm64.apk"), new))
        assertEquals("BraveMonoarm.apk", radar(listOf("Bravearm64Universal.apk", "BraveMonoarm.apk"), old))
        assertNull(radar(emptyList(), new))
    }

    @Test
    fun cachedFiles_belongToOneAppOnly() {
        val name = ApkDownloadManager.buildCachedFileName("com.foo_bar", "1.0", "auto", "a.apk")
        assertTrue(ApkDownloadManager.matchesCachedFileName(name, "com.foo_bar"))
        assertFalse(ApkDownloadManager.matchesCachedFileName(name, "com.foo"))
    }

    @Test
    fun fdroidAddressWithoutAnApp_isNotAnApp() {
        val slug = app.handset.store.data.radar.RadarRepository::parseSlug
        assertNull(slug("https://f-droid.org/"))
        assertEquals("org.x.y", slug("https://f-droid.org/en/packages/org.x.y/"))
    }

    @Test
    fun qrCode_givesUpOnAPlanThatIsTooLong() {
        assertNull(app.handset.store.ui.scanner.QrGenerator.createThermalQrBitmap("x".repeat(5000)))
    }

    @Test
    fun settingsCopy_bringsEverySettingBack() {
        val copy = mapOf("sound" to true, "count" to 3, "volume" to 0.5f, "theme" to "material", "seen" to setOf("a", "b"))
        val back = app.handset.store.data.local.preferencesFrom(copy).asMap().mapKeys { it.key.name }
        assertEquals(copy, back)
    }

    @Test
    fun wrongFile_isNamedAsWrong() {
        val error = runCatching { app.handset.store.data.cards.ShareCards.parse("not a card") }.exceptionOrNull()!!
        assertEquals("That is not a Handset share card", friendlyError(error, "f"))
    }

    @Test
    fun zangetsuWatchwaveNiagaraAndFutureApps_showMoneySavingsAcrossCurrencies() {
        val str = app.handset.store.data.model.HandsetStrings()
        val jobs = HttpClientProvider.json.decodeFromString<List<app.handset.store.data.repo.SwapJob>>(java.io.File("src/main/assets/jobs.json").readText())
        val planOf = buildMap { shippedPrices.forEach { (k, v) -> v.saves.forEach { putIfAbsent(it, k) } } }

        assertEquals("crunchyroll", planOf["zangetsu"])
        assertEquals("netflix", planOf["watchwave"])
        assertEquals("netflix", planOf["cloudstream"])
        assertEquals("netflix", planOf["nuvio"])
        assertEquals("niagara", planOf["niagara-launcher-morphe"])
        assertEquals("duolingo", planOf["duolingo-morphe"])
        assertEquals("solid_explorer", planOf["solid-explorer-morphe"])

        // WatchWave / CloudStream / Nuvio are full streaming replacements, not partial server clients.
        val moviesJob = jobs.first { it.job == "Movies and series" }
        assertEquals("netflix", moviesJob.plan)
        assertFalse("watchwave" in moviesJob.partly)
        assertFalse("cloudstream" in moviesJob.partly)
        assertFalse("nuvio" in moviesJob.partly)
        assertTrue("jellyfin-android" in moviesJob.partly)

        // Anime job credits future anime streaming apps automatically to Crunchyroll.
        val animeJob = jobs.first { it.job == "Anime" }
        assertEquals("crunchyroll", animeJob.plan)
        assertTrue("zangetsu" in animeJob.best)

        // Currency fallback works in every direction (USD-only -> INR, INR-only -> USD/EUR).
        val inrOnly = PriceEntry(
            serviceLabel = "Test INR Plan",
            app = "test.inr",
            lastVerifiedDate = java.time.LocalDate.now().toString(),
            currencies = mapOf("INR" to CurrencyPrice(annual = 420.0, oneTime = true, planBasis = "₹420 once")),
        )
        val usdOnly = PriceEntry(
            serviceLabel = "Test USD Plan",
            app = "test.usd",
            lastVerifiedDate = java.time.LocalDate.now().toString(),
            currencies = mapOf("USD" to CurrencyPrice(annual = 10.0, planBasis = "$10 a year")),
        )
        assertNotNull(ReceiptEngine.computeSavingsDetail(inrOnly, "USD"))
        assertNotNull(ReceiptEngine.computeSavingsDetail(usdOnly, "INR"))
        assertNotNull(ReceiptEngine.computeSavingsDetail(shippedPrices["niagara"], "USD"))
        assertNotNull(ReceiptEngine.computeSavingsDetail(shippedPrices["niagara"], "INR"))
        assertNotNull(ReceiptEngine.computeSavingsDetail(shippedPrices["crunchyroll"], "USD"))
        assertNotNull(ReceiptEngine.computeSavingsDetail(shippedPrices["netflix"], "USD"))

        // Zangetsu card shows Crunchyroll savings, not just "Ads gone".
        val zQuote = requireNotNull(ReceiptEngine.computeSavingsDetail(shippedPrices["crunchyroll"], "USD"))
        val zCard = requireNotNull(app.handset.store.ui.screens.savingOf(str, zQuote, swapFinder.original("com.crunchyroll.crunchyroid"), 3, false, null))
        assertEquals("YOU SAVE", zCard.title)
        assertEquals(zQuote.amount, zCard.amount!!, 0.01)

        // Patched builds auto-match money only when patches unlock the paid plan, and fall back to a Pro chip when unpriced.
        assertTrue(CatalogRepository.patchedUnlocksPlan("Duolingo with Morphe patches: Enable Premium.", shippedPrices["duolingo"]!!))
        assertFalse(CatalogRepository.patchedUnlocksPlan("ChatGPT with Morphe patches: Copy answers, Export chats as Markdown.", shippedPrices["chatgpt"]!!))
        val fallbackPro = requireNotNull(
            app.handset.store.ui.screens.savingOf(
                str,
                cost = null,
                original = null,
                trackers = null,
                patched = true,
                blocks = null,
                patchedSummary = "SomeApp with Morphe patches: Unlock Pro.",
            ),
        )
        assertEquals("BUILT IN", fallbackPro.title)
        assertEquals("Pro features unlocked", fallbackPro.big)
    }

    @Test
    fun apkIcon_readsOnlyTheFilesItNeeds() {
        val picture = ByteArray(3_000) { (it * 7).toByte() }
        val packed = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("lib/big.so"))
                zip.write(kotlin.random.Random(1).nextBytes(300_000))
                zip.closeEntry()
                zip.putNextEntry(java.util.zip.ZipEntry("res/icon.png"))
                zip.write(picture)
                zip.closeEntry()
            }
        }.toByteArray()
        var asked = 0L
        fun open(file: ByteArray) = app.handset.store.data.repo.ApkIcon.RemoteZip(file.size.toLong()) { from, until ->
            asked += until - from
            file.copyOfRange(from.toInt(), until.toInt())
        }
        assertTrue(picture.contentEquals(open(packed).read("res/icon.png")))
        assertTrue("read $asked of ${packed.size}", asked < 80_000)
        assertEquals(null, open(packed).read("res/other.png"))

        // What goes back into the small APK stays whole and starts on a multiple of four.
        val small = app.handset.store.data.repo.ApkIcon.zipOf(mapOf("a" to byteArrayOf(1, 2, 3), "res/icon.png" to picture))
        assertTrue(picture.contentEquals(open(small).read("res/icon.png")))
        val at = String(small, Charsets.ISO_8859_1).indexOf(String(picture, Charsets.ISO_8859_1))
        assertEquals(0, at % 4)
    }

    @Test
    fun crowd_countsAndLevels() {
        assertEquals(null, app.handset.store.data.remote.AppCrowd(n = 2, sum = 10).average)
        assertEquals(4.0, app.handset.store.data.remote.AppCrowd(n = 3, sum = 12).average!!, 0.001)
        assertEquals(50 to "Helper", app.handset.store.data.remote.nextLevel(0))
        assertEquals(250 to "Expert", app.handset.store.data.remote.nextLevel(50))
        assertEquals(null, app.handset.store.data.remote.nextLevel(750))
        assertEquals(9L, app.handset.store.data.repo.noticedAt("", mapOf("a" to 4L, "b" to 9L)))
        assertEquals(0L, app.handset.store.data.repo.noticedAt("c", mapOf("a" to 4L)))
    }

    @Test
    fun devPanel_countsGithubDownloads() {
        val releases = """[{"assets":[{"download_count":5},{"download_count":7}]},{"assets":[]},{}]"""
        assertEquals(12L, app.handset.store.ui.screens.githubDownloads(releases))
    }

    @Test
    fun recap_coversTheMonthBefore() {
        val zone = java.time.ZoneOffset.UTC
        val (from, until, name) = app.handset.store.ui.screens.lastMonth(java.time.LocalDate.of(2027, 1, 15), zone, java.util.Locale.ENGLISH)
        assertEquals("December", name)
        assertEquals(java.time.Instant.parse("2026-12-01T00:00:00Z").toEpochMilli(), from)
        assertEquals(java.time.Instant.parse("2027-01-01T00:00:00Z").toEpochMilli(), until)
    }

    @Test
    fun linkServer_sendsVisitorsToTheFileAndNowhereElse() {
        val target = "https://example.com/app.apk"
        val server = requireNotNull(app.handset.store.engine.LinkServer.open(target, host = "127.0.0.1"))
        server.use {
            val call = java.net.URL("http://${it.address}/anything").openConnection(java.net.Proxy.NO_PROXY) as java.net.HttpURLConnection
            call.instanceFollowRedirects = false
            assertEquals(302, call.responseCode)
            assertEquals(target, call.getHeaderField("Location"))
        }
        assertEquals(null, app.handset.store.engine.LinkServer.open("http://example.com/a", host = "127.0.0.1"))
        assertEquals(null, app.handset.store.engine.LinkServer.open("https://example.com/a\r\nX: y", host = "127.0.0.1"))
    }

    @Test
    fun platforms_listOnlyAppsInTheCatalog() {
        val file = java.io.File("src/main/assets/platforms.json")
        val platforms = kotlinx.serialization.json.Json.decodeFromString<app.handset.store.ui.screens.Platforms>(file.readText())
        val catalog = java.io.File("src/main/assets/catalog.json").readText()
        (platforms.tv + platforms.pc.keys).forEach { assertTrue("$it is not in the catalog", "\"id\": \"$it\"" in catalog || "\"id\":\"$it\"" in catalog) }
        assertTrue(platforms.tv.size > 20 && platforms.pc.size > 20)
        assertTrue(platforms.pc.values.all { it.isNotEmpty() && app.handset.store.ui.screens.systemNames(it).isNotEmpty() })
    }

    @Test
    fun savedSoFarSaysMoneyAdsAndTrackers() {
        val saved = app.handset.store.ui.screens.SavedSoFar(apps = 4, plans = 1, worth = 120.0, currency = "USD", adFree = 3, trackers = 1)
        assertEquals(3, saved.lines().size)
        assertTrue(saved.lines()[0].contains("120") && saved.lines()[0].endsWith("1 paid plan"))
        assertEquals("Ads gone from 3 apps", saved.lines()[1])
        assertEquals("1 tracker left behind", saved.lines()[2])
        assertTrue(saved.copy(worth = 0.0, adFree = 0, trackers = 0).lines().isEmpty())
    }

    @Test
    fun nextTitleIsSaidAsThingsToDo() {
        assertEquals("50 points to Helper: 10 reviews or 1 app you suggest", app.handset.store.ui.screens.wayToNext(0))
        assertEquals("1 point to Helper: 1 review or 1 app you suggest", app.handset.store.ui.screens.wayToNext(49))
        assertEquals("200 points to Expert: 40 reviews or 4 apps you suggest", app.handset.store.ui.screens.wayToNext(50))
        assertEquals(null, app.handset.store.ui.screens.wayToNext(750))
    }

    @Test
    fun badgesCountOnlyWhatWasDone() {
        val saved = app.handset.store.ui.screens.SavedSoFar(apps = 9, plans = 2, worth = 1.0, currency = "USD", adFree = 7, trackers = 0)
        val shelf = app.handset.store.ui.screens.badges(app.handset.store.ui.AccountUiState(phoneVotes = setOf("1")), saved).associateBy { it.name }
        assertEquals(setOf("First swap", "Quiet phone"), shelf.values.filter { it.earned }.map { it.name }.toSet())
        assertEquals(2, shelf.getValue("Saver").have)
        assertEquals(1, shelf.getValue("Voice").have)
        assertEquals(5, shelf.getValue("Quiet phone").have)
    }

    @Test
    fun weeksInARow_surviveOneMissedWeek() {
        val monday = java.time.LocalDate.of(2026, 12, 28)
        val week = app.handset.store.data.repo.weekOf(monday)
        assertEquals(week, app.handset.store.data.repo.weekOf(monday.plusDays(6)))
        assertEquals(week + 1, app.handset.store.data.repo.weekOf(monday.plusDays(7)))
        val first = app.handset.store.data.repo.WeekRun().openedIn(week)
        assertEquals(1, first.weeks)
        assertEquals(first, first.openedIn(week))
        // A phone whose clock went back does not lose its weeks.
        assertEquals(first, first.openedIn(week - 3))
        assertEquals(2, first.openedIn(week + 1).weeks)
        assertEquals(2, first.openedIn(week + 2).weeks)
        assertEquals(1, first.openedIn(week + 3).weeks)
    }

    private fun paidLine(plan: String, yearly: Double, changed: Boolean = false) = ReceiptLine(
        triggerKey = plan, appId = "free-$plan", fromLabel = plan.uppercase(), toLabel = "FREE", type = ReceiptLineType.MONEY, name = plan,
        payoffText = "", basisText = null, priceKey = plan, plan = plan, yearlySavings = yearly, effortTag = "", isUnofficial = changed,
        app = fakeApp("free-$plan", "Free $plan", "org.free.$plan", UpgradeCategory.UTILITIES),
    )

    @Test
    fun firstResult_startsEasyAndAddsUpOnlyWhatTheyPayFor() {
        val receipt = ReceiptEngine.recalculateTotals(
            ReceiptResult(listOf(paidLine("big", 200.0, changed = true), paidLine("small", 10.0), paidLine("middle", 50.0)), 0.0, "USD", true, true, "", null),
        )
        assertEquals(listOf("middle", "small", "big"), app.handset.store.ui.screens.easiestFirst(receipt).map { it.plan })
        assertEquals(260.0, receipt.totalSavedYearly, 0.01)
        assertEquals(60.0, app.handset.store.ui.screens.onlyThese(receipt, setOf("small", "middle")).totalSavedYearly, 0.01)
    }

    @Test
    fun homeCards_offerSwapsForWhatIsOnThePhone() {
        val phone = app.handset.store.data.model.OnPhone(
            setOf("com.google.android.youtube", "com.spotify.music", "com.android.chrome", "com.google.android.calculator", "com.google.android.gm", "com.google.android.apps.photos", "com.unknown.thing"),
            setOf("com.google.android.youtube", "com.spotify.music"),
        )
        fun ideas(phone: app.handset.store.data.model.OnPhone, fromFile: Set<String> = emptySet()) =
            app.handset.store.ui.screens.swapIdeas(phone, swapFinder, swapApps, { it in fromFile }) { _, _, app -> "x".takeIf { app.id != "ironfox" } }
        val found = ideas(phone)
        assertTrue(found.any { it.packageName == "com.google.android.youtube" })
        assertTrue(found.none { it.packageName == "com.unknown.thing" })
        // Whoever has a swap already is not offered another.
        val browser = found.first { it.packageName == "com.android.chrome" }
        assertTrue(ideas(phone.copy(packages = phone.packages + browser.app.packageName)).none { it.packageName == browser.packageName })

        assertTrue("an app without a reason is skipped", found.none { it.app.id == "ironfox" })
        val patch = swapApps.first { it.id == "spotify-morphe" }
        fun why(offer: HandsetAppItem, cost: app.handset.store.data.repo.SavingsQuote?, blocks: app.handset.store.ui.screens.BlockList?) =
            app.handset.store.ui.screens.swapReason("Spotify", offer, cost, "USD", blocks)
        val ads = app.handset.store.ui.screens.BlockList(ads = listOf("Hide ads"))
        assertNull("a patch that leaves the ads in is no reason", why(patch, null, null))
        assertEquals("The same Spotify, but *without the ads*. It is free.", why(patch, null, ads))
        assertNull("another free app needs a price to beat", why(swapApps.first { it.id == "vlc" }, null, null))

        // A copy that came from a file may be the patched one.
        assertTrue(ideas(phone, setOf("com.google.android.youtube")).none { it.packageName == "com.google.android.youtube" })

        val recap = app.handset.store.ui.screens.SavedSoFar(apps = 4, plans = 1, worth = 120.0, currency = "USD", adFree = 0, trackers = 0)
        fun kinds(day: Long, swaps: Int, nothingLeft: Boolean = false) =
            app.handset.store.ui.screens.homeCards(day, 0, found.take(swaps), recap.takeIf { nothingLeft }, nothingLeft).map { it::class.simpleName }
        assertEquals(listOf("CouldSave", "Today", "Submit", "Swap"), kinds(0, 4))
        assertEquals(listOf("CouldSave", "Today", "Submit", "Share"), kinds(1, 1))
        assertEquals("four things take turns", 4, (0L..3L).map { kinds(it, 0).last() }.toSet().size)
        assertEquals(listOf("CouldSave", "Today", "Submit", "Share"), kinds(0, 0))
        assertTrue("streaming before the rest", app.handset.store.data.repo.planOrder("netflix") < app.handset.store.data.repo.planOrder("chatgpt") && app.handset.store.data.repo.isAssistant("chatgpt") && !app.handset.store.data.repo.isAssistant("netflix"))
        assertEquals(listOf("Saved", "Today", "Submit", "Share"), kinds(0, 0, nothingLeft = true))
        // Every idea gets its turn.
        val seen = found.indices.flatMap { app.handset.store.ui.screens.homeCards(it * 2L, 0, found, null, false) }.filterIsInstance<app.handset.store.ui.screens.HomeCard.Swap>().map { it.idea }.toSet()
        assertEquals(found.toSet(), seen)
    }

    @Test
    fun claimable_listsTheStoreByName() {
        val all = app.handset.store.ui.screens.claimable(swapApps, "")
        assertEquals(swapApps.size, all.size)
        assertEquals("VLC", app.handset.store.ui.screens.claimable(swapApps, " vlc ").first().name)
        assertTrue(app.handset.store.ui.screens.claimable(listOf(swapApps.first().copy(id = "radar:x")), "").isEmpty())
    }

    @Test
    fun stories_fillThirtyDays() {
        val stories = app.handset.store.ui.screens.STORIES
        assertEquals(30, stories.size)
        assertEquals(30, stories.map { it.title }.toSet().size)
        val ids = java.io.File("src/main/assets/catalog.json").readText()
        stories.forEach { story ->
            assertEquals(story.title, 0, story.text.count { c -> c == '*' } % 2)
            assertTrue("too long to read at a glance: ${story.title}", story.text.length <= 120 && story.title.length <= 60)
            assertTrue(story.appId, Regex("\"id\":\\s*\"${story.appId}\"").containsMatchIn(ids))
            if (story.answers.isNotEmpty()) assertTrue(story.title, story.answers.size == 2 && story.right in 0..1)
        }
        // One for each day the app is opened, then from the start again.
        fun at(last: Int, lastDay: Long, today: Long) = app.handset.store.ui.screens.storyAt(last, lastDay, today)
        assertEquals(0, at(-1, 0, 20_000))
        assertEquals(0, at(0, 20_000, 20_000))
        assertEquals(1, at(0, 20_000, 20_009))
        assertEquals(0, at(29, 20_000, 20_001))
        assertEquals("no ads at all" to listOf(0..1, 7..12), app.handset.store.ui.screens.marked("*no* ads *at all*"))
    }

    @Test
    fun updateAlert_namesTheApps() {
        fun both(vararg names: String) = app.handset.store.engine.updateTitle(names.toList()) to app.handset.store.engine.updateText(names.toList())
        assertEquals("Aves has an update" to "Tap to install it.", both("Aves"))
        assertEquals("2 apps have updates" to "Aves and Kiss", both("Aves", "Kiss"))
        assertEquals("5 apps have updates" to "A, B and 3 more", both("A", "B", "C", "D", "E"))
    }

    @Test
    fun sundayNote_needsSomethingNew() {
        val note = app.handset.store.engine.WeekSummary
        val saved = app.handset.store.ui.screens.SavedSoFar(apps = 4, plans = 1, worth = 120.0, currency = "USD", adFree = 0, trackers = 0)
        assertNull("the same saving every week is no news", note.noteOf(saved, 0, 0, null))
        val updated = requireNotNull(note.noteOf(saved, 3, 1, null))
        assertEquals("3 apps updated this week", updated.title)
        assertTrue("120" in updated.text && "1 more is waiting." in updated.text)
        assertEquals("handset://updates", updated.link)
        val fresh = fakeApp("fresh", "Fresh", "org.fresh", UpgradeCategory.UTILITIES, TrustTier.VERIFIED_SOURCE).copy(addedAt = "2027-01-01", replaces = listOf("com.old"), stars = 5)
        assertEquals("New this week: Fresh", note.noteOf(null, 0, 0, fresh)?.title)
        assertEquals("handset://app/fresh", note.noteOf(null, 2, 0, fresh)?.link)

        val phone = OnPhone(packages = setOf("com.old", "org.mine"))
        val apps = listOf(fresh, fresh.copy(id = "stale", packageName = "org.stale", addedAt = "2026-11-01", stars = 99), fresh.copy(id = "mine", packageName = "org.mine", stars = 99))
        assertEquals("fresh", note.pickNew(apps, phone, "2026-12-27")?.id)
        assertNull(note.pickNew(apps, phone, "2027-01-02"))
    }

    @Test
    fun swapDone_asksToCancelOnlyWhatIsPaid() {
        fun lines(pays: Boolean, once: Boolean = false) = app.handset.store.ui.screens.SwapDone(
            "Free", "Old", originalHasAds = true, trackers = 1,
            price = app.handset.store.data.repo.SavingsQuote(30.0, "", once, "Old Plus"), pays = pays, currency = "USD",
        ).lines()
        assertTrue("cancel Old Plus" in lines(pays = true)[0])
        assertFalse("cancel" in lines(pays = false)[0])
        assertFalse("nothing to cancel after paying once", "cancel" in lines(pays = true, once = true)[0])
        assertEquals(3, lines(pays = true).size)
    }

    @Test
    fun whatPeopleWatchComesFirstAndAssistantsLast() {
        val receipt = ReceiptEngine.recalculateTotals(
            ReceiptResult(
                listOf(paidLine("chatgpt", 240.0), paidLine("canva", 120.0), paidLine("spotify", 130.0), paidLine("youtube", 160.0, changed = true), paidLine("netflix", 90.0)),
                0.0, "USD", true, true, "", null,
            ),
        )
        assertEquals(listOf("netflix", "youtube", "spotify", "canva", "chatgpt"), app.handset.store.ui.screens.easiestFirst(receipt).map { it.plan })
        val prices = java.io.File("src/main/assets/prices.json").readText()
        listOf("netflix", "youtube", "spotify", "yt_music", "chatgpt", "claude", "gemini").forEach { assertTrue(it, "\"$it\"" in prices) }
    }

    @Test
    fun theDoneCardSaysNothingAboutMoney() {
        val saved = app.handset.store.ui.screens.SavedSoFar(apps = 4, plans = 3, worth = 300.0, currency = "USD", adFree = 2, trackers = 1)
        assertEquals("You replaced 3 paid apps" to "2 without ads · 1 tracker gone", saved.doneLines())
        assertEquals("Your swaps are working" to "2 without ads", saved.copy(plans = 0, worth = 0.0, trackers = 0).doneLines())
    }

    @Test
    fun madeUpLoginsFitTheServerAndDiffer() {
        val easy = app.handset.store.data.repo.EasyAccount
        val names = List(3000) { easy.username() } + List(3000) { easy.username(longer = true) }
        assertEquals("only plain letters", emptyList<String>(), names.filterNot { Regex("[a-z]{5,24}").matches(it) })
        val passwords = List(500) { easy.password() }
        assertTrue(passwords.all { Regex("([a-zA-Z2-9!@#%*+=?]{4}-){3}[a-zA-Z2-9!@#%*+=?]{4}").matches(it) })
        assertTrue(passwords.all { made -> made.any(Char::isDigit) && made.any(Char::isUpperCase) && made.any(Char::isLowerCase) && made.any { it in "!@#%*+=?" } })
        assertTrue(passwords.none { made -> made.any { it in "0O1lI" } })
        assertEquals(500, passwords.toSet().size)
    }

    @Test
    fun aSavedLoginNeverPrintsItsPassword() {
        val login = app.handset.store.data.repo.SavedLogin("calmfox1234", "abcd-EFGH-2345-jkmn", "KEY-1")
        assertFalse("abcd" in login.toString() || "KEY-1" in login.toString())
        assertTrue("abcd-EFGH-2345-jkmn" in login.note && "KEY-1" in login.note)
        assertFalse("Recovery" in login.copy(recoveryKey = "").note)
    }

    @Test
    fun earnNoteSaysWhatThePointsBring() {
        fun note(points: Int?, adding: Int) = app.handset.store.ui.screens.earnNote(points, adding)
        assertTrue("free account" in note(null, 50))
        assertTrue(note(0, 50).startsWith("That makes you Helper"))
        assertTrue(note(10, 5).startsWith("40 points to Helper"))
        assertTrue("gold app icon" in note(240, 10))
        assertTrue("highest" in note(750, 5))
    }
}
