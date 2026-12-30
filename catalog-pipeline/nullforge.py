#!/usr/bin/env python3
"""Picks Morphe builds from NullForge's build index.

Run as a script to write assets/blocks.json: the ads and trackers each listed build removes, and what it adds.

A build is taken when its patches are Morphe patches, preferring stable non-variant builds
and falling back to beta or Android TV variants when needed. NullForge releases only hold
what changed that run, so the index is the one place that lists the latest build of every app.
"""
import gzip
import hashlib
import json
import re
import sys
import urllib.request
from pathlib import Path

REPO = "nullcpy/rvb"
INDEX_URL = "https://raw.githubusercontent.com/nullcpy/nullcpy.github.io/main/data.json"
OFFICIAL = "morphe"
# Every patch with its app and whether it is on by default. The Reseam builds use exactly the default ones.
RESEAM_URL = "https://reseam.app/patches/"
RESEAM_PATCH = re.compile(r'id:"app\.reseam\.patches\.(\w+)\.[^"]*",name:"([^"]*)",hidden:false,description:"(?:[^"\\]|\\.)*",enabled_by_default:true,')
# Paid streaming services, which the store does not list.
STREAMING = {"crunchyroll", "disney", "hbomax", "netflix", "peacock", "primevideo", "twitch"}
# Patch sources the store does not use, kept as SHA-256 of the lowercase owner.
SKIP_OWNERS = {"ee975724ef155ce37e2161af2628bf94aaeeff5cb0cd712e9e2586b641b837cb"}
# Read from patch names: a verb that takes something away, then what it takes.
ADS = re.compile(r"\b(hide|remove|block|disable|skip|mute|strip)\b.*\b(ads?|sponsored)\b|\bad[- ]?free\b|sponsorblock", re.I)
AD_DATA = re.compile(r"\bads? (telemetry|tracking|analytics)\b", re.I)
TRACKERS = re.compile(r"\b(remove|block|disable|strip)\b.*(track|telemetry|analytics|\bad_id\b)|telemetry elimination", re.I)
# What only makes a build run, and what unlocks a paid plan, which prices.json answers for.
PLUMBING = re.compile(r"gms|micro ?g\b|signature|sign-in|package|pairip|licen[cs]e|certificate|spoof|\bfix|manifest|update|protection|integrity"
                      r"|settings?$|debug|resources|premium|patron|\bpro\b|\bpaid\b|plus\b|unlock|full version|\bprime\b|upsell|subscription|rom support|\bvip\b|gold\b|settings entry|version code|tamper|arm64|\bgo$|enable full$|^restore ", re.I)
# What people look for in such a build, most wanted first.
WANTED = ("background p", "background audio", "background listening", "download", "sponsorblock", "dislike", "unlimited backup", "deleted", "ghost", "anonymous", "watermark",
          "offline", "reels", "shorts", "screenshot", "translat", "copy", "amoled", "black", "dark")


def wanted(patch):
    return next((n for n, word in enumerate(WANTED) if word in patch.lower()), len(WANTED))


ARCHES = ("all", "universal", "arm64", "arm64-v8a")


def build_for(index, app_key, brand):
    """The newest matching build of one app from one patch author, or None if there is none to take."""
    app = next((a for a in index["apps"] if a["appKey"] == app_key), None)
    found = next((b for b in (app or {}).get("brands", []) if b["brandKey"] == brand), None)
    if not found or app_key in STREAMING:
        return None
    candidates = [
        b for b in found["builds"]
        if b.get("releaseType") in ("stable", "beta")
        and (not b.get("variant") or b.get("variant") == "Android TV")
        and not b.get("subVariant")
    ]
    candidates.sort(
        key=lambda b: (b.get("releaseType") == "stable", not b.get("variant"), b.get("publishedAt", "")),
        reverse=True,
    )
    for build in candidates:
        apks = {a.get("arch"): a for a in build["assets"]
                if a["name"].endswith(".apk") and "-module-" not in a["name"]}
        asset = next((apks[arch] for arch in ARCHES if arch in apks), None)
        if not asset:
            continue
        sources = index["patchSourceSets"][int(build["patchSourceRef"])]
        owners = {hashlib.sha256(s.split("/")[0].lower().encode()).hexdigest() for s in sources}
        ref = asset.get("patchSetRef", build.get("patchSetRef"))
        patches = index["patchSets"][int(ref)] if ref is not None else []
        if not sources or not all(s.endswith(".mpp") for s in sources) or owners & SKIP_OWNERS:
            continue
        if brand != OFFICIAL and not patches:
            continue
        keyword = re.match(r"(.*?-v)\d", asset["name"])
        variant = build.get("variant")
        package = next(
            (v.get("packageName") for v in found.get("variants", [])
             if v.get("variant") == variant and not v.get("subVariant")),
            "",
        ) or next(
            (v.get("packageName") for v in found.get("variants", [])
             if not v.get("variant") and not v.get("subVariant")),
            "",
        )
        return {
            "url": asset["browser_download_url"],
            "name": asset["name"],
            "size": int(asset.get("size") or 0),
            "version": asset.get("version") or build.get("version") or "",
            "date": build["publishedAt"][:10],
            "keyword": keyword.group(1) if keyword else "",
            "package": package or "",
            "patches": patches,
            "needs": needs(brand, patches),
            "notes": next(iter(index["changelogSets"][int(build["changelogRef"])]), "")
            if build.get("changelogRef") is not None else "",
        }
    return None


