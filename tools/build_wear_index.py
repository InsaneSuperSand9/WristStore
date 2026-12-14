#!/usr/bin/env python3
"""Build a small index of Wear OS apps from the F-Droid repo.

Downloads F-Droid's index-v2.json (tens of MB, too big for a watch), keeps only
apps whose APK declares <uses-feature android:name="android.hardware.type.watch">,
and writes a compact wear-index.json that the watch app downloads instead.

Only Python standard library, so it runs on a stock GitHub Actions runner.

Usage:
  python3 tools/build_wear_index.py --out site/wear-index.json
  python3 tools/build_wear_index.py --input index-v2.json --out site/wear-index.json   # offline test
"""

import argparse
import json
import os
import sys
import time
import urllib.request

DEFAULT_REPO = "https://f-droid.org/repo"
WATCH_FEATURE = "android.hardware.type.watch"
MAX_VERSIONS = 6        # a few versions per app, so the watch can skip ones it can't run (SDK/ABI)
FORMAT_VERSION = 1


def download(url: str, timeout: int = 300) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "WristStore-index-builder/1"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read()


def repo_url(repo: str, name: str) -> str:
    return repo.rstrip("/") + ("" if name.startswith("/") else "/") + name


def has_watch_feature(version: dict) -> bool:
    features = (version.get("manifest") or {}).get("features") or []
    return any(f.get("name") == WATCH_FEATURE for f in features)


def is_stable(version: dict) -> bool:
    # Versions with a release channel (e.g. "Beta") are opt-in in the F-Droid client.
    return not version.get("releaseChannels")


def signers(version: dict) -> list:
    return ((version.get("manifest") or {}).get("signer") or {}).get("sha256") or []


def pick_localized_file(files: dict | None, repo: str) -> tuple[str | None, str | None]:
    """Returns (url, sha256) of the English file if there is one, else of any locale."""
    if not files:
        return None, None
    chosen = None
    for loc in ("en-US", "en"):
        if files.get(loc, {}).get("name"):
            chosen = files[loc]
            break
    if chosen is None:
        chosen = next((f for f in files.values() if f.get("name")), None)
    if chosen is None:
        return None, None
    sha = chosen.get("sha256")
    return repo_url(repo, chosen["name"]), (sha.lower() if sha else None)


def display_name(app: dict) -> str:
    names = app.get("name") or {}
    return names.get("en-US") or next(iter(names.values()), app["packageName"])


def build_apps(index: dict, repo: str) -> list:
    apps = []
    for package_name, entry in (index.get("packages") or {}).items():
        meta = entry.get("metadata") or {}
        versions = [
            v for v in (entry.get("versions") or {}).values()
            if is_stable(v)
            and has_watch_feature(v)
            and (v.get("file") or {}).get("sha256")
            and (v.get("file") or {}).get("name", "").endswith(".apk")
        ]
        if not versions:
            continue

        # Same rule as the F-Droid client: if the app has a preferred signer, only offer those builds.
        preferred = meta.get("preferredSigner")
        if preferred:
            same_signer = [v for v in versions if preferred in signers(v)]
            if same_signer:
                versions = same_signer

        versions.sort(key=lambda v: v["manifest"]["versionCode"], reverse=True)

        out_versions = []
        for v in versions[:MAX_VERSIONS]:
            manifest = v["manifest"]
            file = v["file"]
            uses_sdk = manifest.get("usesSdk") or {}
            item = {
                "versionName": manifest.get("versionName") or str(manifest["versionCode"]),
                "versionCode": manifest["versionCode"],
                "minSdk": uses_sdk.get("minSdkVersion", 1),
                "nativecode": manifest.get("nativecode") or [],
                "apk": repo_url(repo, file["name"]),
                "sha256": file["sha256"].lower(),
                "size": file.get("size", 0),
                "antiFeatures": sorted((v.get("antiFeatures") or {}).keys()),
                "added": v.get("added"),
            }
            if manifest.get("maxSdkVersion"):
                item["maxSdk"] = manifest["maxSdkVersion"]
            out_versions.append(item)

        icon_url, icon_sha256 = pick_localized_file(meta.get("icon"), repo)
        apps.append({
            "packageName": package_name,
            "name": meta.get("name") or {"en-US": package_name},
            "summary": meta.get("summary") or {},
            "icon": icon_url,
            "iconSha256": icon_sha256,
            "license": meta.get("license"),
            "sourceCode": meta.get("sourceCode"),
            "categories": meta.get("categories") or [],
            "lastUpdated": meta.get("lastUpdated"),
            "versions": out_versions,
        })

    apps.sort(key=lambda a: (display_name(a).lower(), a["packageName"]))
    return apps


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--repo", default=DEFAULT_REPO, help="F-Droid repo address (default: %(default)s)")
    ap.add_argument("--input", help="local index-v2.json instead of downloading")
    ap.add_argument("--out", required=True, help="output path, e.g. site/wear-index.json")
    ap.add_argument("--min-apps", type=int, default=1,
                    help="fail if fewer apps are found, so a broken run never publishes an empty list")
    args = ap.parse_args()

    if args.input:
        with open(args.input, "rb") as f:
            raw = f.read()
    else:
        url = repo_url(args.repo, "index-v2.json")
        print(f"Downloading {url} ...", flush=True)
        raw = download(url)
    print(f"index-v2.json: {len(raw) / 1e6:.1f} MB", flush=True)

    index = json.loads(raw)
    apps = build_apps(index, args.repo)
    print(f"Wear OS apps found: {len(apps)}", flush=True)
    for a in apps:
        v = a["versions"][0]
        print(f"  {a['packageName']:50} {v['versionName']} ({v['versionCode']})")

    if len(apps) < args.min_apps:
        print(f"ERROR: only {len(apps)} apps (< {args.min_apps}). Not writing output.", file=sys.stderr)
        return 1

    out = {
        "formatVersion": FORMAT_VERSION,
        "generated": int(time.time() * 1000),
        "source": args.repo,
        "repoTimestamp": (index.get("repo") or {}).get("timestamp"),
        "apps": apps,
    }
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print(f"Wrote {args.out} ({os.path.getsize(args.out) / 1e3:.1f} kB)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
