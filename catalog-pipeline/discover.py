#!/usr/bin/env python3
"""Builds sources.json, the store's app list, from public upstream indexes.

What gets in:
  open source   any project with at least --min-stars stars that is not archived and released an APK on GitHub,
                Codeberg, GitLab or F-Droid in the last 18 months. A project that no app index has reviewed
                needs --min-unreviewed stars. Projects are found through F-Droid,
                IzzyOnDroid, GitHub search and AndroidFossApps (GPL-3.0, see NOTICE; names and links only).
  patched       every app NullForge builds with Morphe patches, and the Reseam builds
  our picks     what the replacement planner recommends (assets/handset_overlay.json), and good projects the rules above
                miss, because they have fewer stars or no index lists them (picks.tsv)

Summaries, icons and screenshots record where they came from under "from".
An app already in sources.json keeps its id. An id is the app's name, plus -morphe or -reseam for a rebuild;
"was" is the id it had before 2.0.4, kept so saved votes, plans and links still find it.
Ids that fall out are written to dropped.txt for review.

    python3 catalog-pipeline/discover.py            (needs the gh command, signed in)
    python3 catalog-pipeline/discover.py --self-test
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import html
import json
import re
import subprocess
import sys
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from pathlib import Path

import nullforge

ROOT = Path(__file__).resolve().parent
SOURCES = ROOT / "sources.json"
OVERLAY = ROOT.parent / "app/src/main/assets/handset_overlay.json"
DROPPED = ROOT / "dropped.txt"
PICKS = ROOT / "picks.tsv"
RENAMED_ASSET = ROOT.parent / "app/src/main/assets/renamed.json"
RENAMED_WORKER = ROOT.parent / "worker/src/renamed.js"
IDS_VERSION = 2
INDEXES = {
    "f-droid": "https://f-droid.org/repo",
    "izzyondroid": "https://apt.izzysoft.de/fdroid/repo",
}
RESEAM_REPO = "FiorenMas/Revanced-And-Revanced-Extended-Non-Root"
# What each build installs as. Reseam renames the apps that sign in through its own GmsCore.
RESEAM_PACKAGES = {
    "youtube": "app.reseam.android.youtube", "youtube-music": "app.reseam.android.apps.youtube.music",
    "pinterest": "app.reseam.android.pinterest", "reddit": "com.reddit.frontpage", "twitter": "com.twitter.android",
    "tiktok": "com.zhiliaoapp.musically", "instagram": "com.instagram.android", "discord": "com.discord",
    "threads": "com.instagram.barcelona", "telegram": "org.telegram.messenger", "messenger": "com.facebook.orca",
    "facebook": "com.facebook.katana",
}
# Companion apps the patched builds need, and their managers.
COMPANIONS = [
    ("handset-store", "Handset Store", "sunraku-dev7/handset-store", "", "app.handset.store"),
    ("morphe", "Morphe", "MorpheApp/morphe-manager", "morphe-manager-", "app.morphe.manager"),
    ("microg-re", "MicroG-RE", "MorpheApp/MicroG-RE", "", "app.morphe.android.gms"),
    ("microg-7", "MicroG 7.6", "MorpheApp/MicroG-RE", "microg-7.6.2-icon", "app.revanced.android.gms"),
    ("reseam-manager", "Reseam Manager", "Reseam/manager", "reseam-manager-", "app.reseam.manager"),
    ("reseam-gmscore", "Reseam GmsCore", "Reseam/gmscore", "reseam-gmscore-", "app.reseam.android.gms"),
]
# Companions whose repositories have no description.
COMPANION_SUMMARIES = {
    "microg-7": "Lets patched apps that do not know the newer MicroG-RE sign in to Google. It works next to MicroG-RE.",
    "reseam-manager": "Patches Android apps on your phone with the patches you choose.",
    "reseam-gmscore": "Lets Reseam's patched apps sign in to a Google account, based on microG.",
}
# Repository and file of the companions' own icons. MicroG-RE only has its icon as Android XML, so it gets microG's logo.
COMPANION_ICONS = {
    "microg-7": ("microg/GmsCore", "play-services-core/src/main/res/mipmap-xxxhdpi/ic_app.png"),
    "microg-re": ("microg/GmsCore", "play-services-core/src/main/res/mipmap-xxxhdpi/ic_app.png"),
    "reseam-gmscore": ("Reseam/gmscore", "play-services-core/src/main/res/mipmap-xxxhdpi/ic_app.png"),
    "reseam-manager": ("Reseam/manager", "composeApp/packaging/icon.png"),
}
# The last release under the old package name. Patches made before MicroG-RE 8 cannot find the new one.
COMPANION_TAGS = {"microg-7": {"tag": "7.6.2"}}
HOSTS = {"github.com": "github", "codeberg.org": "codeberg", "gitlab.com": "gitlab"}
MAX_SHOTS = 6
LIST_URL = "https://raw.githubusercontent.com/f3ffo/AndroidFossApps/HEAD/apps.json"
# The directory's first tag to our categories. Anything else is a utility.
LIST_CATEGORIES = {
    "Browser": "browsers", "Games & Emulator": "games", "Media (Audio/Video)": "media", "Image": "media",
    "Camera": "media", "Recorder": "media", "Drawing": "media", "Painting": "media", "Chat & Messaging": "social",
    "Social Network": "social", "Communication": "social", "Reader & Viewer": "reading", "Note": "productivity",
    "ToDo List": "productivity", "Calendar": "productivity", "Email": "productivity", "Office": "productivity",
    "Finance": "productivity", "Diary & Journal": "productivity", "Sport & Health": "health",
    "Launcher": "customization", "Keyboard": "customization", "Wallpaper": "customization",
    "Icon Pack": "customization", "Privacy": "privacy", "Password & Authentication": "privacy", "2FA": "privacy",
    "VPN": "privacy", "Ad Blocker": "privacy", "Science & Education": "education", "Dictionary": "education",
    "Translator": "education", "Flashcard": "education", "Text Editor & Code Editor/IDE": "development",
    "Research & Development": "development",
}
WORDS = [
    ("browsers", r"web browser|browser for android"),
    ("social", r"reddit|mastodon|lemmy|telegram|discord|twitter|bluesky|messenger|messaging|chat (app|client)|fediverse"),
    ("music", r"music|spotify|podcast"),
    ("media", r"video|youtube|media player|gallery|photo|camera"),
    ("productivity", r"note[- ]?taking|notes|to-?do|calendar|task"),
    ("privacy", r"privacy|firewall|vpn|password|2fa|authenticator|ad[- ]?block|encrypt"),
    ("reading", r"e-?book|rss|news"),
    ("customization", r"launcher|keyboard|wallpaper|icon pack|widget"),
]
# Topics that mean a repository is a building block, not an app.
NOT_APPS = {"library", "sdk", "framework", "android-library", "template", "sample", "tutorial", "boilerplate"}

# First match wins. Anything left over is a utility.
CATEGORIES = [
    ("browsers", {"Browser", "Web Browser"}),
    ("games", {"Games", "Emulator", "Visual Novel"}),
    ("customization", {"Theming", "Launcher", "Wallpaper", "Icon Pack", "Keyboard & IME"}),
    ("privacy", {"Security", "Password & 2FA", "VPN & Proxy", "Firewall", "DNS & Hosts",
                 "Text Encryption", "File Encryption & Vault"}),
    ("social", {"Messaging", "Social Network", "Forum", "Voice & Video Chat"}),
    ("music", {"Podcast", "Radio", "Lyrics", "Music Practice Tool"}),
    ("reading", {"Reading", "Ebook Reader", "News", "Audiobook", "Religion"}),
    ("health", {"Sports & Health", "Health Manager", "Workout", "Diet", "Meditation", "Medication",
                "Mental Health", "Digital Wellbeing"}),
    ("media", {"Multimedia", "Local Media Player", "Online Media Player", "Gallery", "Camera",
               "Recorder", "Graphics", "Draw"}),
    ("development", {"Development", "Code & Forge"}),
    ("education", {"Science & Education", "Translation & Dictionary"}),
    ("productivity", {"Writing", "Note", "Task", "Calendar & Agenda", "Office", "Time Tracker", "Habit Tracker",
                      "Schedule", "Email", "Finance Manager", "Money", "Wallet", "Shopping List", "Inventory",
                      "Cloud Storage & File Sync", "Bookmark"}),
]
PLAY_CATEGORIES = {
    "COMMUNICATION": "social", "SOCIAL": "social", "DATING": "social", "MUSIC_AND_AUDIO": "music",
    "VIDEO_PLAYERS": "media", "PHOTOGRAPHY": "media", "ENTERTAINMENT": "media", "ART_AND_DESIGN": "media",
    "BOOKS_AND_REFERENCE": "reading", "NEWS_AND_MAGAZINES": "reading", "COMICS": "anime",
    "PRODUCTIVITY": "productivity", "BUSINESS": "productivity", "FINANCE": "productivity",
    "HEALTH_AND_FITNESS": "health", "MEDICAL": "health", "EDUCATION": "education",
    "PERSONALIZATION": "customization",
}


def slug(name: str) -> str:
    return re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-")


def repo_of(url: str) -> tuple[str, str] | None:
    """("github", "owner/name") for a source link, or None for hosts the pipeline cannot read."""
    parts = urllib.parse.urlparse(url or "")
    kind = HOSTS.get(parts.netloc.lower().removeprefix("www."))
    path = [p for p in parts.path.split("/") if p]
    if not kind or len(path) < 2:
        return None
    return kind, f"{path[0]}/{path[1].removesuffix('.git')}"


def category(tags: list[str], text: str) -> str:
    if set(tags) & CATEGORIES[0][1]:
        return "browsers"
    if re.search(r"\b(anime|manga|light novels?)\b", text, re.I):
        return "anime"
    if any("Game" in tag for tag in tags):
        return "games"
    if re.search(r"\bmusic\b", text, re.I) and {"Multimedia", "Local Media Player", "Online Media Player"} & set(tags):
        return "music"
    tagged = next((ours for ours, theirs in CATEGORIES if set(tags) & theirs), "")
    return tagged or next((ours for ours, words in WORDS if re.search(rf"\b({words})\b", text, re.I)), "utility")


def reseam_app(asset: str) -> str:
    """The app name in a stable Reseam asset such as youtube-arm64-v8a-reseam.apk, else ""."""
    found = re.match(r"^(.+?)(?:-(?:arm64-v8a|armeabi-v7a|universal|x86_64|x86))?-reseam\.apk$", asset)
    return "" if not found or found.group(1).endswith("-beta") else found.group(1)


def skipped_owner(repo: str) -> bool:
    return hashlib.sha256(repo.split("/")[0].lower().encode()).hexdigest() in nullforge.SKIP_OWNERS


def fetch(url: str, timeout: int = 20) -> bytes:
    # Short by default: a host that never answers one address must not hold the run for minutes.
    request = urllib.request.Request(url, headers={"User-Agent": "handset-catalog", "Accept-Encoding": "gzip"})
    with urllib.request.urlopen(request, timeout=timeout) as reply:
        body = reply.read()
        return gzip.decompress(body) if reply.headers.get("Content-Encoding") == "gzip" else body


def index(name: str, cache: Path) -> dict:
    path = cache / f"{name}.json"
    if not path.exists():
        cache.mkdir(parents=True, exist_ok=True)
        path.write_bytes(fetch(f"{INDEXES[name]}/index-v2.json", 300))
    return json.loads(path.read_text(encoding="utf-8"))["packages"]


def localized(value) -> object:
    if not isinstance(value, dict) or not value:
        return None
    return value.get("en-US") or value.get("en") or next(iter(value.values()))


def listing(name: str, package: str, entry: dict) -> dict:
    """What one index says about one app."""
    meta, base = entry["metadata"], INDEXES[name]
    icon = localized(meta.get("icon")) or {}
    shots = localized((meta.get("screenshots") or {}).get("phone")) or []
    return {
        "index": name,
        "package": package,
        "name": str(localized(meta.get("name")) or package).strip(),
        "summary": " ".join(str(localized(meta.get("summary")) or "").split()),
        "icon": base + urllib.parse.quote(icon["name"]) if icon.get("name") else "",
        "screenshots": [base + urllib.parse.quote(s["name"]) for s in shots[:MAX_SHOTS]],
        "tags": meta.get("categories") or [],
        "author": meta.get("authorName") or "",
        "license": meta.get("license") or "",
        "source": meta.get("sourceCode") or "",
        "updated": datetime.fromtimestamp((meta.get("lastUpdated") or 0) / 1000, timezone.utc).isoformat(),
    }


def github_info(repos: list[str]) -> dict[str, dict]:
    """Stars, description and latest release of many repositories, fifty to a query."""
    fields = ("stargazerCount isArchived description owner{login avatarUrl} "
              "latestRelease{publishedAt releaseAssets(first:40){nodes{name}}} "
              "repositoryTopics(first:20){nodes{topic{name}}} name nameWithOwner")
    found: dict[str, dict] = {}
    for start in range(0, len(repos), 50):
        batch = repos[start:start + 50]
        query = "query{" + " ".join(
            "r%d:repository(owner:%s,name:%s){%s}" % (i, *map(json.dumps, repo.split("/", 1)), fields)
            for i, repo in enumerate(batch)) + "}"
        # A repository that no longer exists makes gh exit with an error but still returns the rest.
        reply = subprocess.run(["gh", "api", "graphql", "-f", "query=" + query], capture_output=True, text=True)
        data = json.loads(reply.stdout or "{}").get("data")
        if not data:
            raise SystemExit(f"GitHub query failed: {reply.stderr.strip()[:300]}")
        for i, repo in enumerate(batch):
            node = data.get(f"r{i}")
            if node:
                release = node.get("latestRelease") or {}
                found[repo.lower()] = {
                    "name": node["name"],
                    "now": node["nameWithOwner"].lower(),
                    "topics": {t["topic"]["name"] for t in node["repositoryTopics"]["nodes"]},
                    "stars": node["stargazerCount"],
                    "archived": node["isArchived"],
                    "description": node.get("description") or "",
                    "owner": node["owner"]["login"],
                    "avatar": node["owner"]["avatarUrl"],
                    "released": release.get("publishedAt") or "",
                    "apk": any(a["name"].lower().endswith(".apk")
                               for a in (release.get("releaseAssets") or {}).get("nodes", [])),
                }
    return found


def forge_info(kind: str, repo: str) -> dict | None:
    """The same facts for one Codeberg or GitLab repository."""
    try:
        if kind == "codeberg":
            data = json.loads(fetch(f"https://codeberg.org/api/v1/repos/{repo}"))
            releases = json.loads(fetch(f"https://codeberg.org/api/v1/repos/{repo}/releases?limit=1&pre-release=false"))
            release = releases[0] if releases else {}
            apk = any(a["name"].lower().endswith(".apk") for a in release.get("assets") or [])
            released, avatar = release.get("published_at") or "", data["owner"].get("avatar_url") or ""
        else:
            project = f"https://gitlab.com/api/v4/projects/{urllib.parse.quote(repo, safe='')}"
            data = json.loads(fetch(project))
            releases = json.loads(fetch(f"{project}/releases?per_page=1"))
            release = releases[0] if releases else {}
            # The build step only takes links that end in .apk.
            apk = any((link.get("direct_asset_url") or link.get("url") or "").lower().split("?")[0].endswith(".apk")
                      for link in (release.get("assets") or {}).get("links") or [])
            released, avatar = release.get("released_at") or "", data.get("avatar_url") or ""
    except Exception:  # noqa: BLE001 - a repository that cannot be read is left out
        return None
    return {
        "stars": data.get("stars_count", data.get("star_count", 0)),
        "archived": bool(data.get("archived")),
        "description": data.get("description") or "",
        "owner": repo.split("/")[0],
        "avatar": avatar,
        "released": released,
        "apk": apk,
    }


def popular_repos(since: str, min_stars: int) -> list[str]:
    """GitHub repositories that look like Android projects. Whether they release an APK is checked later."""
    # A search returns at most 1000 results, so each one is asked in bands of stars.
    bands = [f"{min_stars}..{min_stars + 99}", f"{min_stars + 100}..{min_stars + 249}",
             f"{min_stars + 250}..{min_stars + 599}", f"{min_stars + 600}..{min_stars + 1999}", f">={min_stars + 2000}"]
    terms = ["topic:android", "topic:android-app", "language:Kotlin", "language:Dart", "language:Java android",
             "android in:name,description"]

    def search(query: str) -> set[str]:
        found, cursor = set(), ""
        while True:
            graph = ("query{search(type:REPOSITORY,first:100,query:%s%s){pageInfo{hasNextPage endCursor}"
                     "nodes{... on Repository{nameWithOwner}}}}"
                     % (json.dumps(query), f",after:{json.dumps(cursor)}" if cursor else ""))
            reply = subprocess.run(["gh", "api", "graphql", "-f", "query=" + graph], capture_output=True, text=True, check=True)
            data = json.loads(reply.stdout)["data"]["search"]
            found |= {n["nameWithOwner"] for n in data["nodes"] if n}
            if not data["pageInfo"]["hasNextPage"]:
                return found
            cursor = data["pageInfo"]["endCursor"]

    queries = [f"{t} stars:{b} archived:false pushed:>{since[:10]}" for t in terms for b in bands]
    with ThreadPoolExecutor(4) as pool:
        return sorted({repo.lower(): repo for batch in pool.map(search, queries) for repo in batch}.values())


def files_of(repo: str) -> list[str]:
    reply = subprocess.run(["gh", "api", f"repos/{repo}/git/trees/HEAD?recursive=1"], capture_output=True, text=True)
    return [f["path"] for f in json.loads(reply.stdout or "{}").get("tree", []) if f.get("mode") != "120000"]


# Where a project states its package name, surest first. Apps built with Expo, Capacitor or Tauri keep it in their own file.
STATED = (
    (r"(^|/)build\.gradle(\.kts)?$", r"""applicationId\s*=?\s*["']([A-Za-z]\w*(?:\.\w+)+)["']"""),
    (r"(^|/)(app\.json|app\.config\.[jt]s)$", r"""["']?package["']?\s*:\s*["']([A-Za-z]\w*(?:\.\w+)+)["']"""),
    (r"(^|/)capacitor\.config\.(json|[jt]s)$", r"""["']?appId["']?\s*:\s*["']([A-Za-z]\w*(?:\.\w+)+)["']"""),
    (r"(^|/)tauri\.conf\.json$", r""""identifier"\s*:\s*"([A-Za-z]\w*(?:\.\w+)+)\""""),
    (r"(^|/)app/build\.gradle(\.kts)?$", r"""namespace\s*=?\s*["']([A-Za-z]\w*(?:\.\w+)+)["']"""),
)


