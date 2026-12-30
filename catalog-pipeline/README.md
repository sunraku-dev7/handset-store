# Catalog pipeline

Builds the static JSON files that the Android app reads from the `data` branch.

## How it works

1. `sources.json` lists every app in the catalog along with its upstream repo (`github`, `gitlab`, `codeberg`, or `fdroid`). `discover.py` writes it; its header says which apps get in. `picks.tsv` adds good projects those rules miss: name, where, package, and a category when the rules would only say utility.
2. `build_catalog.py` asks GitHub for the newest release of a hundred projects at a time, picks a matching APK for each app, and writes `shelf/`, the catalog that versions from 2.0.4 read ([FORMAT.md](FORMAT.md)), and `catalog-manifest.json`. An app whose host does not answer keeps its last published entry.
3. The workflow in [handset-data](https://github.com/sunraku-dev7/handset-data) runs it every 6 hours and pushes the result to its `data` branch. Phones read that branch from raw.githubusercontent.com and jsDelivr.
4. `publish_mirror.sh` puts the published files and the newest APK on `handset-catalog.handset-store.workers.dev` as plain files. `.github/workflows/catalog.yml` runs it when the repository has the secrets `CLOUDFLARE_API_TOKEN` and `CLOUDFLARE_ACCOUNT_ID`.

Installs up to 2.0.3 read older files. handset-data builds those from its own copy in `old/`, and `old_versions.py` shows when they can go.

## Running locally

```bash
GITHUB_TOKEN=... python3 catalog-pipeline/build_catalog.py --out dist --min-apps 1000
```

Run `python3 catalog-pipeline/build_catalog.py --self-test` to check it offline.

## Patched apps

Patched Morphe/Piko/RVB builds are linked under the `UNOFFICIAL` tier from community build mirrors so the app warns users before installing.

## What each app replaces

Three files in `app/src/main/assets/` decide what the app says about swaps and savings:

- `jobs.json`: what people use apps for, written by hand. Each job has a rule that finds our apps from their name and
  description, a rule that finds the Play Store apps doing the same, the known originals and our best picks. A new app
  in the catalog gets its place from the rule, without an edit.
- `originals.json`: what those originals say on their public Play Store page: category, price range of extras, ads and
  data sharing. `python3 catalog-pipeline/originals.py` rebuilds it, `--missing` adds only new ones.
- `prices.json`: subscription prices checked by hand. They stop showing 90 days after `lastVerifiedDate`.

The handset-data workflow publishes them with the catalog, and the app looks for newer copies once a day.

## Licensing

Third-party format credits and licenses are listed in [NOTICE](../NOTICE). Generated release metadata links back to each app's original repository and license.
