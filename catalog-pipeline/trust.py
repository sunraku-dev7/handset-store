"""Writes assets/trust.txt: who signed each build in the catalog, and what F-Droid says about its app.

One line for each build, tab separated: app id, patch maker or nothing, start of the signer's SHA-256, marks.
Marks: v when F-Droid or IzzyOnDroid recorded the same signer, a when F-Droid found no ads, t when it found no trackers,
b when the patches block ads, c when they block tracking.
The app tells from the signer which build can update the copy on the phone. Android still compares the whole key.

    python3 trust.py <folder with f-droid.json and izzyondroid.json, fetched when missing>
"""
import hashlib
import json
import struct
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import discover

ASSETS = Path(__file__).resolve().parent.parent / "app/src/main/assets"
OUT = ASSETS / "trust.txt"
SIGNER = 12
TAIL = 64 * 1024 + 22
SCHEMES = {0x7109871A, 0xF05368C0, 0x1B93AD61}


def part(url: str, first: int, last: int) -> tuple[bytes, int, str]:
    request = urllib.request.Request(url, headers={"Range": f"bytes={first}-{last}", "User-Agent": "handset-catalog"})
    with urllib.request.urlopen(request, timeout=2) as reply:
        if reply.status != 206:
            raise ValueError("no ranges")
        return reply.read(), int(reply.headers["Content-Range"].split("/")[1]), reply.geturl()


def sized(data: bytes, at: int = 0) -> bytes:
    length, = struct.unpack_from("<I", data, at)
    return data[at + 4:at + 4 + length]


def in_block(block: bytes) -> set[str]:
    found, at = set(), 0
    while at + 12 <= len(block):
        length, kind = struct.unpack_from("<QI", block, at)
        if kind in SCHEMES:
            signers, start = sized(block[at + 12:at + 8 + length]), 0
            while start < len(signers):
                signer = sized(signers, start)
                signed = sized(signer)
                certificate = sized(sized(signed, 4 + len(sized(signed))))
                found.add(hashlib.sha256(certificate).hexdigest())
                start += 4 + len(signer)
        at += 8 + length
    return found


def signers(url: str) -> set[str]:
    _, size, where = part(url, 0, 0)
    tail = part(where, max(0, size - TAIL), size - 1)[0]
    end = tail.rfind(b"PK\5\6")
    directory, = struct.unpack_from("<I", tail, end + 16)
    foot = part(where, directory - 24, directory - 1)[0]
    if foot[8:] != b"APK Sig Block 42":
        return set()
    return in_block(part(where, directory - struct.unpack("<Q", foot[:8])[0], directory - 25)[0])


def marks(package: str, keys: set[str], indexes: dict[str, dict]) -> str:
    recorded = {key for index in indexes.values() for version in index.get(package, {}).get("versions", {}).values()
                for key in (version["manifest"].get("signer") or {}).get("sha256", [])}
    out = "v" if keys & recorded else ""
    reviewed = indexes["f-droid"].get(package)
    if reviewed and reviewed["versions"]:
        newest = max(reviewed["versions"].values(), key=lambda v: v["manifest"]["versionCode"])
        faults = newest.get("antiFeatures") or {}
        out += ("" if "Ads" in faults else "a") + ("" if "Tracking" in faults else "t")
    return out


def self_test() -> None:
    def pack(*parts: bytes) -> bytes:
        return b"".join(struct.pack("<I", len(p)) + p for p in parts)

    block = pack(pack(pack(pack(b"sums", pack(b"certificate"), b""), b"", b"")))
    assert in_block(struct.pack("<QI", 4 + len(block), 0x7109871A) + block) == {hashlib.sha256(b"certificate").hexdigest()}
    indexes = {"f-droid": {"a.b": {"versions": {"1": {"manifest": {"versionCode": 1, "signer": {"sha256": ["k"]}}, "antiFeatures": {"Ads": {}}}}}}, "izzyondroid": {}}
    assert marks("a.b", {"k"}, indexes) == "vt" and marks("a.b", {"x"}, indexes) == "t" and marks("c.d", {"k"}, indexes) == ""
    print("self-test ok")


def main(cache: Path) -> None:
    indexes = {name: discover.index(name, cache) for name in ("f-droid", "izzyondroid")}
    known = dict(json.loads((cache / "signers.json").read_text())) if (cache / "signers.json").exists() else {}
    builds = [(app["id"], pick.get("key", ""), pick.get("package") or app.get("package", ""), pick["apk"])
              for app in json.loads((ASSETS / "catalog.json").read_text(encoding="utf-8")) for pick in app.get("choices") or [app]]

    def read(url: str) -> None:
        for _ in range(4):
            try:
                known[url] = sorted(signers(url))
                return
            except Exception:  # A dead link or a server without ranges leaves the build unknown.
                pass

    # Kept as it goes, so a run that was stopped carries on where it was.
    todo = [url for url in dict.fromkeys(url for *_, url in builds) if url not in known]
    with ThreadPoolExecutor(16) as pool:
        for at in range(0, len(todo), 100):
            list(pool.map(read, todo[at:at + 100]))
            (cache / "signers.json").write_text(json.dumps(known))
    blocks = json.loads((ASSETS / "blocks.json").read_text(encoding="utf-8"))
    usual = {}  # blocks.json was counted from the first build of an app.
    for app, maker, *_ in builds:
        usual.setdefault(app, maker)

    def patched(app: str, maker: str) -> str:
        does = blocks.get(app, {}) if usual[app] == maker else {}
        return ("b" if does.get("ads") else "") + ("c" if does.get("trackers") else "")

    lines = [f"{app}\t{maker}\t{','.join(key[:SIGNER] for key in known.get(url, []))}\t{marks(package, set(known.get(url, [])), indexes)}{patched(app, maker)}"
             for app, maker, package, url in builds]
    OUT.write_text("\n".join(sorted(lines)) + "\n", encoding="utf-8")
    print(f"{len(lines)} builds, {sum(1 for *_, url in builds if not known.get(url))} without a readable signer")


if __name__ == "__main__":
    self_test()
    if len(sys.argv) > 1:
        main(Path(sys.argv[1]))