def stated_package(files: dict[str, str]) -> str:
    for where, pattern in STATED:
        for path, text in files.items():
            found = re.search(where, path) and re.search(pattern, text)
            if found:
                return found.group(1)
    return ""


def application_id(repo: str) -> str:
    """The package name the project's own files declare, or ""."""
    paths = [p for p in files_of(repo) if any(re.search(where, p) for where, _ in STATED)]
    # The app module first: "app/build.gradle" before "wear/build.gradle" or a nested sample.
    paths.sort(key=lambda p: (not re.search(r"(^|/)(app|androidApp|composeApp)/build\.gradle|\.json$|config\.", p), p.count("/"), p))
    if not paths:
        return ""
    # All of them in one request.
    blobs = " ".join(f"f{i}:object(expression:{json.dumps('HEAD:' + p)}){{... on Blob{{text}}}}" for i, p in enumerate(paths[:8]))
    owner, name = map(json.dumps, repo.split("/", 1))
    reply = subprocess.run(["gh", "api", "graphql", "-f", f"query=query{{repository(owner:{owner},name:{name}){{{blobs}}}}}"],
                           capture_output=True, text=True)
    found = ((json.loads(reply.stdout or "{}").get("data") or {}).get("repository") or {})
    return stated_package({p: (found.get(f"f{i}") or {}).get("text") or "" for i, p in enumerate(paths[:8])})


