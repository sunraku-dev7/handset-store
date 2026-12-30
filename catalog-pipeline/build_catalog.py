#!/usr/bin/env python3
"""Build an owned Handset catalog feed from upstream release sources.

Reads `catalog-pipeline/sources.json`, resolves the latest APK release from each upstream
host, and writes:

    shelf/                    the catalog, for versions from 2.0.4 (FORMAT.md)
    catalog-manifest.json     generation metadata

Installs up to 2.0.3 read other files. handset-data builds those from its own frozen copy in old/.

Usage:
    GITHUB_TOKEN=... python3 catalog-pipeline/build_catalog.py --out dist
    python3 catalog-pipeline/build_catalog.py --self-test
"""

from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import os
import re
import shutil
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

import nullforge

ROOT = Path(__file__).resolve().parent.parent
PIPELINE = Path(__file__).resolve().parent

SCHEMA = 1
REPO = os.environ.get("HANDSET_REPO", "sunraku-dev7/handset-store")
USER_AGENT = f"handset-catalog/1.0 (+https://github.com/{REPO})"
ABI_SCORE = [
    ("universal", 50),
    ("arm64", 40),
    ("aarch64", 40),
    ("v8a", 40),
    ("armeabi", 30),
    ("armv7", 30),
    ("arm32", 30),
    ("x86_64", 20),
    ("x86", 10),
]
REJECT_TOKENS = (".idsig", ".sha256", ".sig", ".asc", ".zip", "debug", "testapp")
# Alpine and OpenWrt packages end in .apk too. Mirrors ReleaseAssetNames.isLinuxPackage in the app.
LINUX_PACKAGE = re.compile(r"[-_](linux|openwrt)[-_]|musl\.")
# Builds for watches, TVs and cars, with a test key, or signed by Google Play. Mirrors ReleaseAssetNames.isSpecial.
SPECIAL = re.compile(r"(?<![a-z])wear|automotive|(?<![a-z])(android)?tv(?![a-z])|test-?key|google[-_]?play|play-?store")


# ---------------------------------------------------------------------------
# Network
# ---------------------------------------------------------------------------

class Fetcher:
    def __init__(self, token: str | None, cache_dir: Path | None, ttl: int):
        self.token = token
        self.cache_dir = cache_dir
        self.ttl = ttl
        self.warnings: list[str] = []
        self._lock = threading.Lock()
        self._key_locks: dict[str, threading.Lock] = {}

    def _lock_for(self, key: str) -> threading.Lock:
        with self._lock:
            lock = self._key_locks.get(key)
            if lock is None:
                lock = threading.Lock()
                self._key_locks[key] = lock
            return lock

    def _cache_path(self, key: str) -> Path | None:
        if not self.cache_dir:
            return None
        safe = re.sub(r"[^a-zA-Z0-9._-]", "_", key)
        return self.cache_dir / f"{safe}.json"

    def json(self, url: str, cache_key: str) -> object:
        with self._lock_for(cache_key):
            path = self._cache_path(cache_key)
            cached = None
            if path and path.exists():
                try:
                    cached = json.loads(path.read_text())
                except Exception:
                    cached = None
                if cached is not None and time.time() - path.stat().st_mtime < self.ttl:
                    return cached

            headers = {"User-Agent": USER_AGENT, "Accept": "application/json"}
            if self.token and "api.github.com" in url:
                headers["Authorization"] = f"Bearer {self.token}"
            request = urllib.request.Request(url, headers=headers)
            try:
                try:
                    with urllib.request.urlopen(request, timeout=30) as response:
                        payload = json.loads(response.read())
                except (TimeoutError, urllib.error.URLError) as slow:
                    # One slow answer would drop the app from the store, so ask once more. A 404 stays a 404.
                    if isinstance(slow, urllib.error.HTTPError) and slow.code < 500:
                        raise
                    with urllib.request.urlopen(request, timeout=30) as response:
                        payload = json.loads(response.read())
                if path:
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_text(json.dumps(payload))
                return payload
            except Exception as exc:  # noqa: BLE001 - network flakiness is expected
                with self._lock:
                    self.warnings.append(f"{url}: {exc}")
                    if cached is not None:
                        self.warnings.append(f"{url}: using stale cache")
                        return cached
                raise

    def graphql(self, query: str) -> dict:
        request = urllib.request.Request("https://api.github.com/graphql", json.dumps({"query": query}).encode(),
                                         {"Authorization": f"Bearer {self.token}", "User-Agent": USER_AGENT})
        with urllib.request.urlopen(request, timeout=40) as response:
            data = json.loads(response.read()).get("data")
        if not data:
            raise ValueError("GitHub sent no data")
        return data

    def length(self, url: str) -> int:
        """How big a file is, as its server says, or 0. The address names the version, so an answer stays true."""
        path = self._cache_path(f"size-{url}")
        if path and path.exists():
            return int(path.read_text())
        request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT}, method="HEAD")
        try:
            with urllib.request.urlopen(request, timeout=20) as response:
                size = int(response.headers.get("Content-Length") or 0)
        except Exception as exc:  # noqa: BLE001 - the app is listed without its size then
            with self._lock:
                self.warnings.append(f"{url}: no size, {exc}")
            return 0
        if path and size:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(str(size))
        return size


def _keyword_matches(asset_name: str, keyword: str) -> bool:
    low = asset_name.lower()
    kw = keyword.lower().strip()
    if kw in ("", "apk", ".apk"):
        return True
    if "lite" not in kw and re.search(r"(?:^|[-_.])lite(?:[-_.]|$)", low):
        return False
    if low.startswith(kw):
        return True
    stem = kw.rstrip("-_")
    norm_kw = re.sub(r"[^a-z0-9]", "", stem)
    if len(norm_kw) >= 4:
        norm_low = re.sub(r"[^a-z0-9]", "", low)
        if "lite" not in norm_kw and f"{norm_kw}lite" in norm_low:
            return False
        return kw in low or norm_kw in norm_low
    if stem:
        return bool(re.search(rf"(?:^|[-_.]){re.escape(stem)}(?:[-_.]|$)", low))
    return kw in low