def pick(index, usual=None):
    """One (app key, app name, patch author, build) per app: the author listed before, official, then most downloaded.

    A build by someone else will not install over the one people have, so the author only changes when theirs is gone.
    """
    usual = {**(usual or {}), **BETTER}
    for app in index["apps"]:
        brands = sorted(
            app["brands"],
            key=lambda b: (b["brandKey"] != usual.get(app["appKey"]), b["brandKey"] != OFFICIAL, -int(b.get("totalDownloads") or 0)),
        )
        for brand in brands:
            build = build_for(index, app["appKey"], brand["brandKey"])
            if build:
                yield app["appKey"], app["appName"], brand["brandKey"], build
                break


MICROG_PATCH = re.compile(r"gms ?core|micro ?g\b", re.I)
# MicroG-RE 8 changed its package from app.revanced.android.gms to app.morphe.android.gms and installs next to 7.
# These makers' patches look for the new one. The others still need 7, whatever else is installed.
MICROG_8_MAKERS = {"morphe", "hxreborn", "hushgram", "bearinmindcat"}


def needs(brand, patches):
    """The MicroG package a build signs in through, or "" when it uses none."""
    if not any(MICROG_PATCH.search(p) for p in patches):
        return ""
    return "app.morphe.android.gms" if brand in MICROG_8_MAKERS else "app.revanced.android.gms"


# Apps whose usual build is known not to open. Google Photos by akashsriram stops at a missing MicroG message.
BETTER = {"googlephotos": "kasimeka"}


def choices(index, app_key, default):
    """Every maker's current build of one app, the store's own pick first. Empty when there is only one."""
    app = next((a for a in index["apps"] if a["appKey"] == app_key), {"brands": []})
    found = []
    for brand in sorted(app["brands"], key=lambda b: (b["brandKey"] != default, -int(b.get("totalDownloads") or 0))):
        build = build_for(index, app_key, brand["brandKey"])
        if build:
            patches = list(dict.fromkeys(re.sub(r"\s*\(\d+\)$", "", p.strip()) for p in build["patches"]))
            found.append({"key": brand["brandKey"], "by": brand.get("brandName") or brand["brandKey"], "apk": build["url"],
                          "version": build["version"], "bytes": build["size"], "package": build["package"],
                          "needs": build["needs"], "patches": patches[:8], "more": max(0, len(patches) - 8)})
    return [{k: v for k, v in c.items() if v} for c in found] if len(found) > 1 else []


def blocks(patches):
    """What one build removes and adds, by patch name."""
    names = sorted({re.sub(r"\s*\([^)]*\)$|\s+-\s.*$", "", p.strip()) for p in patches})
    ads = [p for p in names if ADS.search(p) and not AD_DATA.search(p)]
    trackers = [p for p in names if TRACKERS.search(p) and "change track" not in p.lower()]
    extras = [p for p in names if p not in ads + trackers and not PLUMBING.search(p) and not re.search(r"\bads?\b", p, re.I)]
    extras.sort(key=wanted)
    found = {"ads": ads, "trackers": trackers, "extras": extras[:3], "more": len(extras[3:])}
    return {kind: hits for kind, hits in found.items() if hits}


def reseam_patches(page):
    """Names of the patches Reseam switches on by default, by app."""
    found = {}
    for app, name in RESEAM_PATCH.findall(page):
        found.setdefault({"x": "twitter"}.get(app, app), []).append(name)
    return found


def main():
    root = Path(__file__).resolve().parent
    if len(sys.argv) > 1:
        index = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
    else:
        with urllib.request.urlopen(INDEX_URL, timeout=60) as reply:
            index = json.load(reply)
    # Matched by download link, so each list describes the very file the store ships.
    patches = {}
    for app in index["apps"]:
        for brand in app["brands"]:
            for build in brand["builds"]:
                for asset in build["assets"]:
                    ref = asset.get("patchSetRef", build.get("patchSetRef"))
                    if ref is not None:
                        patches[asset["browser_download_url"]] = index["patchSets"][int(ref)]
    # Big and slow to arrive, so it is asked for compressed.
    ask = urllib.request.Request(RESEAM_URL, headers={"Accept-Encoding": "gzip", "User-Agent": "handset-catalog"})
    with urllib.request.urlopen(ask, timeout=90) as reply:
        page = reply.read()
        page = (gzip.decompress(page) if reply.headers.get("Content-Encoding") == "gzip" else page).decode("utf-8")
    reseam = reseam_patches(page)
    if not reseam:
        sys.exit("No patches found on " + RESEAM_URL)
    assets = root.parent / "app/src/main/assets"
    listed = {}
    for app in json.loads((assets / "catalog.json").read_text(encoding="utf-8")):
        names = patches.get(app.get("apk"), [])
        if app["id"].endswith("-reseam"):
            names = reseam.get(app["id"].removesuffix("-reseam").replace("-", ""), [])
        found = blocks(names)
        if found:
            listed[app["id"]] = found
    out = assets / "blocks.json"
    out.write_text(json.dumps(listed, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    print(f"{len(listed)} builds change something people notice")


if __name__ == "__main__":
    main()
