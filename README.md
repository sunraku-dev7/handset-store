<div align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="128" alt="Handset Store icon" />
  <h1>Handset Store</h1>
  <p>A free, open-source app store for Android. It finds free apps that can replace the ones you pay for, and keeps them up to date.</p>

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
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01_home_savings.png" width="250" alt="Home, with what the free apps could save in a year" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/02_app_page.png" width="250" alt="The page of an app, with the amount saved and the ads it takes out" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/03_tv_and_pc.png" width="250" alt="Free apps for a TV or a computer" />
</p>
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/04_stores.png" width="250" alt="Morphe builds in Stores" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/05_my_phone.png" width="250" alt="My Phone, with starter kits" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/06_community.png" width="250" alt="Community blogs" />
</p>

---

## What Handset Store does

### Find apps
- Browse more than **1,400 apps**: open-source apps, patched builds from Morphe and Reseam, and **412 apps that work with Shizuku**, a helper that lets apps do more without root.
- See free apps for an **Android TV or a computer** and send them over with a short address. No cable needed.
- Open a GitHub, GitLab, Codeberg, F-Droid or IzzyOnDroid link with Handset, and it picks the file that fits your phone.
- Share a web page to Handset to get a list of the apps it mentions.

### Save money
- Handset looks at the apps on your phone and adds up what free ones could save you in a year. YouTube Morphe, for example, replaces YouTube Premium at $159.99 a year.
- The scan stays on your phone.
- An app page shows an amount only when the app replaces that paid plan.

### Keep apps up to date
- All updates are on one page. If an update was made by someone else than your copy, Handset asks before it replaces anything.
- Follow any project in **Radar**. Apps you installed from a file are added when their source is found and the signing key matches your copy.
- Skip one version of an app, or all of its updates.
- Choose how apps install: Android asks each time, they install by themselves with Shizuku or root, or another installer app such as InstallerX takes over.

### Clean up your phone
- Remove apps that came with your phone, without root, through Shizuku. Each one is marked `Safe`, `Advanced` or `Expert`, using the lists of UAD-ng.
- Check an APK before you install it: its trackers, what it can ask for, who signed it, and whether it fits your phone.

### Community
- Rate and review apps, vote, comment, and read or write short guides.
- Suggest an app with its link. You don't need a GitHub account.
- An account takes a username and a password, and no email address.

### For developers
- Confirm that an app is yours by adding a code to the project, in a small `handset.txt` file. You can delete it afterwards.
- See your app's reviews, reported problems and GitHub downloads, and answer reviews.
- Edit your app's page: name, description, icon, screenshots, website and category.

---

## Download

- **APK:** [latest release](https://github.com/sunraku-dev7/handset-store/releases/latest)
- **SHA-256:** in the notes of each release, so you can check the file you downloaded.

---

## Repo layout

- `app/` - Android client in Kotlin and Jetpack Compose (Store, Morphe/Reseam/Shizuku tabs, Audit & Receipt, Plan, Debloater, Community, Radar, Offline APK Inspector, Installer)
- `catalog-pipeline/` - Python scripts to resolve upstream releases and build the independent catalog data plane (`build_catalog.py`, `nullforge.py`, `trust.py`, `platforms.py`, `sources.json`)
- `worker/` - Cloudflare Worker and Turso (`libSQL`) / `handset-news` static-pulse backend for Community posts, comments, accounts, app submissions, share cards, and remote notices

Apps are downloaded from the place they were published. Handset does not change those files or host copies of them. Free apps found only on Google Play are fetched with [gplayapi](https://gitlab.com/AuroraOSS/gplayapi), without a Google account.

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

- **App list & build links:** built from [F-Droid](https://f-droid.org), [IzzyOnDroid](https://apt.izzysoft.de/fdroid), [AndroidFossApps](https://github.com/f3ffo/AndroidFossApps) (GPL-3.0), [NullForge](https://github.com/nullcpy/nullcpy.github.io) (GPL-3.0), [Reseam](https://github.com/FiorenMas/Revanced-And-Revanced-Extended-Non-Root) (GPL-3.0), Morphe, MicroG-RE, and each app's own pages; APKs resolve straight from those upstream releases without rehosting third-party binaries
- **UI and effects:** [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) with its Backdrop library, and [chrisbanes/haze](https://github.com/chrisbanes/haze) (Apache-2.0)
- **System & data sources:** [Shizuku](https://github.com/RikkaApps/Shizuku) (Apache-2.0), [Shizuku API](https://github.com/RikkaApps/Shizuku-API) (MIT), [awesome-shizuku](https://github.com/timschneeb/awesome-shizuku) (CC BY-SA 3.0), [Universal Android Debloater Next Generation (UAD-ng)](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation) (GPL-3.0), [gplayapi](https://gitlab.com/AuroraOSS/gplayapi) (GPL-3.0), and [Exodus Privacy](https://reports.exodus-privacy.eu.org)
- **Fonts:** [JetBrains Mono](https://github.com/JetBrains/JetBrainsMono), [Plus Jakarta Sans](https://github.com/tokotype/PlusJakartaSans), and [Space Grotesk](https://github.com/floriankarsten/space-grotesk) (SIL OFL-1.1)
- **Retired (not used since 2.0.4):** catalog data up to 2.0.3 used the schema and baseline entries of [RookieEnough/Orion-Data](https://github.com/RookieEnough/Orion-Data) (GPL-3.0), and the early idea came from [RookieEnough/Orion-Store](https://github.com/RookieEnough/Orion-Store). The catalog is now built in [`catalog-pipeline/`](catalog-pipeline/).
