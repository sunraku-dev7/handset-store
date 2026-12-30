#!/usr/bin/env python3
"""How many requests the files for versions up to 2.0.3 still get, from jsDelivr's public download counts.

Phones are not tracked: these are totals per file. The background check of old versions reads versions/, one
request for each group of installed apps, so this counts requests and not people. Watch where it is heading.

    python3 catalog-pipeline/old_versions.py
"""
import json
import urllib.request

STATS = "https://data.jsdelivr.com/v1/stats/packages/gh/sunraku-dev7/{repo}@data/files?period=month&limit=100&page={page}"
OLD = ("/apps.json", "/index.json", "/catalog/", "/versions/", "/detail/", "/releases/")


def by_day(rows: list[dict]) -> dict[str, int]:
    days: dict[str, int] = {}
    for row in rows:
        if row["name"].startswith(OLD):
            for day, hits in row["hits"]["dates"].items():
                days[day] = days.get(day, 0) + hits
    return days


def main() -> None:
    assert by_day([{"name": "/apps.json", "hits": {"dates": {"d": 2}}}, {"name": "/shelf/now.json", "hits": {"dates": {"d": 9}}},
                   {"name": "/versions/00.json", "hits": {"dates": {"d": 3}}}]) == {"d": 5}
    for repo in ("handset-data", "handset-store"):
        rows = []
        for page in range(1, 11):
            request = urllib.request.Request(STATS.format(repo=repo, page=page), headers={"User-Agent": "handset-catalog"})
            with urllib.request.urlopen(request, timeout=30) as reply:
                found = json.loads(reply.read())
            rows += found
            if len(found) < 100:
                break
        print(repo)
        for day, hits in sorted(by_day(rows).items())[-14:]:
            print(f"  {day}  {hits:>8,}")


if __name__ == "__main__":
    main()
