# Wrist Store

An app store for Wear OS watches with open-source apps from [F-Droid](https://f-droid.org) and [IzzyOnDroid](https://apt.izzysoft.de/fdroid/). It lists the apps that run on a watch and installs and updates them directly on the watch: no phone and no adb needed.

- Install, update, open and uninstall watch apps
- Daily check with an "updates available" notification, and **Update all**
- Every download checked against the SHA-256 from the repo index
- Wrist Store updates itself from GitHub Releases

## How it works

```
F-Droid + IzzyOnDroid index-v2.json (tens of MB each)
+ latest Wrist Store GitHub release
        │  GitHub Action, once a day and after each release
        ▼
tools/build_wear_index.py  → keeps only apps that require android.hardware.type.watch
        │
        ▼
GitHub Pages: wear-index.json (a few kB)
        │
        ▼
watch: list → download APK (f-droid.org / IzzyOnDroid / GitHub) → check SHA-256 → PackageInstaller
```

- **App list:** https://insanesupersand9.github.io/WristStore/
- **Machine-readable list:** https://insanesupersand9.github.io/WristStore/wear-index.json

## Download

Signed APKs are on the [Releases](https://github.com/InsaneSuperSand9/WristStore/releases) page. Install one with adb:

```bash
adb install WristStore-v0.3.1.apk
```

## Build and run from source

1. On the watch: **Developer options > Wireless debugging**
2. Pair and connect from a computer:
   ```bash
   adb pair IP:PORT      # code shown on the watch
   adb connect IP:PORT
   ```
3. Open the project in Android Studio, pick the watch, **Run**
4. In the app, tap **Allow installing**. If the watch has no screen for it:
   ```bash
   adb shell appops set io.github.insanesupersand9.wriststore REQUEST_INSTALL_PACKAGES allow
   ```

## Debug vs release builds

Android Studio's **Run** installs a debug build as a separate app, **Wrist Store (debug)** (`io.github.insanesupersand9.wriststore.debug`), so it never clashes with the signed release APK on the same watch.

## Releasing

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`
2. Add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`
3. Merge to `main`, then create the tag `v<versionName>`, either:
   - with git: `git tag v<versionName>` and `git push origin v<versionName>`
   - or on github.com (also from a phone): **Releases > Draft a new release > Choose a tag**, type `v<versionName>`, **Create new tag on publish** (target `main`), **Publish release**

The Release workflow checks that the tag matches `versionName`, builds a signed APK and publishes it with its SHA-256. Every pull request is also compiled by the Build workflow, which keeps a debug APK as an artifact.

## Build the list locally

```bash
python3 tools/build_wear_index.py --out site/wear-index.json
```

Downloads the real index from f-droid.org. Use `--input index-v2.json` to work from a local file.

## Hosting your own list (forks)

1. **Settings > Pages > Build and deployment > Source: GitHub Actions**
2. **Actions > Wear index > Run workflow**
3. Point `INDEX_URL` in `Config.kt` at `https://<user>.github.io/<repo>/wear-index.json`

The workflow then rebuilds the list every day at 04:17 UTC.

## Project layout

| File | What it does |
|---|---|
| `tools/build_wear_index.py` | filters the F-Droid index down to Wear OS apps |
| `.github/workflows/wear-index.yml` | daily build and publish to GitHub Pages |
| `site/index.html` | human-readable list in the browser |
| `Config.kt` | URL of `wear-index.json` |
| `WearIndex.kt` | download, cache and parse the list; pick a version this watch can run (SDK, ABI) |
| `MainViewModel.kt` | flow: Wi-Fi → download → SHA-256 → install |
| `Http.kt` | GET and download with progress and SHA-256 |
| `WifiLease.kt` | asks the watch for Wi-Fi during downloads |
| `Installer.kt` | `PackageInstaller` session |
| `MainActivity.kt` | install status, system confirm screen |
| `WearApp.kt` | navigation and the app list (Compose for Wear OS) |
| `UpdateCheckWorker.kt`, `UpdateNotifier.kt` | daily update check and notification |
| `AppDetail.kt` | app screen: install / update / open / uninstall, details |
| `AppIcon.kt`, `IconCache.kt` | app icons: memory + disk cache, letter placeholder when F-Droid has no icon |
| `res/values/strings.xml` | all UI text, ready for translations |

## Known limitations

- Updates are checked in the background, but installing still needs a tap (Android asks to confirm apps Wrist Store didn't install itself)
- Only apps that declare `android.hardware.type.watch` as required are listed
- GitHub pauses scheduled workflows after 60 days without repo activity; re-enable it in the Actions tab

## License

Wrist Store is free software, released under the [GNU General Public License v3.0 or later](LICENSE) (GPL-3.0-or-later).
