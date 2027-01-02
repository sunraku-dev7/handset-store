"""Writes assets/platforms.json: which apps also work on a TV, and which have a version for a computer.

TV: the app's own manifest puts it on the TV home screen (LEANBACK_LAUNCHER), or its releases have a TV file beside the phone one.
Computer: the newest release has files for Windows, Mac or Linux.
Files alone can mislead, such as a helper program for the computer, so apps in NOT_PC and NOT_TV stay out.

    python3 platforms.py <folder for answers, so a stopped run goes on where it was>
    python3 platforms.py --self-test
"""
import json
import re
import subprocess
import sys
import threading
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ASSETS = Path(__file__).resolve().parent.parent / "app/src/main/assets"
OUT = ASSETS / "platforms.json"
NOT_APP = re.compile(r"(^|/)(androidTest|test|samples?|examples?|demo|build|node_modules|third_party)/", re.I)
# Checked by hand.
NOT_PC = {
    # Helper programs, servers and tools for makers. The app itself has no computer version.
    "androidaps", "arman-vpn-client", "droidspaces-oss", "gproxy", "gymmane", "homedroid", "kernelsu", "mousedroid", "sherpa-ncnn", "slint-viewer", "termux-x11",
    # Patching is off unless someone turns it on in Settings.
    "reseam-manager",
}
NOT_TV = {"reseam-manager"}
TV_PART = re.compile(r"(?<![a-z])(android)?tv(?![a-z])|leanback|television", re.I)


def systems(names: list[str]) -> list[str]:
    """Computer systems a release has files for."""
    files = "|".join(names).lower()
    found = []
    if re.search(r"\.(exe|msi|msix)\b|(windows|[-_.]win(32|64)?(?=[-_.]))[^|]*\.zip", files):
        found.append("windows")
    if re.search(r"\.dmg\b|(mac|darwin)[^|]*\.(zip|tar\.gz|pkg)", files):
        found.append("mac")
    # A lone Linux archive is mostly a server or a kernel, so it counts only next to another system.
    if re.search(r"\.(appimage|deb|rpm|flatpak)\b", files) or (found and re.search(r"linux[^|]*\.(tar\.\w+|zip)", files)):
        found.append("linux")
    return found


def tv_file(names: list[str]) -> bool:
    """A TV file beside the one for phones. An app with TV in its name has it in every file."""
    found = {bool(re.search(r"(?<![a-z])(android)?tv(?![a-z])", n, re.I)) for n in names if n.lower().endswith(".apk")}
    return found == {True, False}


def on_tv(manifest: str) -> bool:
    return "LEANBACK_LAUNCHER" in re.sub(r"<!--.*?-->", "", manifest, flags=re.S)


def tv_marker(manifests: dict[str, str]) -> bool:
    """One only in a TV part beside the phone app does not count: that is an app of its own, and may never have come out."""
    found = {path: text for path, text in manifests.items() if text}
    marked = [path for path, text in found.items() if on_tv(text)]
    return any(not TV_PART.search(path) for path in marked) or (bool(marked) and all(TV_PART.search(path) for path in found))


def get(url: str, token: str = "") -> str:
    headers = {"User-Agent": "handset-catalog"} | ({"Authorization": f"Bearer {token}"} if token else {})
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=8) as reply:
            return reply.read().decode("utf8", "ignore")
    except OSError:
        return ""


def look(app: dict, token: str) -> dict:
    slug = app["slug"]
    tree = get(f"https://api.github.com/repos/{slug}/git/trees/HEAD?recursive=1", token)
    paths = [f["path"] for f in json.loads(tree).get("tree", [])] if tree else []
    manifests = [p for p in paths if p.endswith("AndroidManifest.xml") and not NOT_APP.search(p)]
    manifests.sort(key=lambda p: ("src/main" not in p, len(p)))
    tv = tv_marker({p: get(f"https://raw.githubusercontent.com/{slug}/HEAD/{urllib.parse.quote(p)}") for p in manifests[:5]})
    newest = json.loads(get(f"https://api.github.com/repos/{slug}/releases?per_page=15", token) or "[]")
    tv = tv or tv_file([a["name"] for r in newest for a in r["assets"]])
    release = get(f"https://api.github.com/repos/{slug}/releases/latest", token)
    files = [a["name"] for a in json.loads(release).get("assets", [])] if release else []
    return {"id": app["id"], "name": app["name"], "tv": tv, "files": files}


def write(answers: list[dict], ids: set[str]) -> None:
    answers = [a for a in answers if a["id"] in ids]
    tv = sorted(a["id"] for a in answers if a["tv"] and a["id"] not in NOT_TV)
    pc = {a["id"]: systems(a["files"]) for a in sorted(answers, key=lambda a: a["id"]) if a["id"] not in NOT_PC}
    pc = {app: found for app, found in pc.items() if found}
    OUT.write_text(json.dumps({"tv": tv, "pc": pc}, separators=(",", ":")) + "\n")
    print(f"{len(answers)} looked at, {len(tv)} for TV, {len(pc)} for computers")


def self_test() -> None:
    assert systems(["App.apk", "App-Setup.exe", "app-linux-x64.tar.gz"]) == ["windows", "linux"]
    assert systems(["app.apk", "kernel-linux-arm64.tar.gz"]) == []
    assert systems(["App.dmg", "App.AppImage"]) == ["mac", "linux"]
    assert systems(["Linux-App.tar.gz", "Windows-App.zip"]) == ["windows", "linux"]
    assert systems(["tool-v1-win.zip", "tool-darwin.zip"]) == ["windows", "mac"]
    assert tv_file(["App-Android.apk", "App-TV.apk"]) and not tv_file(["my-tv-remote.apk"]) and not tv_file(["cleanmytv.apk", "app.apk"])
    assert on_tv('<category android:name="android.intent.category.LEANBACK_LAUNCHER"/>')
    assert not on_tv("<!-- LEANBACK_LAUNCHER -->")
    assert tv_marker({"app/src/main": "LEANBACK_LAUNCHER"}) and tv_marker({"tv/src/main": "LEANBACK_LAUNCHER"})
    assert not tv_marker({"app/src/main": "<manifest/>", "tv/src/main": "LEANBACK_LAUNCHER"})
    print("self-test ok")


def main() -> None:
    if "--self-test" in sys.argv:
        return self_test()
    folder = Path(sys.argv[1])
    folder.mkdir(parents=True, exist_ok=True)
    saved = folder / "platforms.jsonl"
    known = [json.loads(line) for line in saved.read_text().splitlines()] if saved.exists() else []
    done = {a["id"] for a in known}
    apps = []
    catalog = json.loads((ASSETS / "catalog.json").read_text())
    for app in catalog:
        slug = re.sub(r"^https?://github\.com/", "", app.get("repo") or "").strip("/")
        # A patched build has the computer files of the patches, not of the app.
        if re.fullmatch(r"[\w.-]+/[\w.-]+", slug) and not app["id"].endswith(("-morphe", "-reseam")) and app["id"] not in done:
            apps.append({"id": app["id"], "name": app["name"], "slug": slug})
    token = subprocess.run(["gh", "auth", "token"], capture_output=True, text=True).stdout.strip()
    lock = threading.Lock()

    def keep(app: dict) -> None:
        answer = look(app, token)
        with lock, saved.open("a") as out:
            out.write(json.dumps(answer) + "\n")
            known.append(answer)

    with ThreadPoolExecutor(16) as pool:
        list(pool.map(keep, apps))
    write(known, {app["id"] for app in catalog})


if __name__ == "__main__":
    main()