def genre_of(page: str) -> str:
    """The app's own category. Category links on the page belong to the store's menu."""
    found = re.search(r'"applicationCategory":"([A-Z_]+)"', page)
    return found.group(1) if found else ""


def play_page(package: str) -> dict:
    """Icon and category from the app's own store page."""
    try:
        text = fetch(f"https://play.google.com/store/apps/details?hl=en&gl=US&id={package}").decode("utf-8", "replace")
    except Exception:  # noqa: BLE001 - not on the store
        return {}
    icon = re.search(r'<meta property="og:image" content="([^"]+)"', text)
    title = re.search(r'<meta property="og:title" content="([^"]+?) - Apps on Google Play"', text)
    genre = genre_of(text)
    return {"icon": icon.group(1) if icon else "", "genre": genre,
            "name": html.unescape(title.group(1)) if title else ""}


def better_icon(app: dict) -> None:
    """Swap an account picture for the app's own icon, from its store page or its repository."""
    if app["id"] in COMPANION_ICONS:
        repo, path = COMPANION_ICONS[app["id"]]
        app["icon"], app["from"]["icon"] = f"https://raw.githubusercontent.com/{repo}/HEAD/{path}", f"https://github.com/{repo}"
        return
    if app["icon"] and "avatars.githubusercontent.com" not in app["icon"]:
        return
    if app["package"]:
        # Only a patched build wears the original app's icon. MicroG is not Google Play services.
        package = store_package(app["package"]) if app["trust"] == "UNOFFICIAL" else app["package"]
        icon = play_page(package).get("icon")
        if icon:
            app["icon"], app["from"]["icon"] = icon, "play.google.com"
            return
    repo = app["source"].get("repo")
    if app["source"].get("kind") == "github" and repo and repo != RESEAM_REPO:
        icon = repo_icon(repo)
        if icon:
            app["icon"], app["from"]["icon"] = icon, f"https://github.com/{repo}"


