#!/usr/bin/env python3
"""Builds app/src/main/assets/shizuku.json from the awesome-shizuku list (CC BY-SA 3.0).

Keeps the free apps on GitHub that have an APK in a release. Needs a signed-in `gh`.
    python3 build_shizuku.py [--self-test]
"""
import hashlib
import json
import re
import subprocess
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

LIST = "timschneeb/awesome-shizuku"
OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/shizuku.json"
# Projects the store does not list, kept as SHA-256 of the lowercase "owner/name".
SKIP = {"c53e7dffec7f43799f399922622be401ae435c16e9da5dd98bbc25aab64010fe"}
ENTRY = re.compile(r"\* \[([^\]]+)\]\((\S+?)\)(.*?) - (.*)")
REPO = re.compile(r"https://github\.com/([\w.-]+/[\w.-]+?)(?:\.git)?(?=[/#?)\s]|$)")
# Best first: the store listing, then the launcher bitmap, then a logo kept beside the code.
ICONS = (
    r"(^|/)metadata/(android/)?en-US/images/icon\.(png|webp)$",
    r"(^|/)src/main/res/mipmap-xxxhdpi(-v\d+)?/ic_launcher\.(png|webp)$",
    r"(^|/)src/main/ic_launcher-playstore\.png$",
    r"(^|/)src/main/res/mipmap-xxhdpi(-v\d+)?/ic_launcher\.(png|webp)$",
    r"(^|/)res/(mipmap|drawable)-x+hdpi(-v\d+)?/(ic_launcher|ic_launcher_round|app_icon|ic_app|logo|icon)\.(png|webp)$",
    r"(^|/)ic_launcher[-_](playstore|web)\.png$",
    r"^((assets|art|docs|images?|img|graphics|resources|media|branding|\.github)/)*"
    r"(app[-_]?)?(icon|logo)([-_](app|round|512|1024|transparent))?\.(png|webp|svg)$",
    r"(^|/)res/(mipmap|drawable)(-[a-z]+dpi)?(-v\d+)?/(ic_launcher|ic_launcher_round|app_icon|logo)\.(png|webp)$",
)
# Only the middle of an adaptive foreground is drawn, so these come after every whole picture.
ICONS += (r"(^|/)res/(mipmap|drawable)-x+hdpi(-v\d+)?/(ic_launcher_foreground)\.(png|webp)$",)
README_IMAGE = re.compile(r"""<img[^>]+src=["']([^"']+)["']|!\[[^\]]*\]\(([^)\s]+)""", re.I)

def parse(markdown):
    """The entries under `## Apps` that are free and have their code on GitHub."""
    top = category = ""
    for line in markdown.splitlines():
        if line.startswith("## "):
            top = line[3:].strip()
        elif line.startswith("### "):
            category = line[4:].strip()
        found = ENTRY.match(line)
        if not found or top != "Apps" or category == "Closed-source apps":
            continue
        name, url, marks, rest = found.groups()
        if "`Proprietary`" in rest or "`Paid`" in rest:
            continue
        source = re.search(r"\[\(Source code\)\]\((\S+?)\)", rest)
        repo = REPO.match(url) or (source and REPO.match(source.group(1)))
        if not repo or hashlib.sha256(repo.group(1).lower().encode()).hexdigest() in SKIP:
            continue
        text = re.sub(r"\[\(Source code\)\]\(\S+?\)|`[^`]*`", "", rest)
        text = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", text).strip()
        if len(text) > 160:
            text = text[:160].rsplit(" ", 1)[0].rstrip(",.;:") + "…"
        yield {
            "name": name.strip(),
            "repo": repo.group(1),
            "category": category,
            "summary": text,
            "pick": "✨" in marks,
        }


def gh(path, raw=False):
    command = ["gh", "api", path] + (["-H", "Accept: application/vnd.github.raw"] if raw else [])
    done = subprocess.run(command, capture_output=True, text=True, timeout=60)
    if done.returncode:
        if "rate limit" in done.stderr.lower():
            sys.exit("GitHub rate limit reached, nothing written")
        return None
    return done.stdout if raw else json.loads(done.stdout)


def pick_icon(tree):
    """The most icon-like file in a repo's tree. Symlinks are skipped, since they serve a path, not a picture."""
    paths = [
        item["path"] for item in tree
        if item.get("mode") != "120000" and not re.search(r"debug|test|sample|node_modules|third_party|vendor", item["path"], re.I)
    ]
    return next((p for pattern in ICONS for p in paths if re.search(pattern, p, re.I)), "")


