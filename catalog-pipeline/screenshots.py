#!/usr/bin/env python3
"""Fills in screenshots for listed apps that have none.

Looks in the project's repository first, then its readme, then the store page of the package.
Writes to sources.json (so rebuilds keep them) and to the catalog shipped in the app.
"""
import html
import json
import re
import sys
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import build_catalog
import discover

from build_shizuku import gh

LIMIT = 6
PICTURE = r"\.(png|jpe?g|webp)$"
# Store listing folders first, then any folder of screenshots.
FOLDERS = (
    r"(^|/)metadata/(android/)?en-US/(images/)?phoneScreenshots/[^/]+" + PICTURE,
    r"(^|/)listings/en-US/(graphics/)?phone-screenshots/[^/]+" + PICTURE,
    r"(^|/)(screenshots?|screens)/([^/]+/)?[^/]+" + PICTURE,
    r"(^|/)screenshot[^/]*" + PICTURE,
)
SKIP = re.compile(r"(^|/)(src/(androidTest|test)|node_modules|third_party|vendor)/|golden|snapshot", re.I)
IMAGE = re.compile(r"""!\[[^\]]*]\(\s*<?([^)\s>]+)|<img[^>]+?src\s*=\s*["']([^"']+)["']""", re.I)
NAMED = re.compile(r"screenshot|screen_|/screens?/|preview", re.I)
NOT_SHOT = re.compile(r"shields\.io|badge|\.svg|logo|\bicon|banner|download|get-it|getit|f-droid\.org|play\.google", re.I)


def natural(path):
    return [int(part) if part.isdigit() else part.lower() for part in re.split(r"(\d+)", path)]


def from_tree(tree):
    files = [item["path"] for item in tree if item.get("mode") != "120000" and not SKIP.search(item["path"])]
    for folder in FOLDERS:
        found = [path for path in files if re.search(folder, path, re.I)]
        if found:
            # One folder, so pictures from other languages or devices are not mixed in.
            first = min(found, key=lambda path: (path.count("/"), path)).rpartition("/")[0]
            return sorted((path for path in found if path.rpartition("/")[0] == first), key=natural)[:LIMIT]
    return []


def from_readme(readme, base):
    """Pictures named like screenshots, or placed under a Screenshots heading."""
    found, under = [], False
    for line in readme.splitlines():
        heading = re.match(r"\s*(#{1,4}\s|<h[1-4])", line)
        if heading:
            under = bool(re.search(r"screen|preview|gallery", line, re.I))
        for match in IMAGE.finditer(line):
            url = urllib.parse.urljoin(base, (match.group(1) or match.group(2)).replace(" ", "%20"))
            url = re.sub(r"github\.com/([^/]+/[^/]+)/blob/", r"raw.githubusercontent.com/\1/", url)
            if url.startswith("https://") and not NOT_SHOT.search(url) and (under or NAMED.search(url)):
                found.append(url)
    return list(dict.fromkeys(found))[:LIMIT]


def page(url):
    try:
        request = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(request, timeout=25) as reply:
            return reply.read().decode("utf-8", "replace")
    except (OSError, ValueError):
        return ""


def from_play(text):
    tags = re.findall(r"<img[^>]+>", text)
    links = [re.search(r'src="(https://play-lh\.googleusercontent\.com/[^"=]+)', tag)
             for tag in tags if re.search(r'alt="Screenshot( image| \d)', tag)]
    return list(dict.fromkeys(link.group(1) + "=w720" for link in links if link))[:LIMIT]


def from_fdroid(text):
    links = re.findall(r'(?:href|src)="([^"]+/phoneScreenshots/[^"]+)"', text)
    return list(dict.fromkeys(html.unescape(link) for link in links if link.startswith("https://")))[:LIMIT]


def repo_shots(repo):
    base = f"https://raw.githubusercontent.com/{repo}/HEAD/"
    tree = gh(f"repos/{repo}/git/trees/HEAD?recursive=1") or {}
    found = [base + urllib.parse.quote(path) for path in from_tree(tree.get("tree", []))]
    return found or from_readme(gh(f"repos/{repo}/readme", raw=True) or "", base)


def shots(app, packages):
    repo = app.get("repo") if app.get("host") == "github" else ""
    # A rebuilt app's repository belongs to the builder, so only its store page describes the app.
    found = repo_shots(repo) if repo and repo != "nullcpy/rvb" else []
    for package in packages:
        if found:
            break
        found = (from_play(page(f"https://play.google.com/store/apps/details?hl=en&gl=US&id={package}"))
                 or from_fdroid(page(f"https://f-droid.org/en/packages/{package}/")))
    return found


def self_test():
    tree = [{"path": p} for p in ("a/metadata/android/en-US/images/phoneScreenshots/10.png",
                                  "a/metadata/android/en-US/images/phoneScreenshots/2.png",
                                  "docs/screenshots/x.png", "src/test/screenshots/y.png")]
    assert [p.rpartition("/")[2] for p in from_tree(tree)] == ["2.png", "10.png"]
    readme = "![logo](logo.png)\n## Screenshots\n<img src='art/1.jpg'>\n## Build\n![x](art/2.jpg)"
    assert from_readme(readme, "https://h/r/") == ["https://h/r/art/1.jpg"]
    play = '<img src="https://play-lh.googleusercontent.com/ab=w526" alt="Screenshot 1 of 9">'
    assert from_play(play) == ["https://play-lh.googleusercontent.com/ab=w720"]
    print("ok")


def main():
    if "--self-test" in sys.argv:
        return self_test()
    root = Path(__file__).resolve().parent
    sources_path, catalog_path = root / "sources.json", root.parent / "app/src/main/assets/catalog.json"
    sources_raw = sources_path.read_text(encoding="utf-8")
    sources, catalog = json.loads(sources_raw), json.loads(catalog_path.read_text(encoding="utf-8"))
    by_id = {app["id"]: app for app in sources["apps"]}
    index = json.loads(page("https://raw.githubusercontent.com/nullcpy/nullcpy.github.io/main/data.json") or "{}")
    original = {}
    for app in index.get("apps", []):
        for brand in app["brands"]:
            names = [v.get("packageName") for v in brand.get("variants", []) if v.get("packageName")]
            if names:
                original[app["appKey"]] = names[0]

    def packages(app):
        source = by_id.get(app["id"], {}).get("source", {})
        names = (original.get(source.get("app")), app.get("package"))
        # A patched build shows the original app's pictures. MicroG is not Google Play services.
        patched = by_id.get(app["id"], {}).get("trust") == "UNOFFICIAL"
        return list(dict.fromkeys(discover.store_package(n) if patched else n for n in names if n))

    missing = [app for app in catalog if not app.get("shots")]
    with ThreadPoolExecutor(16) as pool:
        found = list(pool.map(lambda app: shots(app, packages(app)), missing))
    for app, links in zip(missing, found):
        if links:
            app["shots"] = links
            if app["id"] in by_id:
                by_id[app["id"]]["screenshots"] = links
    indent = len(re.search(r"\n( +)", sources_raw).group(1))
    sources_path.write_text(json.dumps(sources, indent=indent, ensure_ascii=False)
                            + ("\n" if sources_raw.endswith("\n") else ""), encoding="utf-8")
    catalog_path.write_bytes(build_catalog.shelf_text(catalog))
    print(f"filled {sum(map(bool, found))} of {len(missing)}; still none:",
          [app["id"] for app, links in zip(missing, found) if not links])


if __name__ == "__main__":
    main()