# Where a repository keeps a finished icon, best first. Adaptive foregrounds look cut off, so they are left out.
ICON_PATHS = (
    r"(^|/)fastlane/metadata/android/en[^/]*/images/icon\.png$",
    r"(^|/)src/main/res/mipmap-xxxhdpi(-v\d+)?/ic_launcher(_round)?\.(png|webp)$",
    r"(^|/)src/main/ic_launcher-playstore\.png$",
    r"(^|/)src/main/res/mipmap-xxhdpi(-v\d+)?/ic_launcher(_round)?\.(png|webp)$",
    r"(^|/)(res/mipmap[\w-]*/ic_launcher(_round)?|ic_launcher-(web|playstore))\.(png|webp)$",
    r"(^|/)(app[-_]?icon|icon|icon[-_]?(1024|512|256|192|180|128)|logo|apple-touch-icon|[\w-]*[-_]logo|[\w-]*[-_]icon)\.(png|webp)$",
    r"(^|/)(app[-_]?icon|icon|logo|[\w-]*[-_]logo|[\w-]*[-_]icon)\.svg$",
)
# Pieces of an icon, icons of something else, and pictures that only mention one.
NOT_ICONS = re.compile(r"foreground|background|mono|notification|small|boot|(^|/)(third_party|vendor|\.idea|samples?)/|music-icon|return_icon|screenshots", re.I)


def pick_icon(paths: list[str]) -> str:
    for pattern in ICON_PATHS:
        found = [p for p in paths if re.search(pattern, p) and not NOT_ICONS.search(p)]
        if found:
            return min(found, key=lambda p: (p.count("/"), len(p), p))
    return ""


def repo_icon(repo: str) -> str:
    found = pick_icon(files_of(repo))
    return f"https://raw.githubusercontent.com/{repo}/HEAD/{urllib.parse.quote(found)}" if found else ""


# Unlocks paid features of another company's app.
BLOCKED = {"team-xmanager/xmanager"}


def finished_app(repo: str, package: str, summary: str) -> bool:
    """For projects no index has reviewed: no demos or building blocks, and a description in English."""
    return (repo.lower() not in BLOCKED
            and not re.search(r"(^com\.example\.|\.(demo|sample)$)", package)
            and not re.search(r"\b(framework|library|sdk|demo|sample|example|template|boilerplate|playground|vulnerable|"
                              r"proof[- ]of[- ]concept|xposed|lsposed|test(ing)? (server|tool))\b", summary, re.I)
            and sum(ord(c) > 0x2E7F for c in summary) <= 5)


class Ids:
    """Hands an app the id it already had, or a new one nobody has."""

    def __init__(self, old: list[dict], settled: bool = True):
        self.settled = settled  # False only while moving from the ids used before 2.0.4
        self.known: dict[tuple, dict] = {}
        for app in old:
            for key in keys_of(app["source"], app.get("package"), app.get("trust") == "UNOFFICIAL"):
                self.known.setdefault(key, app)
        self.taken: set[str] = set()
        self.used: set[str] = set()

    def claim(self, source: dict, package: str, wanted: str, owner: str = "", patched: bool = False,
              repo: str = "") -> tuple[str, str, str]:
        """The id, the date the app was added, and the id it had before 2.0.4 when that differs."""
        keys = keys_of(source, package, patched) + ([("repo", repo.lower())] if repo else [])
        before = next((self.known[k] for k in keys if k in self.known and self.known[k]["id"] not in self.used), {})
        if before:
            self.used.add(before["id"])
        was = before.get("was", "")
        chosen = before.get("id") or wanted
        if before and not self.settled:
            # An id that is the app's name, or how it starts, or its repository's name, can stay.
            letters = lambda text: re.sub(r"[^a-z0-9]", "", text.lower())
            fits = letters(chosen) == letters(wanted) or not patched and (
                letters(wanted).startswith(letters(chosen)) or letters(chosen) == letters(repo.split("/")[-1]))
            if not fits:
                was, chosen = chosen, wanted
        if chosen in self.taken:
            chosen = f"{wanted}-{slug(owner or package)}"
        self.taken.add(chosen)
        return chosen, before.get("added_at", ""), was


