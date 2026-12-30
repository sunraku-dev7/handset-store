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
- Browse **516 apps** across open-source releases, NullForge Morphe builds (with MicroG-RE setup right at the top), and pre-built Reseam builds, alongside a dedicated **412-app Shizuku catalog** featuring tools like `SD Maid SE`, `Canta`, `Material Files`, and `InstallerX revived`.
- Track any GitHub, GitLab, Codeberg, F-Droid, or Play Store (via APKMirror) package directly from upstream in the **Radar** tab.
- Choose between device architectures (`Universal`, `arm64-v8a`, `armeabi-v7a`) with recommendations for your phone, queue background downloads, and install standard or split APKs cleanly.

### On-device Audit and Savings Receipt
- Scans your installed packages locally on-device with zero uploads.
- Flags embedded ad and analytics tracker SDKs and matches open-source or community alternatives (including one-tap **Privacy Essentials** and **DeGoogle** starter packs).
- Prints an itemized **Upgrade Receipt** estimating Year-1 savings in your currency (for example, switching to `YouTube Morphe` estimates `$191.88/yr` saved over YouTube Premium) that you can export as a PNG or share.

### Non-root Debloater and System Tools
- Remove or disable pre-installed bloatware using Shizuku with **UAD-ng** safety tiers (`Safe`, `Advanced`, `Expert`) and inspect device system info inside the **Upgrade** tab.

### Community Blogs, Requests, and Share Cards
- Read and write plain-language walkthroughs (such as *"What is Shizuku?"*, `Bitwarden`, and `Aegis`) written so less technical users can set up privacy and utility apps easily.
- Submit apps for review, vote or comment in the community, and build **Share Cards** that display curated app lists cleanly with direct links.
- Sign in across devices using only a username and password, with no email address required.

### Standalone engine and offline APK inspector
- Runs on its own standalone core engine for catalog syncing, offline APK inspection, split archive extraction, Shizuku privileged installs, and release tracking, with no outside store engine dependencies.
- Inspect any APK offline before installing to view permissions, native libraries, signing certificate hashes, and 16 KB page alignment, or run an optional VirusTotal lookup.
- Switch between **Liquid Glass** and standard **Material** themes in Settings.

---

## Latest release (`v2.0.3`)

Sorry for the frequent updates right now, just getting device-specific install bugs fixed as they come in.

- **APK Download:** [Handset Store Latest Release](https://github.com/sunraku-dev7/handset-store/releases/latest)
- **v2.0.3 SHA-256:** `b59142b8dcbf8558ff999c7528097b3a7372946e36cf94badae20f5a33364047`

---

## Repo layout

- `app/` - Android client in Kotlin and Jetpack Compose (Store, Morphe/Reseam/Shizuku tabs, Audit & Receipt, Plan, Debloater, Community, Radar, Offline APK Inspector, Installer)
- `catalog-pipeline/` - Python scripts to resolve upstream releases and build the catalog data plane (`build_catalog.py`, `nullforge.py`, `sources.json`)
- `worker/` - Cloudflare Worker and D1 SQL schema backing Community posts, comments, accounts, app submissions, share cards, and remote notices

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

- **Inspiration & catalog baseline:** Inspired by [RookieEnough/Orion-Store](https://github.com/RookieEnough/Orion-Store); the catalog JSON schema and baseline entries in `app/src/main/assets/catalog.json` and `catalog-pipeline/sources.json` are derived from [RookieEnough/Orion-Data](https://github.com/RookieEnough/Orion-Data) (GPL-3.0).
- **UI and effects:** [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass), [Kyant0/Backdrop](https://github.com/Kyant0/Backdrop), and [chrisbanes/haze](https://github.com/chrisbanes/haze) (Apache-2.0)
- **System & data sources:** [Shizuku](https://github.com/RikkaApps/Shizuku) (Apache-2.0), [awesome-shizuku](https://github.com/timschneeb/awesome-shizuku) (CC BY-SA 3.0), [Universal Android Debloater Next Generation (UAD-ng)](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation) (GPL-3.0), and [Exodus Privacy](https://reports.exodus-privacy.eu.org)
- **Fonts:** [JetBrains Mono](https://github.com/JetBrains/JetBrainsMono), [Plus Jakarta Sans](https://github.com/tokotype/PlusJakartaSans), and [Space Grotesk](https://github.com/floriankarsten/space-grotesk) (SIL OFL-1.1)
- **Upstream apps & builds:** Downloads link directly to upstream developers and community build projects including F-Droid, Morphe, NullForge, Reseam, and MicroG-RE without rehosting third-party binaries.
