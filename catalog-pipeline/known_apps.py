"""Writes assets/known_apps.txt: every app on F-Droid and IzzyOnDroid, with its newest version and who signed it.

The app matches installed apps against this list on the phone, so no list of anyone's apps is ever sent away.
One line for each app and place, tab separated: package, f or z, version, signers, project on GitHub.

    python3 known_apps.py <folder with f-droid.json and izzyondroid.json, fetched when missing>
"""
import re
import sys
from pathlib import Path

import discover

OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/known_apps.txt"
# Enough of a SHA-256 to tell keys apart here. Android compares the whole key before any update.
SIGNER = 12
GITHUB = re.compile(r"https?://github\.com/([A-Za-z0-9][\w.-]*/[\w.-]+?)(?:\.git)?/?$")


def line_of(package: str, place: str, app: dict) -> str | None:
    versions = [v for v in app["versions"].values() if not v.get("releaseChannels") and v["file"]["name"].endswith(".apk")]
    if not versions:
        return None
    newest = max(versions, key=lambda v: v["manifest"]["versionCode"])["manifest"]
    signers = sorted({key[:SIGNER] for v in versions if v["manifest"].get("versionName") == newest.get("versionName")
                      for key in (v["manifest"].get("signer") or {}).get("sha256", [])})
    version = re.sub(r"\s+", " ", newest.get("versionName", "")).strip()
    project = GITHUB.match(app["metadata"].get("sourceCode") or "")
    if not signers or not version:
        return None
    return "\t".join((package, place, version, ",".join(signers), project[1] if project else ""))


def lines(indexes: dict[str, dict]) -> list[str]:
    return sorted(filter(None, (line_of(p, place, app) for place, index in indexes.items() for p, app in index.items())))


def self_test() -> None:
    def release(code: int, name: str, key: str, **more) -> dict:
        return {"file": {"name": "/a.apk"}, "manifest": {"versionCode": code, "versionName": name, "signer": {"sha256": [key * 64]}}, **more}

    app = {"metadata": {"sourceCode": "https://github.com/a/b.git"}, "versions": {
        "1": release(1, "1.0", "a"), "2": release(2, "2.0", "b"), "3": release(3, "3.0-beta", "c", releaseChannels=["Beta"])}}
    assert lines({"f": {"x.y": app}, "z": {"x.z": {"metadata": {}, "versions": {}}}}) == [f"x.y\tf\t2.0\t{'b' * SIGNER}\ta/b"]
    print("self-test ok")


if __name__ == "__main__":
    self_test()
    if len(sys.argv) > 1:
        cache = Path(sys.argv[1])
        found = lines({"f": discover.index("f-droid", cache), "z": discover.index("izzyondroid", cache)})
        assert len(found) > 4000, f"only {len(found)} apps, so an index is incomplete"
        OUT.write_text("\n".join(found) + "\n", encoding="utf-8")
        print(len(found), "apps")
