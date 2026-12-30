<div align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="128" alt="Handset Store icon" />
  <h1>Handset Store</h1>
  <p>Free, open-source Android app store, subscription savings scanner, non-root debloater, and community hub built in Kotlin and Jetpack Compose.</p>

  <p>
    <a href="https://github.com/sunraku-dev7/handset-store/releases/latest">
      <img src="https://img.shields.io/github/v/release/sunraku-dev7/handset-store?label=Latest%20APK&color=2563eb&style=for-the-badge" alt="Latest Release" />
    </a>
    <a href="https://github.com/sunraku-dev7/handset-store/releases">
      <img src="https://img.shields.io/github/downloads/sunraku-dev7/handset-store/total?label=Downloads&color=16a34a&style=for-the-badge" alt="GitHub Downloads" />
    </a>
    <a href="LICENSE">
      <img src="https://img.shields.io/badge/License-GPL--3.0-f97316?style=for-the-badge" alt="GPL-3.0 License" />
    </a>
  </p>

  <p>
    <strong>Android 8.0+</strong> ·
    <a href="https://github.com/sunraku-dev7/handset-store/releases/latest"><strong>Download Latest APK</strong></a>
  </p>
</div>

---

## Screenshots

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01_youtube_morphe.png" width="250" alt="YouTube Morphe savings and ad-block breakdown" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/02_upgrade_receipt.png" width="250" alt="Handset Upgrade Receipt showing yearly savings" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/03_stores_morphe.png" width="250" alt="Stores Morphe Media apps list" />
</p>
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/04_community_blogs.png" width="250" alt="Community Blogs in plain language" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/05_shizuku_apps.png" width="250" alt="412 Shizuku apps section" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/06_upgrade_debloat.png" width="250" alt="Non-root Shizuku Debloater" />
</p>

---

## What Handset Store does

### Stores and release tracking
- Browse **1,300+ apps** across open-source releases, NullForge Morphe builds (with MicroG-RE right at the top), and pre-built Reseam builds, alongside a **412-app Shizuku list** that includes `SD Maid SE`, `Canta`, `Material Files`, and `InstallerX revived`.
- Track any GitHub, GitLab, Codeberg, F-Droid, or Play Store (via APKMirror) package from upstream in the **Radar** tab.
- Apps you installed from a file are added to Radar when you open Handset. To find where they come from, it looks up their names on GitHub and only adds a project whose file has the same signing key as your copy.
- Pick between device architectures (`Universal`, `arm64-v8a`, `armeabi-v7a`) with recommendations for your phone, queue background downloads, and install standard or split APKs.

### On-device Audit and Savings Receipt
- Scans your installed packages locally on the phone with nothing uploaded.
- Flags embedded ad and analytics tracker SDKs and matches open-source or community alternatives, including one-tap **Privacy Essentials** and **DeGoogle** starter packs.
- Builds an itemized **Upgrade Receipt** estimating Year-1 savings in your currency (for example, switching to `YouTube Morphe` estimates `$191.88/yr` saved over YouTube Premium) that you can export as a PNG or share.

### Non-root Debloater and System Tools
- Remove or disable pre-installed bloatware using Shizuku with **UAD-ng** safety tiers (`Safe`, `Advanced`, `Expert`) and check device details in the **Upgrade** tab.

### Community Blogs, Requests, and Share Cards
- Read and write plain-language walkthroughs (such as *"What is Shizuku?"*, `Bitwarden`, and `Aegis`) so less technical users can set up privacy and utility apps without guesswork.
- Submit apps for review, vote or comment in the community, and build **Share Cards** that list curated apps with direct links.
- Sign in across devices using only a username and password, with no email address required.

### Local engine and offline APK inspector
- Handles catalog syncing, offline APK inspection, split archive extraction, Shizuku installs, and release tracking locally on-device. Free apps found only on Google Play are fetched with [gplayapi](https://gitlab.com/AuroraOSS/gplayapi), without a Google account.
- Inspect any APK offline before installing to see the trackers inside, what it can ask for, who signed it, and whether it fits your phone. You can also check it with VirusTotal using your own key.
- Switch between **Liquid Glass** and standard **Material** themes in Settings.

---

## Latest release (`v2.0.4`)

- **APK Download:** [Handset Store Latest Release](https://github.com/sunraku-dev7/handset-store/releases/latest)
- **SHA-256:** Published alongside the `v2.0.4` release notes on GitHub Releases.

---

## Repo layout

- `app/` - Android client in Kotlin and Jetpack Compose (Store, Morphe/Reseam/Shizuku tabs, Audit & Receipt, Plan, Debloater, Community, Radar, Offline APK Inspector, Installer)
- `catalog-pipeline/` - Python scripts to resolve upstream releases and build the independent catalog data plane (`build_catalog.py`, `nullforge.py`, `trust.py`, `sources.json`)
- `worker/` - Cloudflare Worker and Turso (`libSQL`) / `handset-news` static-pulse backend for Community posts, comments, accounts, app submissions, share cards, and remote notices

App downloads resolve directly from upstream GitHub, GitLab, Codeberg, F-Droid, and community build releases without modifying or rehosting third-party binaries.

---

## Building from source

```bash
./gradlew :app:assembleRelease
```

Unit tests:

```bash
./gradlew :app:testDebugUnitTest
python3 catalog-pipeline/build_catalog.py --self-test
node worker/test.mjs
```

---

## License and credits

Handset Store is licensed under **GPL-3.0**. See [LICENSE](LICENSE) and [NOTICE](NOTICE) for full notices and third-party license text.

- **Inspiration:** [RookieEnough/Orion-Store](https://github.com/RookieEnough/Orion-Store). Versions up to 2.0.3 used a catalog schema and baseline entries derived from [RookieEnough/Orion-Data](https://github.com/RookieEnough/Orion-Data) (GPL-3.0). From 2.0.4 onward, the catalog is built independently in [`catalog-pipeline/`](catalog-pipeline/).
- **App list & build links:** built from [F-Droid](https://f-droid.org), [IzzyOnDroid](https://apt.izzysoft.de/fdroid), [AndroidFossApps](https://github.com/f3ffo/AndroidFossApps) (GPL-3.0), [NullForge](https://github.com/nullcpy/nullcpy.github.io) (GPL-3.0), [Reseam](https://github.com/FiorenMas/Revanced-And-Revanced-Extended-Non-Root) (GPL-3.0), Morphe, MicroG-RE, and each app's own pages; APKs resolve straight from those upstream releases without rehosting third-party binaries
- **UI and effects:** [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass), [Kyant0/Backdrop](https://github.com/Kyant0/Backdrop), and [chrisbanes/haze](https://github.com/chrisbanes/haze) (Apache-2.0)
- **System & data sources:** [Shizuku](https://github.com/RikkaApps/Shizuku) (Apache-2.0), [Shizuku API](https://github.com/RikkaApps/Shizuku-API) (MIT), [awesome-shizuku](https://github.com/timschneeb/awesome-shizuku) (CC BY-SA 3.0), [Universal Android Debloater Next Generation (UAD-ng)](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation) (GPL-3.0), [gplayapi](https://gitlab.com/AuroraOSS/gplayapi) (GPL-3.0), and [Exodus Privacy](https://reports.exodus-privacy.eu.org)
- **Fonts:** [JetBrains Mono](https://github.com/JetBrains/JetBrainsMono), [Plus Jakarta Sans](https://github.com/tokotype/PlusJakartaSans), and [Space Grotesk](https://github.com/floriankarsten/space-grotesk) (SIL OFL-1.1)