def short_name(name: str) -> str:
    """The name without its tagline: "Element X - Secure Chat & Call" is Element X."""
    return re.split(r"\s+[-–—|]\s+|:\s|\s*[(・]", name.strip())[0].strip() or name.strip()


def keys_of(source: dict, package: str | None, patched: bool) -> list[tuple]:
    """Ways to recognise the same app, most exact first."""
    kind = source.get("kind", "github")
    if kind == "nullforge":
        return [(kind, source.get("app"), source.get("brand")), (kind, source.get("app"))]
    repo = (source.get("repo") or "").lower()
    if repo == RESEAM_REPO.lower():
        # One release there holds many apps, so the file name tells them apart.
        return [("reseam", source.get("asset_keyword", ""))]
    keys = [("repo", repo)] if repo else []
    package = source.get("package") or package
    return keys + ([("package", package)] if package and not patched else [])


def entry(ids: Ids, *, wanted: str, name: str, package: str, source: dict, author: str, summary: str,
          icon: str, screenshots: list[str], group: str, origin: dict, license: str = "",
          trust: str = "VERIFIED_SOURCE", repo: str = "") -> dict:
    app_id, added, was = ids.claim(source, package, wanted, author, trust == "UNOFFICIAL", repo)
    app = {"id": app_id, "name": name, "package": package, "category": group, "author": author, "icon": icon,
           "summary": summary, "license": license, "trust": trust, "screenshots": screenshots,
           "source": source, "from": origin}
    if added:
        app["added_at"] = added
    if was:
        app["was"] = was
    return app


def open_source(listed: dict, kind: str, repo: str, info: dict, ids: Ids, wanted: str = "",
                from_fdroid: bool = False) -> dict:
    """An app from its own repository, described by an index when one lists it."""
    page = (f"https://f-droid.org/packages/{listed['package']}/" if kind == "fdroid"
            else f"https://{next(h for h, k in HOSTS.items() if k == kind)}/{repo}")
    index_page = INDEXES.get(listed.get("index", ""), "")
    summary = listed.get("summary") or " ".join(info["description"].split())
    icon = listed.get("icon") or info["avatar"]
    return entry(
        ids,
        wanted=wanted or slug(short_name(listed.get("name") or repo.split("/")[1])) or slug(repo),
        name=listed.get("name") or repo.split("/")[1],
        package=listed.get("package", ""),
        source={"kind": "fdroid", "package": listed["package"]} if from_fdroid else {"kind": kind, "repo": repo},
        repo=repo,
        author=info["owner"],
        summary=summary,
        icon=icon,
        screenshots=listed.get("screenshots") or [],
        group=category(listed.get("tags") or [], f"{listed.get('name', repo)} {summary}"),
        license=listed.get("license", ""),
        origin={"summary": index_page if listed.get("summary") else page,
                "icon": index_page if listed.get("icon") else page,
                "screenshots": index_page if listed.get("screenshots") else ""},
    )


def patched(forge: dict, ids: Ids, usual: dict | None = None) -> list[dict]:
    brands = {(a["appKey"], b["brandKey"]): b.get("brandName") or b["brandKey"]
              for a in forge["apps"] for b in a["brands"]}
    picks = list(nullforge.pick(forge, usual))
    with ThreadPoolExecutor(8) as pool:
        pages = list(pool.map(lambda p: play_page(original_package(forge, p[0]) or p[3]["package"]), picks))
    apps = []
    for (key, app_name, brand, build), page in zip(picks, pages):
        author = brands[(key, brand)]
        changes = [re.sub(r"\s*\(\d+\)$", "", p.strip()) for p in build["patches"][:3]]
        summary = f"{app_name} with Morphe patches by {author}" + (f": {', '.join(changes)}." if changes else ".")
        group = PLAY_CATEGORIES.get(page.get("genre", ""), "games" if page.get("genre", "").startswith("GAME") else "utility")
        if re.search(r"browser|chrome\b", app_name, re.I):
            group = "browsers"
        apps.append(entry(
            ids, wanted=f"{slug(app_name)}-morphe", name=f"{app_name} Morphe", package=build["package"],
            source={"kind": "nullforge", "app": key, "brand": brand}, author=f"NullForge ({author})",
            summary=summary, icon=page.get("icon", ""), screenshots=[], group=group, trust="UNOFFICIAL",
            origin={"summary": nullforge.INDEX_URL, "icon": "play.google.com" if page.get("icon") else "",
                    "screenshots": ""},
        ))
    return apps


def store_package(name: str) -> str:
    """The store name of a patched build's package: app.morphe.android.youtube is com.google.android.youtube."""
    return re.sub(r"^(app\.(morphe|revanced)|anddea)\.android\.", "com.google.android.", name).removesuffix(".morphe")


def original_package(forge: dict, app_key: str) -> str:
    """The store package of the app a build was made from."""
    app = next((a for a in forge["apps"] if a["appKey"] == app_key), None)
    names = {store_package(v.get("packageName") or "") for b in (app or {}).get("brands", []) for v in b.get("variants", [])}
    named_after_it = lambda n: (not n.startswith("com."), app_key not in n.replace(".", ""), len(n), n)
    return min((n for n in names if n), key=named_after_it, default="")


def reseam(forge: dict, ids: Ids) -> list[dict]:
    release = json.loads(subprocess.run(["gh", "api", f"repos/{RESEAM_REPO}/releases/latest"],
                                        capture_output=True, text=True, check=True).stdout)
    names = {a["appKey"]: a["appName"] for a in forge["apps"]}
    apps: dict[str, dict] = {}
    for asset in release["assets"]:
        key = reseam_app(asset["name"])
        if not key or key in apps or key in nullforge.STREAMING:
            continue
        label = names.get(key, key.title())
        package = original_package(forge, key)
        page = play_page(package) if package else {}
        keyword = asset["name"].removesuffix(".apk")
        apps[key] = entry(
            ids, wanted=f"{key}-reseam", name=f"{label} Reseam", package=RESEAM_PACKAGES.get(key, ""),
            source={"kind": "github", "repo": RESEAM_REPO, "asset_keyword": keyword}, author="Reseam",
            summary=f"{label} with the Reseam patches.", icon=page.get("icon", ""), screenshots=[],
            group=PLAY_CATEGORIES.get(page.get("genre", ""), "utility"), trust="UNOFFICIAL",
            origin={"summary": f"https://github.com/{RESEAM_REPO}", "icon": "play.google.com" if page.get("icon") else "",
                    "screenshots": ""},
        )
    return list(apps.values())