TAGGED_VERSION = re.compile(r"(?:^|[-_.])[vV](\d+(?:(?:\.|build)\d+)+)")
DOTTED_NUMBER = re.compile(r"\d+(?:(?:\.|build)\d+)+")


def asset_version(name: str) -> tuple[int, ...]:
    """Version numbers found in an asset name. Mirrors ReleaseAssetNames.version in the app."""
    stem = name.rsplit(".", 1)[0]
    tagged = TAGGED_VERSION.search(stem)
    found = tagged or DOTTED_NUMBER.search(stem)
    if not found:
        return ()
    return tuple(int(part) for part in re.split(r"\.|build", found.group(1 if tagged else 0)))


def pick_asset(assets: list[dict], keyword: str) -> dict | None:
    candidates = []
    for asset in assets:
        name = (asset.get("name") or "").lower()
        if not name.endswith(".apk"):
            continue
        if any(token in name for token in REJECT_TOKENS) or LINUX_PACKAGE.search(name):
            continue
        candidates.append(asset)
    if not candidates:
        return None
    if keyword:
        kw = keyword.lower()
        hits = [a for a in candidates if _keyword_matches(a.get("name") or "", keyword)]
        if not hits:
            return None
        prefix_hits = [a for a in hits if (a.get("name") or "").lower().startswith(kw)]
        candidates = prefix_hits or hits

    # F-Droid flavors can ship under a different package name, so use the regular build when both exist.
    non_fdroid = [
        a for a in candidates
        if not any(flavor in (a.get("name") or "").lower() for flavor in ("fdroid", "huawei"))
    ]
    if non_fdroid:
        candidates = non_fdroid
    candidates = [a for a in candidates if not SPECIAL.search(a["name"].lower())] or candidates

    def score(asset: dict) -> int:
        name = (asset.get("name") or "").lower()
        base = 55
        if "universal" in name:
            base = 60
        else:
            for token, value in ABI_SCORE:
                if token in name:
                    base = value
                    break
        if "-legacy" in name or "_legacy" in name:
            base -= 25
        if "-lite" in name or "_lite" in name:
            base -= 15
        return base

    def rank(asset: dict) -> tuple:
        name = (asset.get("name") or "").lower()
        runs_on_phones = not re.search(r"x86|(?<![a-z0-9])x64|amd64", name) or "universal" in name
        regular = not any(tag in name for tag in ("-legacy", "_legacy", "-lite", "_lite"))
        # One release can hold several versions of the same app, so the newest beats list order.
        return runs_on_phones, regular, asset_version(name), score(asset)

    return max(candidates, key=rank)


def normalize_version(tag: str, asset_name: str, updated_at: str = "") -> str:
    tag = (tag or "").strip()
    stem = re.sub(r"\.apk$", "", asset_name or "", flags=re.IGNORECASE)
    # Multi-app bundle releases (e.g., morphe-apps-v2026.12.19) carry per-app version in asset_name.
    if tag.lower().startswith("morphe-apps"):
        m_asset = re.search(r"-[vV](\d[\d.]*(?:\.prod\.\d+|-prod\.\d+)?)", stem)
        if m_asset:
            return m_asset.group(1).rstrip(".-")
        m_date = re.search(r"(\d{4}\.\d{2}\.\d{2})$", stem)
        if m_date:
            return m_date.group(1)
    # A date used as a tag (260820, 20261201) says nothing about the app; the file name does.
    if re.fullmatch(r"\d{6,8}(?:-\d+)?", tag):
        m_named = re.search(r"-[vV](\d+(?:\.\d+)+)", stem)
        if m_named:
            return m_named.group(1)
    if tag and tag.lower() not in ("latest", "all"):
        # Monorepo tag like "photos-v1.3.72" or "com.akylas.documentscanner/android/github/2.00.3/169"
        if "/" in tag:
            m_slash = re.search(r"/(\d+\.\d+(?:\.\d+)*)(?:/|$)", tag)
            if m_slash:
                return m_slash.group(1)
        m_prefixed = re.match(r"^[a-zA-Z_-]+[vV](\d[\d.]*(?:[-+._][a-zA-Z0-9]+)*)$", tag)
        if m_prefixed:
            return m_prefixed.group(1)
        plain = tag[1:] if tag[0] in "vV" else tag
        if not plain[:1].isdigit():
            # THUNDERBIRD_26_1, r20261217 or v.1.8.3: the phone reports the plain number, so publish that.
            named = re.search(r"(?<!\d)\d{1,6}(?:\.\d{1,6})+(?!\d)", stem)
            tagged = re.search(r"\d+(?:[._]\d+)+", tag)
            if named or tagged:
                return (named or tagged).group(0).replace("_", ".")
        return plain
    match = re.search(r"(?:^|[-_.])[vV](\d+(?:\.\d+)+)", stem)
    if match:
        return match.group(1).rstrip(".-")
    return updated_at.strip() or "Latest"


def human_size(size: int) -> str:
    if not size or size <= 0:
        return "Varies"
    if size >= 1024 * 1024:
        return f"{size / (1024 * 1024):.1f} MB"
    return f"{max(1, size // 1024)} KB"


def repo_url(kind: str, repo: str, package: str) -> str:
    if kind == "github":
        return f"https://github.com/{repo}"
    if kind == "gitlab":
        return f"https://gitlab.com/{repo}"
    if kind == "codeberg":
        return f"https://codeberg.org/{repo}"
    if package:
        return f"https://f-droid.org/packages/{package}"
    return ""


# ---------------------------------------------------------------------------
# Resolution
# ---------------------------------------------------------------------------

