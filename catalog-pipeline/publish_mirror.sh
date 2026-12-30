#!/usr/bin/env bash
# Puts the published catalog and the newest APK on handset-catalog.handset-store.workers.dev.
#   catalog-pipeline/publish_mirror.sh             what is on the data branch now
#   catalog-pipeline/publish_mirror.sh dist        the same, with the files of a fresh build on top
#   DRY_RUN=1 catalog-pipeline/publish_mirror.sh   checks everything and sends nothing
set -euo pipefail

fresh=${1:+$(realpath "$1")}
cd "$(dirname "$0")"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

curl -fsSL --retry 3 "https://codeload.github.com/sunraku-dev7/handset-data/tar.gz/refs/heads/data" |
  tar -xz -C "$work" --strip-components=1
if [ -n "$fresh" ]; then
  cp -r "$fresh/." "$work/"
fi
rm -rf "$work/.git"

# Every installed version up to 2.0.3 asks here first, so a half-empty copy must not go out.
for file in apps.json release.json votes.json feedback.json; do
  python3 -I -c 'import json, sys; sys.exit(not json.load(open(sys.argv[1])))' "$work/$file" ||
    { echo "$file is missing or empty. Nothing was published." >&2; exit 1; }
done

read -r url size < <(python3 -I -c 'import json, sys; r = json.load(open(sys.argv[1])); print(r["download_url"], r["size"])' "$work/release.json")
case $url in
  https://github.com/sunraku-dev7/handset-store/releases/download/*) ;;
  *) echo "Unexpected APK address: $url" >&2; exit 1 ;;
esac
curl -fsSL --retry 3 -o "$work/handset-store-latest.apk" "$url"
if [ "$(stat -c %s "$work/handset-store-latest.apk")" != "$size" ]; then
  echo "The APK did not arrive whole. Nothing was published." >&2
  exit 1
fi

npx --yes wrangler@4 deploy --config wrangler.toml --assets "$work" ${DRY_RUN:+--dry-run}