def indexed(cache: Path) -> tuple[dict, dict]:
    """Both indexes' listings, by source repository and by package."""
    # F-Droid first, so its listing wins when both carry an app.
    by_repo: dict[tuple[str, str], dict] = {}
    by_package: dict[str, dict] = {}
    for name in INDEXES:
        for package, data in sorted(index(name, cache).items(), key=lambda item: (len(item[0]), item[0])):
            if "Xposed" in (data["metadata"].get("categories") or []):
                continue
            listed = listing(name, package, data)
            by_package.setdefault(package, listed)
            where = repo_of(listed["source"])
            if where and not skipped_owner(where[1]):
                by_repo.setdefault((where[0], where[1].lower()), {**listed, "repo": where[1]})
    return by_repo, by_package


def directory() -> dict[str, tuple[str, str]]:
    """GitHub repositories in AndroidFossApps with the category their first tag means to us."""
    found = {}
    for item in json.loads(fetch(LIST_URL, 120)):
        where = repo_of(item["url"])
        if where and where[0] == "github" and not item["isDead"]:
            found[where[1].lower()] = (where[1], LIST_CATEGORIES.get((item["tags"] or [""])[0], "utility"))
    return found


def planner_picks() -> list[dict]:
    """Apps that skip the star and date rules: the planner's overlay, and picks.tsv: name, where, package, and a category
    when the rules would only say utility."""
    picks = [{"name": a.get("fallbackName", "").rstrip("*"), "package": a.get("packageName") or "",
              "repo": a.get("fallbackRepo") or "", "kind": "github" if a.get("fallbackRepo") else "fdroid"}
             for a in json.loads(OVERLAY.read_text(encoding="utf-8"))
             if (a.get("fallbackRepo") or "").lower() not in (RESEAM_REPO.lower(), nullforge.REPO.lower())]
    for line in PICKS.read_text(encoding="utf-8").splitlines():
        name, where, package, group = (line.split("\t") + [""])[:4]
        kind, _, repo = where.partition(":")
        picks.append({"name": name, "package": package, "repo": repo, "kind": kind, "group": group})
    return picks


# Repositories that release several apps or variants: which one we list, and what its file is called.
# package, where its text comes from when that differs, and the source fields.
EXACT = {
    "thunderbird/thunderbird-android": ("net.thunderbird.android", "", {"asset_keyword": "thunderbird-"}),
    "tutao/tutanota": ("de.tutao.tutanota", "", {"asset_keyword": "tutanota-app-"}),
    "ente-io/ente": ("io.ente.photos.independent", "io.ente.photos.fdroid", {"asset_keyword": "ente-photos-"}),
    "ossappscollective/oss-documentscanner": (
        "com.akylas.documentscanner", "", {"tag_prefix": "com.akylas.documentscanner/android/github/"}),
    "freeyourgadget/gadgetbridge": (
        "nodomain.freeyourgadget.gadgetbridge", "", {"asset_keyword": "gadgetbridge-"}),
    "fcitx5-android/fcitx5-android": ("org.fcitx.fcitx5.android", "", {"asset_keyword": "org.fcitx.fcitx5.android-"}),
    "godotengine/godot": ("org.godotengine.editor.v4", "", {"asset_keyword": "godot_v4"}),
    "iiordanov/remote-desktop-clients": ("com.iiordanov.freeaRDP", "", {"asset_keyword": "freeaRDP-"}),
    "deckerst/aves": ("deckers.thibault.aves.libre", "", {"asset_keyword": "app-libre-"}),
    "spacecowboy/feeder": ("com.nononsenseapps.feeder", "", {"asset_keyword": "app-fdroid"}),
    "arcticons-team/arcticons": ("com.donnnno.arcticons", "", {"asset_keyword": "normal"}),
    "florisboard/florisboard": ("dev.patrickgold.florisboard", "", {"asset_keyword": "stable"}),
    "cryptomator/android": ("org.cryptomator", "", {}),
    "luoyacheng/legado-e": ("io.legado.app.release", "", {"asset_keyword": "legado_beta"}),
    "neoapplications/neo-store": ("com.machiav3lli.fdroid", "", {}),
    "yuliskov/smarttube": ("org.smarttube.stable", "app.smarttube.fdroid", {"asset_keyword": "SmartTube_stable"}),
    "lawnchairlauncher/lawnchair": ("ch.deletescape.lawnchair", "app.lawnchair", {}),
    "anysoftkeyboard/anysoftkeyboard": ("com.menny.android.anysoftkeyboard", "", {}),
    # These release no plain build of their own on GitHub, so F-Droid's is the one that updates cleanly.
    "gedsh/invizible": ("pan.alexander.tordnscrypt.stable", "",
                        {"kind": "fdroid", "package": "pan.alexander.tordnscrypt.stable"}),
    "forkgram/telegramandroid": ("org.forkgram.messenger", "", {"kind": "fdroid", "package": "org.forkgram.messenger"}),
}
# Names the F-Droid listing gives that describe the build and not the app.
NAMES = {"yuliskov/smarttube": "SmartTube", "godotengine/godot": "Godot Editor", "session-foundation/session-android": "Session",
         "fossifyorg/camera": "Fossify Camera", "fossifyorg/launcher": "Fossify Launcher"}


def one_app(kind: str, repo: str, package: str, by_repo: dict, by_package: dict) -> tuple[dict, dict]:
    """The listing that describes the app we mean, and extra source fields that point at its file."""
    exact, described_by, fields = EXACT.get(repo.lower(), ("", "", {}))
    # The package first: one repository can hold several apps.
    listed = by_package.get(described_by or exact or package) or ({} if exact else by_repo.get((kind, repo.lower()), {}))
    found = exact or package or listed.get("package", "")
    if not exact and fields.get("kind", kind) != "fdroid":
        # The index names its own build; the project's release carries the plain name.
        found = re.sub(r"\.(fdroid|nightly)$", "", found)
    return {"tags": [], **listed, "package": found}, fields


def step(text: str) -> None:
    print(text, flush=True)


