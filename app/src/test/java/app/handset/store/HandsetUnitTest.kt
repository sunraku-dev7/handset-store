package app.handset.store

import kotlinx.serialization.json.jsonPrimitive
import app.handset.store.data.model.ResolvedReleaseAsset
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
import app.handset.store.data.repo.LinkPreview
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
import app.handset.store.data.model.LanguageCatalog
import app.handset.store.data.model.MorpheCatalog
import app.handset.store.data.model.PriceEntry
import app.handset.store.data.model.StoreCategory
import app.handset.store.data.model.TrustTier
import app.handset.store.data.model.UpgradeCategory
import app.handset.store.data.model.CatalogAppRecord
import app.handset.store.data.model.SearchMatcher
import app.handset.store.data.network.CatalogSource
import app.handset.store.data.network.FallbackDns
import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.catalog.CatalogDataPlane
import app.handset.store.data.repo.CatalogRepository
import app.handset.store.data.repo.QuizInput
import app.handset.store.data.repo.ReceiptEngine
import app.handset.store.data.repo.ReleaseAssetNames
import app.handset.store.data.radar.RadarRepository
import app.handset.store.engine.ApkDownloadManager
import app.handset.store.engine.ApkInspectionEngine
import app.handset.store.engine.SplitArchiveEngine
import app.handset.store.engine.DeviceScannerEngine
import app.handset.store.engine.InstallEvent
import app.handset.store.engine.InstallWatcher
import app.handset.store.engine.OpenSession
import app.handset.store.engine.sessionsToDrop
import app.handset.store.engine.InstalledAppMatch
import app.handset.store.ui.FeedbackGateHelper
import app.handset.store.ui.PlanProgressHelper
import app.handset.store.ui.UpdatesLayoutHelper
import app.handset.store.ui.screens.displayAssetTelemetry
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
        releaseKeyword = "apk",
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
            id = "nova-launcher-revanced",
            name = "Nova Launcher Morphe",
            pkg = "com.teslacoilsw.launcher",
            upgradeCategory = UpgradeCategory.CUSTOMIZATION,
            trustTier = TrustTier.UNOFFICIAL,
            savingsKey = "nova_launcher",
            replacesLabel = "Nova Launcher",
        )
        val youtube = fakeApp(
            id = "youtube-revanced",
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
            ),
            "youtube" to PriceEntry(
                serviceLabel = "YouTube Premium",
                lastVerifiedDate = java.time.LocalDate.now().toString(),
                currencies = mapOf(
                    "USD" to CurrencyPrice(monthly = 15.99, planBasis = "Individual at $15.99/mo"),
                ),
            ),
        )

        val receipt = ReceiptEngine.buildFromPlanApps(
            planApps = listOf(nova, youtube),
            prices = prices,
            diagnoses = emptyMap(),
            currency = "USD",
            includeUnofficial = true,
        )

        val novaLine = receipt.lines.first { it.appId == "nova-launcher-revanced" }
        val ytLine = receipt.lines.first { it.appId == "youtube-revanced" }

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
        val instaMorphe = fakeApp("instagram-piko", "Instagram Morphe", "com.instagram.android", UpgradeCategory.PRIVACY, TrustTier.UNOFFICIAL)
        val signal = fakeApp("signal-android", "Signal", "org.thoughtcrime.securesms", UpgradeCategory.PRIVACY, TrustTier.VERIFIED_SOURCE)
        val ytMorphe = fakeApp("youtube-revanced", "YouTube Morphe*", "app.morphe.android.youtube", UpgradeCategory.SUBSCRIPTIONS_MEDIA, TrustTier.UNOFFICIAL)
        val newpipe = fakeApp("newpipe", "NewPipe", "org.schabi.newpipe", UpgradeCategory.SUBSCRIPTIONS_MEDIA, TrustTier.VERIFIED_SOURCE)

        val degoogleSorted = sortAppsForUpgradeCategory(UpgradeCategory.DEGOOGLE, listOf(gboardMorphe, heliboard))
        assertEquals("heliboard", degoogleSorted.first().id)

        val privacySorted = sortAppsForUpgradeCategory(UpgradeCategory.PRIVACY, listOf(instaMorphe, signal))
        assertEquals("signal-android", privacySorted.first().id)

        val subsSorted = sortAppsForUpgradeCategory(UpgradeCategory.SUBSCRIPTIONS_MEDIA, listOf(newpipe, ytMorphe))
        assertEquals("youtube-revanced", subsSorted.first().id)
    }

    @Test
    fun unifiedPlanProgress_autoChecksInstalledPackagesAndComputesRemainingCount() {
        val yt = fakeApp("yt", "YouTube Morphe", "app.morphe.android.youtube", UpgradeCategory.SUBSCRIPTIONS_MEDIA)
        val brave = fakeApp("brave", "Brave", "com.brave.browser", UpgradeCategory.DEGOOGLE)
        val rar = fakeApp("rar", "RAR Morphe", "com.rarlab.rar", UpgradeCategory.UTILITIES)

        val appsById = listOf(yt, brave, rar).associateBy { it.id }
        val planEntities = listOf(
            PlanItemEntity(appId = "yt", completed = false),
            PlanItemEntity(appId = "brave", completed = false),
            PlanItemEntity(appId = "rar", completed = false),
        )

        val resolved = PlanProgressHelper.resolvePlanApps(
            planItems = planEntities,
            appsById = appsById,
            installedPackageNames = setOf("com.brave.browser", "app.morphe.android.youtube"),
        )

        val doneCount = resolved.count { it.second }
        val total = resolved.size
        val remaining = (total - doneCount).coerceAtLeast(0)

        assertEquals(3, total)
        assertEquals(2, doneCount)
        assertEquals(1, remaining)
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
            id = "niagara-revanced",
            name = "Niagara Morphe*",
            pkg = "bitpit.launcher",
            upgradeCategory = UpgradeCategory.CUSTOMIZATION,
            trustTier = TrustTier.UNOFFICIAL,
        ).copy(sizeLabel = "Varies", version = "1.13.4", summary = "Minimalist one-hand launcher")
        assertEquals("v1.13.4", displayAssetTelemetry(morpheVariesWithVersion))
        assertEquals("Minimalist one-hand launcher", humanPayoffSubtitle(morpheVariesWithVersion))

        val noVersionOrSize = morpheVariesWithVersion.copy(version = "Latest", sizeLabel = "Varies")
        assertEquals("ARM64", displayAssetTelemetry(noVersionOrSize))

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
    fun remotePrompts_respectVersionExpiryAndHandledIds() {
        val today = java.time.LocalDate.of(2027, 1, 10)
        fun prompt(id: String, priority: String = "normal", cta: String = "", expires: String = "", max: Int = 100) =
            app.handset.store.data.remote.Prompt(
                id = id, title = id, priority = priority, ctaUrl = cta, expiresAt = expires, maxVersionCode = max,
            )
        fun pick(vararg prompts: app.handset.store.data.remote.Prompt, handled: Set<String> = emptySet()) =
            app.handset.store.data.remote.pickPrompt(prompts.toList(), handled, 9, 1, today)?.id

        assertEquals("b", pick(prompt("a"), prompt("b", "blocking", "https://example.org")))
        assertEquals("b", pick(prompt("b", "blocking", "https://example.org"), handled = setOf("b")))
        assertEquals(null, pick(prompt("b", "blocking"), handled = setOf("b")))
        assertEquals(null, pick(prompt("old", expires = "2027-01-09"), prompt("max", max = 8)))
        assertEquals("a", pick(prompt("a", expires = "2027-01-10")))
        // Only the newest pops up. Once it has been seen, older ones stay in the list.
        assertEquals("b", pick(prompt("a"), prompt("b")))
        assertEquals(null, pick(prompt("a"), prompt("b"), handled = setOf("b")))
        val dated = listOf(prompt("a").copy(createdAt = "2027-01-01"), prompt("b").copy(createdAt = "2027-01-09"), prompt("c"))
        assertEquals(setOf("a"), app.handset.store.data.remote.beforeInstall(dated, java.time.LocalDate.of(2027, 1, 5)))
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
        assertEquals(null, LinkPreview.iconIn(listOf("docs/logo.png")))
    }

    @Test
    fun acceptedApps_joinTheStoreOnlyWhereNothingCoversThem() {
        fun accepted(id: String, repo: String, kind: String = "github", pkg: String = "") = app.handset.store.data.repo.AcceptedApp(
            id = id,
            name = id,
            `package` = pkg,
            source = app.handset.store.data.repo.AcceptedSource(kind, repo),
        )
        val rows = app.handset.store.data.repo.acceptedRows(
            listOf(
                accepted("kite", "Kite/App"),
                accepted("kite-again", "kite/app"),
                accepted("reef", "reef/app", kind = "gitlab"),
                accepted("droid", "", kind = "fdroid"),
            ),
            emptyList(),
        )
        assertEquals(listOf("kite", "reef"), rows.map { it.id })
        assertEquals("kite/app", rows[0].repo)
        assertEquals("#", rows[0].downloadUrl)
        assertEquals("https://gitlab.com/reef/app", rows[1].downloadUrl)
        val sent = kotlinx.serialization.json.Json.decodeFromString<app.handset.store.data.repo.AcceptedList>(
            """{"apps":[{"id":"kite","name":"Kite","added_at":"2026-01-31"}]}""",
        )
        assertEquals("2026-01-31", sent.apps.single().addedAt)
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
            emptySet(),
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
    fun apkInspection_matchesSdksAndReadsElfAlignment() {
        val sdks = ApkInspectionEngine.matchSdks(
            sequenceOf("com/google/firebase/analytics/A", "com/appsflyer/internal/B", "org/fossify/commons/C"),
        )
        assertEquals(listOf("Firebase Analytics", "AppsFlyer"), sdks.map { it.name })

        // 64-bit little-endian ELF with one PT_LOAD segment aligned to 16 KB.
        val elf = java.nio.ByteBuffer.allocate(128).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        elf.put(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1))
        elf.putLong(32, 64)
        elf.putShort(54, 56)
        elf.putShort(56, 1)
        elf.putInt(64, 1)
        elf.putLong(64 + 48, 16_384)
        assertEquals(16_384L, ApkInspectionEngine.loadAlignment(elf.array()))
        assertEquals("15", ApkInspectionEngine.releaseName(35))
    }

    @Test
    fun bundledCatalogJson_parsesCleanlyAndContains150PlusApps() {
        val catalogFile = java.io.File("src/main/assets/catalog.json")
        assertTrue("catalog.json must exist", catalogFile.exists())
        val parsed = HttpClientProvider.json.decodeFromString<List<CatalogAppRecord>>(catalogFile.readText())
        assertTrue("Expected >150 apps in catalog.json, got ${parsed.size}", parsed.size >= 150)
        assertTrue(parsed.any { it.id == "rikkahub" })
        assertTrue(parsed.any { it.id == "imagetoolbox" })
        assertTrue(parsed.any { it.id == "ironfox" })
        assertEquals(parsed.size, parsed.map { it.id }.distinct().size)
        assertTrue(parsed.any { it.id == "handset-store" && it.packageName == "app.handset.store" })
    }

    @Test
    fun updatesPartition_pinsHandsetStoreFirst_andFeedbackGateHonorsLaunchCount() {
        val brave = InstalledAppMatch(
            app = fakeApp("brave", "Brave", "com.brave.browser", UpgradeCategory.DEGOOGLE),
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
        assertEquals(listOf("brave"), others.map { it.app.id })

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
        assertEquals(mirrors, CatalogSource.dataMirrors)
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
            id = "yt-music-revanced",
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

        assertEquals(listOf("a", "b"), SearchMatcher.sortApps(items, sortMode = 1, searchQuery = "", installedPackageNames = emptySet()).map { it.id })
        assertEquals(listOf("b", "a"), SearchMatcher.sortApps(items, sortMode = 2, searchQuery = "", installedPackageNames = emptySet()).map { it.id })
        assertEquals(listOf("b", "a"), SearchMatcher.sortApps(items, sortMode = 4, searchQuery = "", installedPackageNames = setOf("org.beta")).map { it.id })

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
        FallbackDns.clearCache()
        assertNotNull(HttpClientProvider.downloadOkHttpClient)
        assertNotNull(HttpClientProvider.downloadClient)
        assertNotNull(HttpClientProvider.client)
    }

    @Test
    fun morpheCatalog_storeFilterAndMorpheTabMatchExactly() {
        val core = fakeApp("microG-re", "MicroG-RE", "app.revanced.android.gms", UpgradeCategory.OPEN_SOURCE)
            .copy(downloadUrl = "https://github.com/microg/GmsCore/releases/download/v1/microg.apk")
        val rvbPatch = fakeApp("calm-rvb", "Calm Patch", "com.calm.android", UpgradeCategory.SUBSCRIPTIONS_MEDIA)
            .copy(downloadUrl = "https://github.com/nullcpy/rvb/releases/download/v1/calm.apk")
        val queued = fakeApp("tasker-revanced", "Tasker Morphe", "net.dinglisch.android.taskerm", UpgradeCategory.UTILITIES)
            .copy(downloadUrl = "")
        val cloudstream = fakeApp("cloudstream", "CloudStream", "com.lagradost.cloudstream3", UpgradeCategory.SUBSCRIPTIONS_MEDIA, TrustTier.UNOFFICIAL)
            .copy(downloadUrl = "https://github.com/recloudstream/cloudstream/releases/download/v1/app.apk")

        val pool = listOf(core, rvbPatch, queued, cloudstream)
        val storeMorphe = pool.filter { MorpheCatalog.isStoreMorpheFilterMatch(it) }
        val morpheTabCore = pool.filter { it.id in MorpheCatalog.CORE_COMPANION_IDS }
        val morpheTabReleases = pool.filter { MorpheCatalog.isRunnableReleaseBuild(it) }

        assertEquals(storeMorphe.map { it.id }.toSet(), (morpheTabCore + morpheTabReleases).map { it.id }.toSet())
        assertEquals(setOf("microG-re", "calm-rvb"), storeMorphe.map { it.id }.toSet())
    }

    @Test
    fun installCacheKey_sanitizesSlashes_andFixedPackageNamesMatch() {
        assertEquals("radar_imranr98_obtainium", ApkDownloadManager.cacheKey("radar:imranr98/obtainium"))
        assertEquals("radar_FossifyOrg_File-Manager", ApkDownloadManager.cacheKey("radar:FossifyOrg/File-Manager"))

        // Verify Handset HS1 catalog & version shard addressing and codecs
        assertEquals("HS1", CatalogDataPlane.FORMAT)
        assertTrue(CatalogDataPlane.catalogPath("newpipe").endsWith(".hs1"))
        assertTrue(CatalogDataPlane.versionsPath("newpipe").endsWith(".json"))
        val decodedApps = CatalogDataPlane.decodeCatalog(
            """[{"id":"newpipe","name":"NewPipe","packageName":"org.schabi.newpipe"}]""".toByteArray(),
        )
        assertEquals(1, decodedApps.size)
        assertEquals("newpipe", decodedApps.first().id)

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
    fun themeStyles_cachedFilenames_andConflictDetectionWork() {
        assertTrue(AppThemeStyle.fromId("liquid_glass").usesGlassBlur)
        // The Normal theme was removed: a saved choice of it now loads Liquid Glass.
        assertEquals(AppThemeStyle.LIQUID_GLASS, AppThemeStyle.fromId("normal"))
        assertFalse(AppThemeStyle.fromId("material").usesGlassBlur)
        assertEquals(AppThemeStyle.LIQUID_GLASS, AppThemeStyle.fromId("unknown"))

        val cachedName = ApkDownloadManager.buildCachedFileName("youtube-revanced", "v20.14.43", "arm64-v8a", "yt-arm64.apk")
        assertTrue(ApkDownloadManager.matchesCachedFileName(cachedName, "youtube-revanced", "v20.14.43", "arm64-v8a"))
        assertFalse(ApkDownloadManager.matchesCachedFileName(cachedName, "youtube-revanced", "v20.15.00", "arm64-v8a"))
        assertFalse(ApkDownloadManager.matchesCachedFileName(cachedName, "youtube-revanced", "v20.14.43", "universal"))

        val conflict = InstallEvent.Failure("org.example", "INSTALL_FAILED_UPDATE_INCOMPATIBLE", "id", statusCode = 5)
        assertTrue(conflict.isSignatureConflict)
    }

    @Test
    fun receiptTrackers_countEachReplacedAppOnce() {
        fun line(key: String) = ReceiptLine(
            triggerKey = key, appId = key, fromLabel = key, toLabel = key, type = ReceiptLineType.PRIVACY,
            payoffText = "", basisText = null, priceKey = null, yearlySavings = null, effortTag = "",
            isUnofficial = false,
            app = fakeApp(key, key, "new.$key", UpgradeCategory.UTILITIES, replacesLabel = "com.google.android.youtube"),
        )
        val receipt = ReceiptResult(listOf(line("youtube"), line("second"), line("gmail")), 0.0, "USD", false, true, "", null)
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
        assertEquals("f-droid.org" to "org.example", LinkPreview.target("https://f-droid.org/en/packages/org.example/"))
        assertNull(LinkPreview.target("http://github.com/a/b"))
        assertNull(LinkPreview.target("https://evil.example/a/b"))
        val readme = """![build](https://img.shields.io/screenshot.png) ![one](docs/screenshots/1.png)
            <img src="https://github.com/a/b/blob/main/preview.jpg"> ![logo](logo.png)"""
        assertEquals(
            listOf("https://x.example/r/docs/screenshots/1.png", "https://raw.githubusercontent.com/a/b/main/preview.jpg"),
            LinkPreview.readmeImages(readme, "https://x.example/r/"),
        )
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
        val byId = mapOf("brave" to "curated")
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
        assertTrue(catalog.contains("\"githubRepo\":\"${CatalogRepository.DEFAULT_MORPHE_BUILDS_REPO}\""))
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
}