class Resolver:
    def __init__(self, fetcher: Fetcher):
        self.fetcher = fetcher
        self._memo: dict[tuple[str, str], tuple[str, list[dict]]] = {}
        self._lock = threading.Lock()
        self.stars: dict[str, int] = {}

    def ask_together(self, repos: list[str], ask=None) -> None:
        """Newest release and stars of many GitHub projects, a hundred to a request.

        A job on GitHub may send 1,000 requests an hour, and there are more projects than that. What this leaves out
        (moved, no release, over a hundred files) is asked on its own by releases().
        """
        ask = ask or self.fetcher.graphql
        fields = "stargazerCount latestRelease{tagName releaseAssets(first:100){totalCount nodes{name size downloadUrl updatedAt}}}"

        def batch(part: list[str]) -> None:
            query = " ".join("r%d:repository(owner:%s,name:%s){%s}" % (i, *map(json.dumps, repo.split("/", 1)), fields)
                             for i, repo in enumerate(part))
            try:
                data = ask("{" + query + "}")
            except Exception as exc:  # noqa: BLE001 - GitHub gives up on a query that takes too long
                if len(part) > 20:
                    batch(part[:len(part) // 2])
                    batch(part[len(part) // 2:])
                else:
                    self.fetcher.warnings.append(f"asking {len(part)} projects together: {exc}")
                return
            for i, repo in enumerate(part):
                node = data.get(f"r{i}") or {}
                self.stars[repo.lower()] = node.get("stargazerCount") or 0
                release = node.get("latestRelease")
                if release and release["releaseAssets"]["totalCount"] <= 100:
                    self._memo[("github", repo.lower())] = (release["tagName"], [
                        {"name": a["name"], "size": int(a["size"] or 0), "url": a["downloadUrl"], "date": (a["updatedAt"] or "")[:10]}
                        # By name, as GitHub lists them elsewhere. Of two files that fit equally well, pick_asset takes the first.
                        for a in sorted(release["releaseAssets"]["nodes"], key=lambda a: a["name"].lower())])

        names = sorted({repo.lower(): repo for repo in repos}.values(), key=str.lower)
        with ThreadPoolExecutor(3) as pool:
            list(pool.map(batch, [names[i:i + 100] for i in range(0, len(names), 100)]))

    def releases(self, kind: str, repo: str) -> tuple[str, list[dict]]:
        key = (kind, repo.lower())
        with self._lock:
            if key in self._memo:
                return self._memo[key]
        if kind == "github":
            data = self.fetcher.json(
                f"https://api.github.com/repos/{repo}/releases/latest",
                f"github-{repo}",
            )
            tag = data.get("tag_name") or "latest"
            assets = [
                {
                    "name": a.get("name", ""),
                    "size": int(a.get("size") or 0),
                    "url": a.get("browser_download_url", ""),
                    "date": (a.get("updated_at") or "")[:10],
                }
                for a in data.get("assets") or []
            ]
        elif kind == "gitlab":
            encoded = repo.replace("/", "%2F")
            data = self.fetcher.json(
                f"https://gitlab.com/api/v4/projects/{encoded}/releases?per_page=1",
                f"gitlab-{repo}",
            )
            release = (data or [{}])[0]
            tag = release.get("tag_name") or "latest"
            assets = []
            for link in (release.get("assets") or {}).get("links") or []:
                url = link.get("direct_asset_url") or link.get("url") or ""
                name = link.get("name") or url.rsplit("/", 1)[-1]
                assets.append({"name": name, "size": 0, "url": url, "date": (release.get("released_at") or "")[:10]})
        elif kind == "codeberg":
            data = self.fetcher.json(
                f"https://codeberg.org/api/v1/repos/{repo}/releases/latest",
                f"codeberg-{repo}",
            )
            tag = data.get("tag_name") or "latest"
            assets = [
                {
                    "name": a.get("name", ""),
                    "size": int(a.get("size") or 0),
                    "url": a.get("browser_download_url", ""),
                    "date": (a.get("created_at") or "")[:10],
                }
                for a in data.get("assets") or []
            ]
        else:
            raise ValueError(f"unsupported host {kind}")
        with self._lock:
            self._memo[key] = (tag, assets)
        return tag, assets

    def releases_matching(self, kind: str, repo: str, keyword: str, tag_prefix: str = "") -> tuple[str, list[dict]]:
        if not tag_prefix:
            tag, assets = self.releases(kind, repo)
            if pick_asset(assets, keyword) is not None or kind != "github":
                return tag, assets
        if kind != "github":
            return self.releases(kind, repo)
        key = ("github_list", repo.lower())
        with self._lock:
            cached = self._memo.get(key)
        if cached is not None:
            releases_list = cached[1]
        else:
            releases_list = self.fetcher.json(
                f"https://api.github.com/repos/{repo}/releases?per_page=20",
                f"github-list-{repo}",
            )
            with self._lock:
                self._memo[key] = ("list", releases_list if isinstance(releases_list, list) else [])
        for rel in releases_list if isinstance(releases_list, list) else []:
            if rel.get("draft") or rel.get("prerelease"):
                continue
            rtag = rel.get("tag_name") or ""
            if tag_prefix and not rtag.startswith(tag_prefix):
                continue
            rassets = [
                {
                    "name": a.get("name", ""),
                    "size": int(a.get("size") or 0),
                    "url": a.get("browser_download_url", ""),
                    "date": (a.get("updated_at") or "")[:10],
                }
                for a in rel.get("assets") or []
            ]
            if pick_asset(rassets, keyword) is not None:
                return rtag or "latest", rassets
        return self.releases(kind, repo)

    def release(self, repo: str, tag: str) -> tuple[str, list[dict]]:
        found = self.fetcher.json(f"https://api.github.com/repos/{repo}/releases/tags/{tag}", f"github-{repo}-{tag}")
        return found["tag_name"], [{"name": a["name"], "size": int(a.get("size") or 0), "url": a["browser_download_url"]}
                                   for a in found.get("assets") or []]

    def nullforge(self) -> dict:
        return self.fetcher.json(nullforge.INDEX_URL, "nullforge-index")

    def fdroid(self, package: str) -> tuple[str, str]:
        data = self.fetcher.json(
            f"https://f-droid.org/api/v1/packages/{package}",
            f"fdroid-{package}",
        )
        version_code = str(data.get("suggestedVersionCode") or "")
        version_name = version_code
        for entry in data.get("packages") or []:
            if entry.get("versionName"):
                version_name = entry["versionName"]
                break
        url = f"https://f-droid.org/repo/{package}_{version_code}.apk"
        return version_name, url


# ---------------------------------------------------------------------------
# Build
# ---------------------------------------------------------------------------

def _resolve_one(source: dict, resolver: Resolver) -> tuple[dict | None, list[dict] | None, str | None]:
    """The app as listed, the files of its release, and what went wrong."""
    spec = source.get("source") or {}
    kind = (spec.get("kind") or "github").lower()
    keyword = spec.get("asset_keyword") or ""
    repo = (spec.get("repo") or "").strip()
    package = (spec.get("package") or source.get("package") or "").strip()
    allow_pending = bool(spec.get("allow_pending", False))
    download_url = ""
    version = "Latest"
    size = "Varies"
    updated_at = notes = helper = ""
    choices: list[dict] = []
    files: list[dict] | None = None

    try:
        if kind == "nullforge":
            build = nullforge.build_for(resolver.nullforge(), spec.get("app", ""), spec.get("brand", ""))
            choices = nullforge.choices(resolver.nullforge(), spec.get("app", ""), spec.get("brand", ""))
            if build:
                kind, repo, keyword = "github", nullforge.REPO, build["keyword"]
                download_url, version, updated_at = build["url"], build["version"], build["date"]
                size = human_size(build["size"])
                package = build["package"] or package
                notes = build["notes"]
                helper = build["needs"]
        elif spec.get("direct_url"):
            download_url = spec["direct_url"]
            version = normalize_version("", download_url)
        elif spec.get("tag"):
            # One fixed release, kept for apps that cannot use the newer ones.
            resolved_tag, resolved_assets = resolver.release(repo, spec["tag"])
            best = pick_asset(resolved_assets, keyword)
            if best is None:
                return None, None, f"{source['id']}: no .apk asset in {repo} {spec['tag']}"
            files = resolved_assets
            download_url, size = best["url"], human_size(best["size"])
            version = normalize_version(resolved_tag, best["name"])
        elif kind == "fdroid":
            version, download_url = resolver.fdroid(package or spec.get("package", ""))
        else:
            tag_prefix = (spec.get("tag_prefix") or "").strip()
            best = None
            resolved_tag, resolved_assets = resolver.releases_matching(kind, repo, keyword, tag_prefix)
            best = pick_asset(resolved_assets, keyword)
            if repo:
                files = resolved_assets
            if best is None:
                if allow_pending:
                    version = "Queued"
                elif not package:
                    return None, files, f"{source['id']}: no .apk asset in {repo}"
                else:
                    version, download_url = resolver.fdroid(package)
                    kind = "fdroid"
            else:
                download_url = best["url"]
                updated_at = best.get("date") or ""
                size = human_size(best["size"])
                version = normalize_version(resolved_tag, best["name"], updated_at)
    except Exception as exc:  # noqa: BLE001
        if allow_pending:
            version = "Queued"
        else:
            return None, files, f"{source['id']}: {exc}"

    # Never publish an entry that has nothing to download. allow_pending entries come back on their own once an upstream build appears.
    if not download_url:
        return None, files, None
    if not download_url.lower().split("?")[0].endswith(".apk"):
        return None, files, f"{source['id']}: resolved non-apk url {download_url}"
    if size == "Varies":
        size = human_size(resolver.fetcher.length(download_url))

    entry_repo = repo if kind in ("github", "gitlab", "codeberg") else ""
    summary = (source.get("summary") or "").strip()
    screenshots = [s for s in (source.get("screenshots") or []) if isinstance(s, str) and s.startswith("https://")][:6]
    app_entry = {
        "id": source["id"],
        "name": source.get("name") or source["id"],
        "icon": source.get("icon") or "",
        "category": source.get("category") or "utility",
        "author": source.get("author") or "",
        "package": package,
        "repo": entry_repo,
        "version": version,
        "size": size,
        "platform": "Android",
        "downloadUrl": download_url,
        "fileMatch": keyword,
        "_kind": kind,
        # The repository also releases other apps under the same file names, so only the exact link is safe.
        "_link_only": bool(spec.get("tag_prefix") or spec.get("tag")),
        "_added": source.get("added_at") or "",
        "_was": source.get("was") or "",
        "_choices": choices,
        "_notes": notes,
        "_needs": helper,
        "_updated": updated_at,
        "_summary": summary,
        "_screenshots": screenshots,
    }
    return app_entry, files, None


def build(sources: dict, fetcher: Fetcher, resolver: Resolver) -> tuple[list[dict], dict, list[str]]:
    apps: list[dict] = []
    failures: list[str] = []
    files: dict[str, list[dict]] = {}

    source_list = sources.get("apps", [])
    if fetcher.token:
        places = [a.get("source") or {} for a in source_list]
        resolver.ask_together([p["repo"] for p in places if (p.get("kind") or "github") == "github" and "/" in (p.get("repo") or "")])
    with ThreadPoolExecutor(max_workers=10) as pool:
        results = list(pool.map(lambda s: _resolve_one(s, resolver), source_list))

    for source, (app_entry, assets, err) in zip(source_list, results):
        if assets is not None:
            files[source["id"]] = assets
        if err:
            failures.append(err)
        elif app_entry:
            apps.append(app_entry)

    return apps, {"files": files}, failures


def release_files(app: dict, assets: list[dict]) -> list[dict]:
    """The APKs of this app in its release, when the phone has more than one to choose from."""
    folder = app["downloadUrl"].rpartition("/")[0] + "/"
    files = []
    for asset in assets:
        name = asset.get("name") or ""
        if (not name.lower().endswith(".apk") or any(token in name.lower() for token in REJECT_TOKENS)
                or not _keyword_matches(name, app["fileMatch"])):
            continue
        row = {"name": name, "bytes": int(asset.get("size") or 0)}
        if asset["url"] != folder + name:
            row["url"] = asset["url"]
        files.append(row)
    return files if len(files) > 1 else []


def to_record(app: dict, assets: list[dict] = ()) -> dict:
    """One app as the store reads it: everything about it, in one place. Empty fields are left out."""
    kind = app["_kind"]
    hosted = app["repo"] if kind in ("github", "gitlab", "codeberg") and not app.get("_link_only") else ""
    record = {
        "id": app["id"],
        "name": app["name"],
        "about": app.get("_summary") or "",
        "icon": app["icon"],
        "version": app["version"],
        "apk": app["downloadUrl"],
        "files": release_files(app, assets),
        "choices": app.get("_choices") or [],
        "notes": app.get("_notes") or "",
        "needs": app.get("_needs") or "",
        "stars": app.get("_stars") or 0,
        "page": repo_url(kind, app["repo"], app["package"]),
        "host": kind if hosted else "",
        "repo": hosted,
        "match": app["fileMatch"],
        "package": app["package"],
        "category": app["category"],
        "size": app["size"],
        "author": app["author"],
        "shots": app.get("_screenshots") or [],
        "added": app.get("_added") or "",
        "updated": app.get("_updated") or "",
    }
    return {key: value for key, value in record.items() if value}


# ---------------------------------------------------------------------------
# The shelf: what versions from 2.0.4 read. FORMAT.md describes it.
# ---------------------------------------------------------------------------

SHELF_FORMAT = 1
# A phone that was last opened longer ago than this many publishes takes the whole catalog again.
SHELF_STEPS = 30
LIVE_DATA = "https://raw.githubusercontent.com/sunraku-dev7/handset-data/data/"


def shelf_text(records: list[dict]) -> bytes:
    """The one way to write a catalog, so the same apps always give the same hash. Shelf.kt writes it the same way."""
    rows = sorted(records, key=lambda r: r["id"])
    return json.dumps(rows, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")


def shelf_step(old: list[dict], new: list[dict]) -> dict:
    """What changed between two catalogs: removed ids, and the changed fields of each app. null removes a field."""
    before, after = {r["id"]: r for r in old}, {r["id"]: r for r in new}
    changed = {}
    for app_id, record in after.items():
        was = before.get(app_id, {})
        fields = {k: v for k, v in record.items() if was.get(k) != v}
        fields.update({k: None for k in was if k not in record})
        if fields:
            changed[app_id] = fields
    return {"gone": sorted(set(before) - set(after)), "set": changed}


def shelf_apply(records: list[dict], step: dict) -> list[dict]:
    apps = {r["id"]: r for r in records if r["id"] not in step["gone"]}
    for app_id, fields in step["set"].items():
        merged = {**apps.get(app_id, {}), **fields}
        apps[app_id] = {k: v for k, v in merged.items() if v is not None}
    return list(apps.values())


def fetch_live(base: str) -> dict | None:
    """The catalog that is published now, with its steps. None when there is none yet."""
    def read(name: str) -> bytes:
        request = urllib.request.Request(base + "shelf/" + name, headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(request, timeout=30) as response:
            return response.read()

    try:
        now = json.loads(read("now.json"))
        body = read(f"all-{now['hash'][:16]}.json")
        if hashlib.sha256(body).hexdigest() != now["hash"]:
            return None
        steps = []
        for step in now["steps"]:
            steps.append({**step, "_body": read(f"step-{step['from'][:16]}-{step['to'][:16]}.json")})
        return {"now": now, "records": json.loads(body), "steps": steps}
    except Exception as exc:  # noqa: BLE001 - without it phones take the whole catalog once
        print(f"no published shelf to build on: {exc}", file=sys.stderr)
        return None


def keep_unreachable(records: list[dict], live: dict | None, listed: set[str], failures: list[str]) -> list[dict]:
    """An app whose host did not answer today keeps what was published yesterday. One that is really gone goes."""
    have = {r["id"] for r in records}
    asleep = {f.partition(": ")[0] for f in failures if re.search(r"timed out|HTTP Error (5|403|429)|Connection|URLError|urlopen", f)}
    return records + [r for r in (live or {}).get("records", []) if r["id"] in asleep & listed and r["id"] not in have]


def write_shelf(out: Path, records: list[dict], live: dict | None, made: str) -> dict:
    shelf = out / "shelf"
    shelf.mkdir(parents=True)
    body = shelf_text(records)
    digest = hashlib.sha256(body).hexdigest()
    steps = live["steps"] if live else []
    if live and live["now"]["hash"] != digest:
        change = shelf_step(live["records"], records)
        # Never publish a step that does not lead exactly to the new catalog.
        assert shelf_text(shelf_apply(live["records"], change)) == body
        text = json.dumps(change, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
        steps = steps + [{"from": live["now"]["hash"], "to": digest, "bytes": len(text), "_body": text}]
    steps = steps[-SHELF_STEPS:]
    for step in steps:
        (shelf / f"step-{step['from'][:16]}-{step['to'][:16]}.json").write_bytes(step["_body"])
    (shelf / f"all-{digest[:16]}.json").write_bytes(body)
    known = [{k: r[k] for k in ("name", "page", "package") if k in r} for r in records]
    (shelf / "known.json").write_text(json.dumps(known, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    now = {"format": SHELF_FORMAT, "made": made, "apps": len(records), "hash": digest, "bytes": len(body),
           "steps": [{k: v for k, v in step.items() if k != "_body"} for step in steps]}
    (shelf / "now.json").write_text(json.dumps(now, separators=(",", ":")), encoding="utf-8")
    return now


def check_origins(sources: dict) -> list[str]:
    """Apps with text or an icon and no record of where it was read."""
    return [a["id"] for a in sources.get("apps", [])
            if (a.get("summary") and not (a.get("from") or {}).get("summary"))
            or (a.get("icon") and not (a.get("from") or {}).get("icon"))]


def write_plane(out: Path, apps: list[dict], extras: dict, sources: dict, failures: list[str], live: dict | None = None) -> dict:
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    generated_at = datetime.now(timezone.utc).replace(microsecond=0).isoformat()
    records = [to_record(a, extras["files"].get(a["id"], [])) for a in apps]
    records = keep_unreachable(records, live, {a["id"] for a in sources.get("apps", [])}, failures)
    now = write_shelf(out, records, live, generated_at)

    patches = {}
    for track in sources.get("patch_tracking") or []:
        kind = (track.get("kind") or "github").lower()
        repo = track.get("repo") or ""
        try:
            data_fetcher = extras.get("_fetcher")
            tag = ""
            if kind == "github" and data_fetcher:
                release = data_fetcher.json(
                    f"https://api.github.com/repos/{repo}/releases/latest",
                    f"github-{repo}",
                )
                tag = release.get("tag_name") or ""
            patches[track.get("name") or repo] = {"repo": repo, "tag": tag}
        except Exception as exc:  # noqa: BLE001
            patches[track.get("name") or repo] = {"repo": repo, "tag": "", "error": str(exc)}

    manifest = {
        "catalog": sources.get("catalog", {}),
        "generated_at": generated_at,
        "apps": len(records),
        "schema": SCHEMA,
        "mirrors": ["cdn.jsdelivr.net", "raw.githubusercontent.com"],
        "patches": patches,
        "failures": failures,
    }
    (out / "catalog-manifest.json").write_text(json.dumps(manifest, indent=2))
    return now


# ---------------------------------------------------------------------------
# Self-test / CLI
# ---------------------------------------------------------------------------

def rounded(stars: int) -> int:
    """Two leading digits, so the catalog does not change every day for a few stars."""
    step = 10 ** max(0, len(str(stars)) - 2)
    return stars // step * step


def add_stars(apps: list[dict], stars: dict[str, int]) -> None:
    """GitHub stars of every project. A rebuilt app's repository belongs to the builder, so it gets none."""
    for app in apps:
        own = app["_kind"] == "github" and app["repo"].lower() != nullforge.REPO and "Non-Root" not in app["repo"]
        app["_stars"] = rounded(stars.get(app["repo"].lower(), 0)) if own else 0


def merge_approved(sources: dict, approved: list[dict]) -> int:
    """Add apps accepted on the owner dashboard. An entry already in sources.json wins."""
    apps = sources.setdefault("apps", [])

    def keys(app: dict) -> set[str]:
        source = app.get("source") or {}
        where = (source.get("repo") or source.get("package") or "").lower()
        return {app.get("id", ""), app.get("was") or app.get("id", ""), f"{source.get('kind', 'github')}:{where}"}

    taken = set().union(*(keys(app) for app in apps)) if apps else set()
    added = 0
    for app in approved:
        if keys(app) & taken:
            continue
        # The dashboard does not always know the package, and without it the store cannot see the app is installed.
        app["package"] = app.get("package") or sources.get("packages", {}).get(app["id"], "")
        apps.append(app)
        taken |= keys(app)
        added += 1
    return added


def fetch_approved(api_url: str) -> list[dict]:
    # A failure stops the build, so accepted apps never drop out of the published catalog.
    request = urllib.request.Request(api_url.rstrip("/") + "/catalog/approved", headers={"User-Agent": "handset-catalog-bot"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.loads(response.read())["apps"]


def self_test() -> int:
    merged = {"apps": [{"id": "a", "source": {"kind": "github", "repo": "Own/A"}}]}
    extra = [
        {"id": "a2", "source": {"kind": "github", "repo": "own/a"}},
        {"id": "b", "source": {"kind": "github", "repo": "own/b"}},
    ]
    assert merge_approved(merged, extra) == 1 and [app["id"] for app in merged["apps"]] == ["a", "b"]
    assert normalize_version("morphe-apps-v2026.12.19", "youtube-morphe-v21.23.492-arm64-v8a-2026.12.15.apk") == "21.23.492"
    assert normalize_version("photos-v1.3.72", "ente-photos-v1.3.72.apk") == "1.3.72"
    assert normalize_version("com.akylas.documentscanner/android/github/2.00.3/169", "app-arm64-v8a-release.apk") == "2.00.3"
    assert normalize_version("THUNDERBIRD_26_1", "thunderbird-26.1.apk") == "26.1"
    assert normalize_version("r20261217", "Keyguard-Mobile-3.15.0.apk") == "3.15.0"
    assert normalize_version("v.1.8.3", "app-release.apk") == "1.8.3"
    assert normalize_version("master", "SummaryYou-foss-2.0.1.2026040412.apk") == "2.0.1"
    assert normalize_version("v2.1.0-beta", "app.apk") == "2.1.0-beta"
    assert normalize_version("all", "discord-reseam.apk", "2026-12-25") == "2026-12-25"
    assert normalize_version("all", "instagram-arm64-v8a-reseam.apk", "2026-12-25") == "2026-12-25"
    assert normalize_version("260820", "tiktok-kveld9-v48.3.3-arm64-v8a.apk") == "48.3.3"
    picked_music = pick_asset(
        [
            {"name": "amazon_music-morphe-v26.36.1-universal-2026.12.15.apk", "size": 1, "url": "u1"},
            {"name": "music-morphe-v9.35.54-arm64-v8a-2026.12.15.apk", "size": 1, "url": "u2"},
        ],
        "music-morphe",
    )
    assert picked_music and picked_music["name"].startswith("music-morphe"), picked_music
    tiktok_lite_assets = [
        {"name": "tiktok_lite-morphe-v47.8.2-arm64-v8a-2026.12.15.apk", "size": 1, "url": "u1"},
    ]
    assert pick_asset(tiktok_lite_assets, "tiktok-") is None
    assert pick_asset(tiktok_lite_assets, "tiktok_lite-") is not None
    versions = [
        {"name": "youtube-universal-morphe-v21.30.216.apk", "size": 1, "url": "old"},
        {"name": "youtube-universal-morphe-v21.35.448.apk", "size": 1, "url": "new"},
        {"name": "youtube-x86-morphe-v22.0.1.apk", "size": 1, "url": "x86"},
    ]
    assert pick_asset(versions, "youtube-")["url"] == "new"
    assert pick_asset(list(reversed(versions)), "youtube-")["url"] == "new"
    for special, plain in (("GymMane-WearOS.apk", "GymMane-arm64-v8a.apk"), ("OctoGram-Wear_universal.apk", "OctoGram_universal.apk"),
                           ("Dhizuku_v2.14.0-testkey.apk", "Dhizuku_v2.14.0.apk"), ("xcertplay-automotive-1.4.2.apk", "xcertplay-mobile-1.4.2.apk"),
                           ("LocalSend-1.19.1-android-google-play.apk", "LocalSend-1.19.1-android-arm64v8.apk"),
                           ("LocalSend-1.19.1-android-x64.apk", "LocalSend-1.19.1-android-arm64v8.apk"),
                           ("StudyOnTV-Android-TV-v0.7.9.apk", "StudyOnTV-Mobile-v0.7.9.apk")):
        assert pick_asset([{"name": special}, {"name": plain}], "")["name"] == plain, plain
        assert pick_asset([{"name": special}], "")["name"] == special
    nullforge_self_test()
    one = {"id": "b", "name": "B é \u2028 \"x\"", "version": "1", "size": "3 MB"}
    old_shelf = [one, {"id": "a", "name": "A"}]
    new_shelf = [{"id": "c", "name": "C"}, {"id": "b", "name": one["name"], "version": "2"}]
    step = shelf_step(old_shelf, new_shelf)
    assert step == {"gone": ["a"], "set": {"c": new_shelf[0], "b": {"version": "2", "size": None}}}, step
    assert shelf_text(shelf_apply(old_shelf, step)) == shelf_text(new_shelf) == shelf_text(new_shelf[::-1])
    with tempfile.TemporaryDirectory() as folder:
        first = write_shelf(Path(folder) / "1", old_shelf, None, "t1")
        live = {"now": first, "records": old_shelf, "steps": []}
        second = write_shelf(Path(folder) / "2", new_shelf, live, "t2")
        same = write_shelf(Path(folder) / "3", old_shelf, live, "t3")
    assert first["steps"] == same["steps"] == [] and second["steps"][0]["from"] == first["hash"]
    assert keep_unreachable([], live, {"a"}, ["a: The read operation timed out"]) == [old_shelf[1]]
    assert keep_unreachable([], live, {"a"}, ["a: HTTP Error 403: rate limit exceeded"]) == [old_shelf[1]]
    assert keep_unreachable([], live, {"a"}, ["a: HTTP Error 404: Not Found"]) == []
    together_self_test()
    assert [rounded(n) for n in (7, 99, 1234, 98765)] == [7, 99, 1200, 98000]
    several = {"downloadUrl": "https://h/r/t/a-arm64.apk", "fileMatch": ""}
    assert release_files(several, [{"name": "a-arm64.apk", "size": 5, "url": "https://h/r/t/a-arm64.apk"},
                                   {"name": "a b.apk", "size": 6, "url": "https://h/r/t/a%20b.apk"}]) == [
        {"name": "a-arm64.apk", "bytes": 5}, {"name": "a b.apk", "bytes": 6, "url": "https://h/r/t/a%20b.apk"}]
    assert pick_asset([{"name": "g-linux-aarch64-musl.apk", "url": "l"}, {"name": "g-android-aarch64.apk", "url": "a"},
                       {"name": "s_openwrt_x86_64.apk", "url": "o"}], "")["url"] == "a"
    print("self-test ok")
    return 0


def together_self_test() -> None:
    asked = []

    def ask(query: str) -> dict:
        names = re.findall(r'(r\d+):repository\(owner:"o",name:"(\w+)"', query)
        asked.append(len(names))
        if len(names) > 50:
            raise TimeoutError("too slow")
        files = lambda n: {"totalCount": n, "nodes": [{"name": name, "size": 5, "downloadUrl": "u", "updatedAt": "2026-12-28T07:00:00Z"}
                                                          for name in ("B.apk", "a.apk")]}
        release = lambda name: None if name == "none" else {"tagName": "v1", "releaseAssets": files(101 if name == "many" else 1)}
        return {key: None if name == "gone" else {"stargazerCount": 7, "latestRelease": release(name)} for key, name in names}

    resolver = Resolver(Fetcher("t", None, 0))
    resolver.ask_together([f"o/p{i}" for i in range(77)] + ["o/P1", "o/none", "o/many", "o/gone"], ask)
    assert asked == [80, 40, 40], asked
    assert resolver.releases("github", "O/P1") == ("v1", [{"name": name, "size": 5, "url": "u", "date": "2026-12-28"}
                                                       for name in ("a.apk", "B.apk")])
    assert not {("github", f"o/{name}") for name in ("none", "many", "gone")} & set(resolver._memo)
    assert resolver.stars["o/many"] == 7 and resolver.stars["o/gone"] == 0


def nullforge_self_test() -> None:
    def build(tag: str, release: str, patches: int, source_ref: int = 0) -> dict:
        return {"releaseType": release, "publishedAt": tag, "patchSourceRef": source_ref, "patchSetRef": patches,
                "assets": [{"name": f"app-x-v{tag}-all.apk", "arch": "all", "browser_download_url": tag}]}

    def app(key: str, brand: str, builds: list) -> dict:
        return {"appKey": key, "appName": key, "brands": [{"brandKey": brand, "builds": builds}]}

    index = {
        "patchSourceSets": [["someone/patches.mpp"], ["someone/app-release.apk"]],
        "patchSets": [["Hide ads", "Remove premium upsell"], ["Unlock premium"], []],
        "apps": [
            app("clean", "x", [build("1", "stable", 0), build("2", "beta", 0)]),
            app("unlock", "x", [build("1", "stable", 1)]),
            app("betaonly", "x", [build("2", "beta", 0)]),
            app("nonmpp", "x", [build("1", "stable", 2, source_ref=1)]),
            app("official", nullforge.OFFICIAL, [build("1", "stable", 1)]),
            app("netflix", "x", [build("1", "stable", 0)]),
        ],
    }
    row = 'id:"app.reseam.patches.%s.a",name:"%s",hidden:false,description:"Says \\"hi\\".",enabled_by_default:%s,'
    page = row % ("x", "Hide sponsored posts", "true") + row % ("x", "Hide ads", "false")
    assert nullforge.reseam_patches(page) == {"twitter": ["Hide sponsored posts"]}
    assert nullforge.blocks(["Hide sponsored posts"]) == {"ads": ["Hide sponsored posts"]}
    assert nullforge.blocks(["Hide ads", "Block ad telemetry", "In-house ad only", "Add button", "GmsCore support", "Unlock Premium",
                             "Swipe to change track", "Zoom", "Black theme", "Downloads"]) == {
        "ads": ["Hide ads"], "trackers": ["Block ad telemetry"], "extras": ["Downloads", "Black theme", "Add button"], "more": 2,
    }
    picked = {key: found["url"] for key, _, _, found in nullforge.pick(index)}
    assert picked == {"clean": "1", "unlock": "1", "betaonly": "2", "official": "1"}, picked
    two = {**index, "apps": [{"appKey": "a", "appName": "A", "brands": [
        {"brandKey": "big", "brandName": "Big", "totalDownloads": 9, "builds": [build("1", "stable", 0)]},
        {"brandKey": "small", "totalDownloads": 1, "builds": [build("2", "stable", 0)]}]}]}
    assert [p[2] for p in nullforge.pick(two)] == ["big"]
    assert [p[2] for p in nullforge.pick(two, {"a": "small"})] == ["small"], "the maker people already have stays"
    assert [(c["key"], c["by"], c["apk"]) for c in nullforge.choices(two, "a", "small")] == [("small", "small", "2"), ("big", "Big", "1")]
    assert nullforge.choices(index, "clean", "x") == []
    assert [nullforge.needs(b, p) for b, p in (("kasimeka", ["GmsCore support"]), ("morphe", ["MicroG support"]), ("x", ["Hide ads"]))] == [
        "app.revanced.android.gms", "app.morphe.android.gms", ""]
    assert pick_asset([{"name": "microg-7.6.2-noicon.apk"}, {"name": "microg-7.6.2-icon-arm64-v8a.apk"}], "microg-7.6.2-icon")["name"] == "microg-7.6.2-icon-arm64-v8a.apk"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", default=str(ROOT / "dist"))
    parser.add_argument("--sources", default=str(PIPELINE / "sources.json"))
    parser.add_argument("--token", default=os.environ.get("GITHUB_TOKEN", ""))
    parser.add_argument("--only", default="", help="comma separated app ids")
    parser.add_argument("--cache-dir", default=str(PIPELINE / ".cache"))
    parser.add_argument("--cache-ttl", type=int, default=6 * 3600)
    parser.add_argument("--min-apps", type=int, default=3)
    parser.add_argument("--live", default=os.environ.get("HANDSET_LIVE_DATA", LIVE_DATA), help="published data to build the next step on")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()

    if args.self_test:
        return self_test()

    sources_path = Path(args.sources)
    if not sources_path.exists():
        print(f"missing {sources_path}; run discover.py first", file=sys.stderr)
        return 2
    sources = json.loads(sources_path.read_text())
    unknown = check_origins(sources)
    if unknown:
        print(f"no recorded origin, refusing to publish: {', '.join(unknown)}", file=sys.stderr)
        return 4
    api_url = os.environ.get("HANDSET_API_URL", "")
    if api_url:
        print(f"added {merge_approved(sources, fetch_approved(api_url))} apps from the dashboard")

    if args.only:
        keep = {item.strip() for item in args.only.split(",") if item.strip()}
        sources["apps"] = [a for a in sources["apps"] if a["id"] in keep]

    fetcher = Fetcher(args.token or None, Path(args.cache_dir), args.cache_ttl)
    resolver = Resolver(fetcher)
    apps, extras, failures = build(sources, fetcher, resolver)
    extras["_fetcher"] = fetcher
    add_stars(apps, resolver.stars)

    if len(apps) < args.min_apps:
        print(f"only {len(apps)} apps resolved (min {args.min_apps}); refusing to publish", file=sys.stderr)
        for failure in failures:
            print("  " + failure, file=sys.stderr)
        return 3

    now = write_plane(Path(args.out), apps, extras, sources, failures + fetcher.warnings, fetch_live(args.live) if args.live else None)
    api = os.environ.get("HANDSET_API_URL", "").rstrip("/")
    if api:
        try:
            votes = fetcher.json(f"{api}/votes", "votes")
            (Path(args.out) / "votes.json").write_text(json.dumps(votes, separators=(",", ":")))
        except Exception as exc:  # noqa: BLE001 - the catalog is still usable without votes
            print(f"votes skipped: {exc}", file=sys.stderr)
    print(f"wrote {now['apps']} apps, {now['bytes'] // 1024} KB, {len(now['steps'])} steps to {args.out}")
    if failures:
        print(f"{len(failures)} app(s) failed:", file=sys.stderr)
        for failure in failures:
            print("  " + failure, file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