def discover(cache: Path, min_stars: int, min_unreviewed: int) -> None:
    document = json.loads(SOURCES.read_text(encoding="utf-8"))
    old = document["apps"]
    ids = Ids(old, settled=document.get("ids") == IDS_VERSION)
    cutoff = (datetime.now(timezone.utc) - timedelta(days=548)).isoformat()

    by_repo, by_package = indexed(cache)
    step(f"indexes read: {len(by_repo)} source repositories")
    tagged = directory()
    picks = planner_picks()
    found = {repo.lower(): repo for repo, _ in tagged.values()}
    found.update({repo.lower(): repo for repo in popular_repos(cutoff, min_stars)})
    found.update({c["repo"].lower(): c["repo"] for (kind, _), c in by_repo.items() if kind == "github"})
    found.update({p["repo"].lower(): p["repo"] for p in picks if p["kind"] == "github" and p["repo"]})
    found.update({repo.lower(): repo for _, _, repo, _, _ in COMPANIONS})
    names = sorted(r for r in found.values() if not skipped_owner(r) and r.lower() not in BLOCKED)
    step(f"asking GitHub about {len(names)} repositories")
    info: dict[str, dict] = {}
    with ThreadPoolExecutor(6) as pool:
        for part in pool.map(github_info, [names[i:i + 50] for i in range(0, len(names), 50)]):
            info.update(part)
    others = {(kind, c["repo"]) for (kind, _), c in by_repo.items() if kind != "github"}
    others |= {(p["kind"], p["repo"]) for p in picks if p["kind"] in ("codeberg", "gitlab")}
    with ThreadPoolExecutor(24) as pool:
        forged = dict(zip(sorted(others), pool.map(lambda o: forge_info(*o), sorted(others))))

    step("patched apps")
    forge = json.loads(fetch(nullforge.INDEX_URL, 120))
    usual = {a["source"]["app"]: a["source"]["brand"] for a in old if a["source"].get("kind") == "nullforge"}
    apps = patched(forge, ids, usual) + reseam(forge, ids)
    for app_id, name, repo, keyword, package in COMPANIONS:
        facts = info[repo.lower()]
        apps.append(entry(ids, wanted=app_id, name=name, package=package,
                          source={"kind": "github", "repo": repo, "asset_keyword": keyword, **COMPANION_TAGS.get(app_id, {})},
                          author=facts["owner"],
                          summary=COMPANION_SUMMARIES.get(app_id) or facts["description"], icon=facts["avatar"],
                          screenshots=[], group="utility",
                          origin={k: f"https://github.com/{repo}" for k in ("summary", "icon")}))

    # Picks come first, so an app the planner names keeps that name.
    wanted = [(p["kind"], p["repo"], p["package"], p["name"]) for p in picks]
    ranked = []
    for (kind, _), c in by_repo.items():
        facts = info.get(c["repo"].lower()) if kind == "github" else forged.get((kind, c["repo"]))
        if facts and facts["stars"] >= min_stars and not facts["archived"]:
            ranked.append((facts["stars"], kind, c["repo"]))
    in_index = {repo.lower() for _, _, repo in ranked}
    ranked += [(i["stars"], "github", found[r]) for r, i in info.items()
               if r not in in_index and i["stars"] >= (min_stars if r in tagged else min_unreviewed) and not i["archived"] and i["apk"]
               and i["released"] >= cutoff and not (i["topics"] & NOT_APPS)]
    wanted += [(kind, repo, "", "") for _, kind, repo in sorted(ranked, key=lambda r: (-r[0], r[2].lower()))]
    step(f"reading {len(wanted)} projects")

    def read(row: tuple) -> dict | None:
        kind, repo, package, name = row
        facts = info.get(repo.lower()) if kind == "github" else forged.get((kind, repo))
        listed, fields = one_app(kind, repo, package, by_repo, by_package)
        if kind == "fdroid":
            facts = {"description": "", "owner": listed.get("author") or "", "avatar": "", "archived": False,
                     "apk": False, "released": ""} if listed.get("index") else None
        if not facts or facts["archived"]:
            return None
        # GitHub's latest release can be another app's when one repository releases several.
        released = (facts["apk"] or "tag_prefix" in fields or "asset_keyword" in fields) and (facts["released"] >= cutoff or bool(name))
        on_fdroid = listed.get("index") == "f-droid" and (listed["updated"] >= cutoff or bool(name))
        if not released and not on_fdroid:
            return None
        if not listed["package"]:
            listed["package"] = application_id(repo)
        text = " ".join((listed.get("summary") or facts["description"] or "").split())
        if not listed["package"] or (not name and not listed.get("index") and not finished_app(repo, listed["package"], text)):
            return None
        page = {}
        if not name and not listed.get("name"):
            page = play_page(listed["package"])
        if not text or sum(ord(c) > 0x2E7F for c in text) > 5:
            if not name:
                return None
            text = f"{name}, an Android app by {facts['owner'] or 'its developers'}."
        listed["summary" if listed.get("summary") else "text"] = text
        plain = repo.split("/")[-1]
        if plain == plain.lower():
            plain = re.sub(r"[-_]+", " ", plain).title()
        title = name or NAMES.get(repo.lower()) or short_name(listed.get("name") or page.get("name") or plain)
        return {"kind": kind, "repo": repo, "fields": fields, "listed": {**listed, "name": title},
                "facts": {**facts, "description": text}, "fdroid": not released or fields.get("kind") == "fdroid"}

    with ThreadPoolExecutor(20) as pool:
        read_apps = list(pool.map(read, wanted))
    grouped = {p["repo"].lower(): p["group"] for p in picks if p.get("group")}
    packages = {a["package"] for a in apps if a["trust"] != "UNOFFICIAL"}
    repos = {a["source"].get("repo", "").lower() for a in apps}
    for row in filter(None, read_apps):
        package, repo = row["listed"]["package"], row["repo"].lower()
        # A project that moved can be found under both repositories, so its present name is remembered too.
        now = row["facts"].get("now", repo)
        if package in packages or (repo and {repo, now} & repos):
            continue
        packages.add(package)
        repos |= {repo, now}
        app = open_source(row["listed"], row["kind"], row["repo"] or row["listed"]["name"], row["facts"], ids,
                          from_fdroid=row["fdroid"])
        if not row["fdroid"]:
            app["source"].update(row["fields"])
        if repo in grouped:
            app["category"] = grouped[repo]
        elif app["category"] == "utility" and repo in tagged:
            app["category"] = tagged[repo][1]
        apps.append(app)

    step("icons and categories")

    def dress(app: dict) -> None:
        better_icon(app)
        if app["category"] == "utility" and app["trust"] != "UNOFFICIAL":
            genre = play_page(app["package"]).get("genre", "")
            app["category"] = PLAY_CATEGORIES.get(genre, "games" if genre.startswith("GAME") else "utility")

    with ThreadPoolExecutor(20) as pool:
        list(pool.map(dress, apps))
    # A rebuild with no store page of its own borrows the icon of the same app's other rebuild.
    base = lambda a: a["id"].rsplit("-", 1)[0]
    icons = {base(a): a for a in apps if a["trust"] == "UNOFFICIAL" and a["icon"]}
    for app in apps:
        if app["trust"] == "UNOFFICIAL" and not app["icon"] and base(app) in icons:
            other = icons[base(app)]
            app["icon"], app["from"]["icon"] = other["icon"], other["from"].get("icon", "")

    # Pictures an earlier run already found stay.
    before = {a["id"]: a for a in old}
    for app in apps:
        app["screenshots"] = app["screenshots"] or (before.get(app["id"], {}).get("screenshots") or [] if ids.settled else [])
    gone = [f"{a['id']}\t{a['name']}\t{(a['source'].get('repo') or a['source'].get('app') or '')}"
            for a in old if a["id"] not in ids.used and a["id"] not in ids.taken]
    DROPPED.write_text("".join(line + "\n" for line in sorted(gone)), encoding="utf-8")
    renamed = {a["was"]: a["id"] for a in sorted(apps, key=lambda a: a["id"]) if a.get("was")}
    listing_ = json.dumps(renamed, indent=2)
    RENAMED_ASSET.write_text(listing_ + "\n", encoding="utf-8")
    RENAMED_WORKER.write_text(f"// Ids used up to 2.0.3 and what they are now. Written by catalog-pipeline/discover.py.\n"
                              f"export const RENAMED = {listing_};\n", encoding="utf-8")
    document["ids"] = IDS_VERSION
    document["apps"] = sorted(apps, key=lambda a: a["id"])
    SOURCES.write_text(json.dumps(document, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"{len(apps)} apps: {sum(a['trust'] == 'UNOFFICIAL' for a in apps)} patched, {len(gone)} old ids not found, "
          f"{len(renamed)} renamed")


def self_test() -> None:
    assert repo_of("https://github.com/A/B.git/") == ("github", "A/B")
    assert repo_of("https://codeberg.org/a/b/src/branch/main") == ("codeberg", "a/b")
    assert repo_of("https://example.org/a/b") is None
    assert category(["Internet", "Web Browser"], "x") == "browsers"
    assert category(["Reading"], "Manga reader") == "anime"
    assert category(["Puzzle Game"], "x") == "games"
    assert category(["System"], "x") == "utility"
    mail, calendar = {"index": "f-droid", "package": "de.tutao.tutanota"}, {"index": "f-droid", "package": "de.tutao.calendar"}
    listed, fields = one_app("github", "tutao/tutanota", "", {("github", "tutao/tutanota"): calendar},
                             {"de.tutao.tutanota": mail, "de.tutao.calendar": calendar})
    assert listed["package"] == "de.tutao.tutanota" and fields["asset_keyword"] == "tutanota-app-"
    assert one_app("github", "a/b", "", {("github", "a/b"): {"package": "a.b.fdroid"}}, {})[0]["package"] == "a.b"
    assert reseam_app("youtube-arm64-v8a-reseam.apk") == "youtube"
    assert pick_icon(["third_party/x/icon.png", "docs/images/logo.png", "a/ic_launcher_foreground.png"]) == "docs/images/logo.png"
    assert genre_of('href="/store/apps/category/FAMILY" "applicationCategory":"PRODUCTIVITY"') == "PRODUCTIVITY"
    assert stated_package({"app/build.gradle.kts": 'namespace = "a.b"', "x/build.gradle": "applicationId 'c.d'"}) == "c.d"
    assert stated_package({"app.config.js": "android: { package: 'xyz.app' }"}) == "xyz.app"
    assert pick_icon(["a/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png", "app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
                      "app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp"]) == "app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp"
    microg = {"id": "microg-re", "icon": "", "from": {}, "trust": "VERIFIED_SOURCE", "package": "app.morphe.android.gms"}
    better_icon(microg)
    assert "microg/GmsCore" in microg["icon"]
    assert finished_app("a/b", "com.a.b", "A notes app")
    assert not finished_app("a/b", "com.a.demo", "A notes app")
    assert not finished_app("a/b", "com.a.b", "安卓技术中台项目")
    assert all(p["name"] and (p["package"] or p["repo"]) for p in planner_picks())
    assert short_name("Element X - Secure Chat & Call") == "Element X" and short_name("KDE-Connect") == "KDE-Connect"
    assert store_package("app.morphe.android.apps.youtube.music") == "com.google.android.apps.youtube.music"
    assert reseam_app("reddit-reseam.apk") == "reddit"
    assert reseam_app("reddit-beta-reseam.apk") == ""
    old = [{"id": "kept", "source": {"kind": "github", "repo": "A/B"}, "added_at": "2026-12-01"}]
    ids = Ids(old)
    assert ids.claim({"kind": "github", "repo": "a/b"}, "", "new") == ("kept", "2026-12-01", "")
    assert ids.claim({"kind": "github", "repo": "c/d"}, "", "kept", "C") == ("kept-c", "", "")
    moved = Ids([{"id": "fb", "source": {"kind": "nullforge", "app": "facebook", "brand": "x"}}])
    assert moved.claim({"kind": "nullforge", "app": "facebook", "brand": "y"}, "", "new", patched=True)[0] == "fb"
    moving = Ids([{"id": "yt-music-revanced", "source": {"kind": "nullforge", "app": "youtubemusic"}},
                  {"id": "rikkahub", "source": {"kind": "github", "repo": "r/h"}}], settled=False)
    assert moving.claim({"kind": "nullforge", "app": "youtubemusic"}, "", "youtube-music-morphe", patched=True)[::2] == (
        "youtube-music-morphe", "yt-music-revanced")
    assert moving.claim({"kind": "github", "repo": "R/H"}, "", "rikka-hub")[::2] == ("rikkahub", "")
    print("ok")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--cache", type=Path, default=ROOT / ".cache" / "index")
    parser.add_argument("--min-stars", type=int, default=300)
    parser.add_argument("--min-unreviewed", type=int, default=1000)
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
    else:
        discover(args.cache, args.min_stars, args.min_unreviewed)
    return 0


if __name__ == "__main__":
    sys.exit(main())
