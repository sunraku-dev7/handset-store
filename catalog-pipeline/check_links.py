#!/usr/bin/env python3
"""Lists download and logo links in a built catalog that no longer work.

Usage: check_links.py dist/apps.json
Exits 1 when a link is gone, so the scheduled run shows as failed.
"""
import json
import os
import sys
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor

# Only answers that say the file is not there. Timeouts and rate limits come and go.
GONE = {404, 410, 451}


def status(url):
    try:
        request = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0", "Range": "bytes=0-0"})
        with urllib.request.urlopen(request, timeout=25) as reply:
            return reply.status
    except urllib.error.HTTPError as error:
        return error.code
    except (OSError, ValueError):
        return 0


def dead_links(apps, check=status):
    links = [(app["id"], field, app[field]) for app in apps for field in ("downloadUrl", "icon")
             if str(app.get(field, "")).startswith("http")]
    urls = sorted({url for _, _, url in links})
    with ThreadPoolExecutor(12) as pool:
        codes = dict(zip(urls, pool.map(check, urls)))
    return [(app_id, field, codes[url], url) for app_id, field, url in links if codes[url] in GONE]


def self_test():
    apps = [{"id": "a", "downloadUrl": "https://x/gone", "icon": "https://x/slow"}, {"id": "b", "downloadUrl": "#"}]
    codes = {"https://x/gone": 404, "https://x/slow": 0}
    assert dead_links(apps, codes.get) == [("a", "downloadUrl", 404, "https://x/gone")]
    print("ok")


def main():
    if sys.argv[1:] == ["--self-test"]:
        self_test()
        return 0
    with open(sys.argv[1], encoding="utf-8") as file:
        dead = dead_links(json.load(file))
    lines = [f"{app_id}: {field} {code} {url}" for app_id, field, code, url in dead]
    report = "\n".join([f"{len(dead)} dead links", *lines])
    print(report)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as file:
            file.write("```\n" + report + "\n```\n")
    return 1 if dead else 0


if __name__ == "__main__":
    raise SystemExit(main())