def readme_icon(readme):
    """The first picture in the README that is named as an icon or logo."""
    for tag, link in README_IMAGE.findall(readme):
        url = tag or link
        name = url.split("?")[0].rsplit("/", 1)[-1].lower()
        if re.search(r"icon|logo|ic_launcher", name) and not re.search(r"shields\.io|badge|star-history", url, re.I):
            return url
    return ""


def page_image(url):
    """The address itself when it is a picture, or a store page's preview picture."""
    try:
        request = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(request, timeout=20) as reply:
            if reply.headers.get("content-type", "").startswith("image"):
                return url
            found = re.search(r'<meta property="og:image" content="(https://play-lh\.googleusercontent\.com/[^"=]+)',
                              reply.read().decode("utf-8", "replace"))
    except (OSError, ValueError):
        return ""
    return found.group(1) + "=w240-h240-rw" if found else ""


def package_icon(package):
    """The icon a store already serves for this package."""
    return (page_image(f"https://apt.izzysoft.de/fdroid/repo/{package}/en-US/icon.png")
            or page_image(f"https://play.google.com/store/apps/details?hl=en&id={package}"))


def application_id(repo, tree):
    builds = sorted((i["path"] for i in tree if re.search(r"(^|/)build\.gradle(\.kts)?$", i["path"])), key=len)
    for path in builds[:6]:
        found = re.search(r"""applicationId\s*=?\s*["']([\w.]+)["']""", gh(f"repos/{repo}/contents/{path}", raw=True) or "")
        if found:
            return found.group(1)
    return ""


def find_icon(repo):
    tree = gh(f"repos/{repo}/git/trees/HEAD?recursive=1") or {}
    raw = f"https://raw.githubusercontent.com/{repo}/HEAD/"
    icon = pick_icon(tree.get("tree", []))
    if icon:
        return (raw + icon).replace(" ", "%20")
    package = application_id(repo, tree.get("tree", []))
    icon = package_icon(package) if package else ""
    icon = icon or readme_icon(gh(f"repos/{repo}/readme", raw=True) or "")
    if not icon or icon.startswith("https://"):
        return icon
    return "" if "://" in icon else (raw + icon.removeprefix("./").lstrip("/")).replace(" ", "%20")


def complete(entry):
    """Adds stars and an icon, or returns None when there is no APK to install."""
    repo = entry["repo"]
    releases = gh(f"repos/{repo}/releases?per_page=10") or []
    if not any(a["name"].lower().endswith(".apk") for r in releases for a in r.get("assets", [])):
        return None
    info = gh(f"repos/{repo}") or {}
    return {**entry, "stars": info.get("stargazers_count", 0), "icon": find_icon(repo)}


def self_test():
    sample = """## Apps
### Audio
* [One](https://github.com/a/one) ✨ - Does [things](https://x.test) `MIT`
* [Two](https://play.google.com/x) - Store page `GPL-3.0` [(Source code)](https://github.com/a/two)
* [Three](https://github.com/a/three) - Closed `Proprietary`
## Development libraries
* [Lib](https://github.com/a/lib) - Not an app `MIT`
"""
    found = list(parse(sample))
    assert [e["repo"] for e in found] == ["a/one", "a/two"], found
    assert found[0]["summary"] == "Does things" and found[0]["pick"] and found[0]["category"] == "Audio"
    link = {"path": "fastlane/metadata/android/en-US/images/icon.png", "mode": "120000"}
    real = {"path": "app/src/main/res/mipmap-xxhdpi/ic_launcher.png", "mode": "100644"}
    assert pick_icon([link, real]) == real["path"]
    assert pick_icon([{"path": "docs/logo.svg"}]) == "docs/logo.svg"
    assert readme_icon('![b](https://img.shields.io/badge/logo.svg) <img src="art/logo.png">') == "art/logo.png"
    print("ok")


def main():
    markdown = gh(f"repos/{LIST}/contents/README.md", raw=True)
    if not markdown:
        sys.exit("Couldn't read the list")
    seen = set()
    entries = [e for e in parse(markdown) if not (e["repo"].lower() in seen or seen.add(e["repo"].lower()))]
    with ThreadPoolExecutor(8) as pool:
        apps = [a for a in pool.map(complete, entries) if a]
    if len(apps) < 100:
        sys.exit(f"Only {len(apps)} apps came back, keeping the old file")
    OUT.write_text(json.dumps(apps, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    print(f"{len(apps)} of {len(entries)} apps, {sum(bool(a['icon']) for a in apps)} with icons")


if __name__ == "__main__":
    self_test() if "--self-test" in sys.argv else main()
