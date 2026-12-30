# The shelf format

How Handset Store publishes its app list from version 2.0.4. It is plain JSON on any static host, and it needs no server.

## Files

| File | Changes | What it is |
|---|---|---|
| `shelf/now.json` | every publish | Names the current catalog. A few KB at most. |
| `shelf/all-<hash>.json` | never | One whole catalog. |
| `shelf/step-<from>-<to>.json` | never | What changed between two catalogs. |
| `shelf/known.json` | every publish | `name`, `page` and `package` of each app. The server reads it to turn down requests for apps that are listed. |

A file name carries the first 16 characters of the SHA-256 it belongs to. The content under a name never changes, so any mirror or cache may keep it for good. Only `now.json` has to be fresh.

## now.json

```json
{"format": 1, "made": "2026-12-28T04:30:00+00:00", "apps": 1200, "hash": "<sha256 of the whole catalog>", "bytes": 1500000,
 "steps": [{"from": "<sha256>", "to": "<sha256>", "bytes": 9000}]}
```

`steps` holds the last 30 publishes, oldest first. A reader that does not know `format` keeps the catalog it has.

## An app

A catalog is an array of apps sorted by `id`. Each app has everything about it in one place. Empty fields are left out.

| Field | Meaning |
|---|---|
| `id`, `name`, `about`, `author`, `category`, `icon`, `shots` | What the store shows |
| `package` | The Android package name |
| `version`, `size`, `updated` | The current release |
| `apk` | The file for most phones |
| `files` | Every APK of the release, when there is more than one: `name`, `bytes`, and `url` if it is not next to `apk` |
| `choices` | For a patched app with several makers, each maker's build, ours first: `key`, `by`, `apk`, `version`, `bytes`, `package`, `patches`, and `more` for how many patches are not named |
| `notes` | The release page that says what changed, when it is not the project's own |
| `needs` | A package this build cannot sign in without, such as the MicroG it was patched for |
| `stars` | GitHub stars, rounded to two digits so the catalog does not change for a few |
| `host`, `repo`, `match` | Where to look for a newer release, and which file names belong to this app |
| `page` | The project's page |
| `added` | When the store listed it |

## A step

```json
{"gone": ["an-id"], "set": {"another-id": {"version": "2.1", "size": null}}}
```

`gone` lists removed apps. `set` holds only the fields that changed. `null` removes a field.

## Reading it

1. Read `now.json`. If the phone already has that `hash`, or something with a later `made`, stop.
2. If `steps` leads from the hash the phone has to the new one and is smaller than the whole, apply those steps in order.
3. Otherwise read `all-<hash>.json`.
4. Check the SHA-256 of the result. If a step gave the wrong hash, go to 3. If the whole file did, keep the old catalog.

To hash the same way everywhere, write the array with keys sorted, no spaces, and non-ASCII characters as they are.
`shelf_text` in `build_catalog.py` and `Shelf.kt` are the two implementations.

## Rules for publishing

- Text, icons and screenshots come from the app's own pages or a public index. `sources.json` records which under `from`, and the build stops if a record is missing.
- An app whose host does not answer keeps its last published entry. One whose release is gone is removed.
- A step is published only after applying it gives exactly the new catalog.

## Files for versions up to 2.0.3

`apps.json`, `index.json`, `catalog/`, `versions/`, `detail/` and `releases/` are built by `old/` in the handset-data repository, from the list and the code 2.0.3 came out with. Nothing newer uses them, and changes here do not reach them.

`python3 catalog-pipeline/old_versions.py` shows how often phones still ask for them. When that is close to zero, delete `old/` and its step in handset-data, the `was` fields, `renamed.json`, `worker/src/ids.js` after moving the stored votes to the new ids, and the fallback in `worker/src/owner.js`.
