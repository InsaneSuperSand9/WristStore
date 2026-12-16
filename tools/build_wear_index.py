#!/usr/bin/env python3
"""Build a small index of Wear OS apps from F-Droid and IzzyOnDroid.

Downloads each repo's index-v2.json (tens of MB, too big for a watch), keeps only
apps whose APK declares <uses-feature android:name="android.hardware.type.watch">,
and writes a compact wear-index.json that the watch app downloads instead.
When an app is in more than one repo, the first repo wins (F-Droid before IzzyOnDroid).

Only Python standard library, so it runs on a stock GitHub Actions runner.

Usage:
  python3 tools/build_wear_index.py --out site/wear-index.json
  python3 tools/build_wear_index.py --repo https://f-droid.org/repo --input index-v2.json --out site/wear-index.json   # offline test
"""

import argparse
import hashlib
import json
import os
import re
import sys
import time
import urllib.request

DEFAULT_REPOS = [
    "https://f-droid.org/repo",
    "https://apt.izzysoft.de/fdroid/repo",
]
WATCH_FEATURE = "android.hardware.type.watch"
MAX_VERSIONS = 6        # a few versions per app, so the watch can skip ones it can't run (SDK/ABI)
FORMAT_VERSION = 1


def download(url: str, timeout: int = 300, headers: dict | None = None) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "WristStore-index-builder/1", **(headers or {})})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read()


def build_self_entry(slug: str) -> dict | None:
    """Wrist Store itself, from the latest GitHub release of `slug` (owner/repo).

    Lets the watch update Wrist Store like any other app. The APK's SHA-256 comes from the
    .sha256 file the Release workflow publishes next to it.
    """
    api_headers = {"Accept": "application/vnd.github+json"}
    if os.environ.get("GITHUB_TOKEN"):
        api_headers["Authorization"] = "Bearer " + os.environ["GITHUB_TOKEN"]
    try:
        release = json.loads(download(f"https://api.github.com/repos/{slug}/releases/latest", 60, api_headers))
        tag = release["tag_name"]
        assets = release.get("assets") or []
        apk = next((a for a in assets if a["name"].endswith(".apk")), None)
        sha_file = next((a for a in assets if a["name"].endswith(".apk.sha256")), None)
        if not apk or not sha_file:
            print(f"WARNING: release {tag} has no APK or .sha256, skipping Wrist Store entry", flush=True)
            return None
        sha256 = download(sha_file["browser_download_url"], 60).decode().split()[0].lower()

        raw = f"https://raw.githubusercontent.com/{slug}/{tag}"
        gradle = download(f"{raw}/app/build.gradle.kts", 60).decode()

        def field(pattern: str) -> str:
            m = re.search(pattern, gradle)
            if not m:
                raise ValueError(f"{pattern!r} not found in app/build.gradle.kts at {tag}")
            return m.group(1)

        app_id = field(r'applicationId\s*=\s*"([^"]+)"')
        version_name = field(r'versionName\s*=\s*"([^"]+)"')
        version_code = int(field(r"versionCode\s*=\s*(\d+)"))
        min_sdk = int(field(r"minSdk\s*=\s*(\d+)"))

        listing = f"{raw}/fastlane/metadata/android/en-US"
        try:
            summary = download(f"{listing}/short_description.txt", 60).decode().strip()
        except Exception:
            summary = ""
        icon_url = f"{listing}/images/icon.png"
        try:
            icon_sha256 = hashlib.sha256(download(icon_url, 60)).hexdigest()
        except Exception:
            icon_url, icon_sha256 = None, None
    except Exception as e:  # never break the F-Droid list because of this entry
        print(f"WARNING: could not build the Wrist Store entry: {e}", flush=True)
        return None

    print(f"  {app_id:50} {version_name} ({version_code})  [GitHub release {tag}]", flush=True)
    return {
        "packageName": app_id,
        "name": {"en-US": "Wrist Store"},
        "summary": {"en-US": summary} if summary else {},
        "icon": icon_url,
        "iconSha256": icon_sha256,
        "license": "GPL-3.0-or-later",
        "sourceCode": f"https://github.com/{slug}",
        "categories": ["App Store & Updater"],
        "lastUpdated": None,
        "repo": "GitHub",
        "versions": [{
            "versionName": version_name,
            "versionCode": version_code,
            "minSdk": min_sdk,
            "nativecode": [],
            "apk": apk["browser_download_url"],
            "sha256": sha256,
            "size": apk.get("size", 0),
            "antiFeatures": [],
            "added": None,
        }],
    }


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


def repo_label(address: str, index: dict) -> str:
    if "f-droid.org" in address:
        return "F-Droid"
    if "izzysoft.de" in address:
        return "IzzyOnDroid"
    names = (index.get("repo") or {}).get("name") or {}
    return names.get("en-US") or next(iter(names.values()), address)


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
    ap.add_argument("--repo", action="append",
                    help="repo address, repeat for several; earlier repos win for apps in more than one "
                         "(default: F-Droid, then IzzyOnDroid)")
    ap.add_argument("--input", action="append",
                    help="local index-v2.json for the --repo at the same position, instead of downloading")
    ap.add_argument("--out", required=True, help="output path, e.g. site/wear-index.json")
    ap.add_argument("--self-repo", metavar="OWNER/REPO",
                    help="also add Wrist Store itself from the latest GitHub release of this repo")
    ap.add_argument("--min-apps", type=int, default=1,
                    help="fail if fewer apps are found, so a broken run never publishes an empty list")
    args = ap.parse_args()

    repos = args.repo or DEFAULT_REPOS
    inputs = args.input or []
    if inputs and len(inputs) != len(repos):
        ap.error("give one --input per --repo")

    apps: list = []
    seen: set = set()
    sources: list = []
    for i, address in enumerate(repos):
        try:
            if inputs:
                with open(inputs[i], "rb") as f:
                    raw = f.read()
            else:
                url = repo_url(address, "index-v2.json")
                print(f"Downloading {url} ...", flush=True)
                raw = download(url)
            index = json.loads(raw)
        except Exception as e:
            if i == 0:
                raise  # the main repo is required
            print(f"WARNING: skipping {address}: {e}", flush=True)
            continue

        label = repo_label(address, index)
        found = build_apps(index, address)
        new = [a for a in found if a["packageName"] not in seen]
        for a in new:
            a["repo"] = label
            seen.add(a["packageName"])
        apps += new
        sources.append({"name": label, "address": address, "timestamp": (index.get("repo") or {}).get("timestamp")})

        print(f"{label}: index {len(raw) / 1e6:.1f} MB, {len(found)} Wear OS apps, {len(new)} new", flush=True)
        for a in new:
            v = a["versions"][0]
            print(f"  {a['packageName']:50} {v['versionName']} ({v['versionCode']})")

    apps.sort(key=lambda a: (display_name(a).lower(), a["packageName"]))
    print(f"Wear OS apps in total: {len(apps)}", flush=True)

    if len(apps) < args.min_apps:
        print(f"ERROR: only {len(apps)} apps (< {args.min_apps}). Not writing output.", file=sys.stderr)
        return 1

    if args.self_repo:
        self_entry = build_self_entry(args.self_repo)
        if self_entry:
            apps = [a for a in apps if a["packageName"] != self_entry["packageName"]] + [self_entry]

    out = {
        "formatVersion": FORMAT_VERSION,
        "generated": int(time.time() * 1000),
        "sources": sources,
        "apps": apps,
    }
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print(f"Wrote {args.out} ({os.path.getsize(args.out) / 1e3:.1f} kB)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
