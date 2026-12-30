"""Builds originals.json: what the apps our catalog replaces say about themselves on their public Play Store page.

    python3 catalog-pipeline/originals.py            # everything
    python3 catalog-pipeline/originals.py --missing  # only apps that have no entry yet

Reads one public page per app and country, never signed in, and only addresses that Play's robots.txt allows.
An app without a page in one country keeps the other country's facts. An app that cannot be read keeps its old entry.
"""
import concurrent.futures
import gzip
import html
import json
import pathlib
import re
import sys
import time
import urllib.error
import urllib.request

ASSETS = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets"
OUT = ASSETS / "originals.json"
COUNTRIES = {"INR": "IN", "USD": "US"}
SHARES = "This app may share these data types with third parties"


def first(pattern: str, text: str) -> str:
    found = re.search(pattern, text)
    return html.unescape(found[1]).strip() if found else ""


def parse(page: str) -> dict | None:
    """The same reading as PlayPage.kt."""
    name = first(r'<meta property="og:title" content="([^"]+?) - Apps on Google Play"', page)
    if not name:
        return None
    # Play writes a price range on pages of apps that sell nothing too, so the label decides.
    sells = first(r'"([^"<>]{2,60}) per item"', page) if ">In-app purchases<" in page else ""
    return {
        "name": name,
        "genre": first(r'"applicationCategory":"([A-Z_]+)"', page),
        "sells": sells.replace(".00", ""),
        "ads": ">Contains ads<" in page,
        "shares": SHARES in page,
    }


def read(package: str, country: str) -> dict | None:
    address = f"https://play.google.com/store/apps/details?id={package}&hl=en&gl={country}"
    request = urllib.request.Request(address, headers={"User-Agent": "handset-catalog-bot", "Accept-Encoding": "gzip"})
    for wait in (2, 10, 0):
        try:
            with urllib.request.urlopen(request, timeout=30) as reply:
                body = reply.read()
                if reply.headers.get("Content-Encoding") == "gzip":
                    body = gzip.decompress(body)
                return parse(body.decode("utf-8", "replace"))
        except urllib.error.HTTPError as error:
            if error.code == 404:
                return None
            if not wait:
                raise
        except OSError:
            if not wait:
                raise
        time.sleep(wait)


def wanted() -> dict[str, str]:
    """Every app something in the catalog replaces, with the name people use for it when we know one."""
    names = {}
    for app in json.loads((ASSETS / "catalog.json").read_text()):
        if app["id"].endswith(("-morphe", "-reseam")) and not app["package"].startswith(("app.morphe.", "app.reseam.")):
            names[app["package"]] = ""
    for app in json.loads((ASSETS / "handset_overlay.json").read_text()):
        names.update({package: "" for package in app.get("replaces", [])})
    for job in json.loads((ASSETS / "jobs.json").read_text()):
        names.update(job["known"])
    return names


def build(package: str, name: str, old: dict | None) -> tuple[dict | None, bool]:
    pages = {}
    try:
        for currency, country in COUNTRIES.items():
            pages[currency] = read(package, country)
    except OSError:
        return old, False
    facts = next((page for page in pages.values() if page), None)
    if not facts:
        return ({"name": name} if name else None), True
    entry = {"name": name or re.split(r"\s+[-–—|]\s+|:\s|\s*\(", facts["name"])[0].strip(), "genre": facts["genre"]}
    sells = {currency: page["sells"] for currency, page in pages.items() if page and page["sells"]}
    if sells:
        entry["sells"] = sells
    for key in ("ads", "shares"):
        if any(page and page[key] for page in pages.values()):
            entry[key] = True
    return entry, True


def main() -> None:
    old = json.loads(OUT.read_text()) if OUT.exists() else {}
    names = wanted()
    todo = [p for p in names if "--missing" not in sys.argv or p not in old]
    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        built = dict(zip(todo, pool.map(lambda p: build(p, names[p], old.get(p)), todo)))
    entries = {p: built[p][0] if p in built else old.get(p) for p in names}
    entries = {p: e for p, e in sorted(entries.items()) if e}
    OUT.write_text(json.dumps(entries, ensure_ascii=False, indent=1) + "\n")
    print(len(entries), "apps,", sum("genre" in e for e in entries.values()), "with a Play page")
    print("No page:", " ".join(sorted(p for p in names if "genre" not in entries.get(p, {}))))
    print("Could not be read:", " ".join(p for p, (_, ok) in built.items() if not ok))


def self_test() -> None:
    page = '<meta property="og:title" content="A &amp; B: Run - Apps on Google Play">"applicationCategory":"TOOLS" "₹5.00 - ₹9.50 per item"'
    assert parse(page) == {"name": "A & B: Run", "genre": "TOOLS", "sells": "", "ads": False, "shares": False}
    full = parse(page + "<span>In-app purchases</span><span>Contains ads</span>" + SHARES)
    assert (full["sells"], full["ads"], full["shares"]) == ("₹5 - ₹9.50", True, True)
    assert parse("<html>") is None


if __name__ == "__main__":
    self_test()
    main()
