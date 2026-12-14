# Wrist Store

An app store for Wear OS watches with open-source apps from [F-Droid](https://f-droid.org). It lists the F-Droid apps that run on a watch and installs them directly on the watch: no phone and no adb needed.

## How it works

```
F-Droid index-v2.json (tens of MB)
        │  GitHub Action, once a day
        ▼
tools/build_wear_index.py  → keeps only apps that require android.hardware.type.watch
        │
        ▼
GitHub Pages: wear-index.json (a few kB)
        │
        ▼
watch: list → download APK from f-droid.org → check SHA-256 → PackageInstaller
```

- **App list:** https://insanesupersand9.github.io/WristStore/
- **Machine-readable list:** https://insanesupersand9.github.io/WristStore/wear-index.json

## Install on a watch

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
| `WearApp.kt` | UI (Compose for Wear OS) |
| `AppIcon.kt`, `IconCache.kt` | app icons: memory + disk cache, letter placeholder when F-Droid has no icon |
| `res/values/strings.xml` | all UI text, ready for translations |

## Known limitations

- No background updates
- Only apps that declare `android.hardware.type.watch` as required are listed
- GitHub pauses scheduled workflows after 60 days without repo activity; re-enable it in the Actions tab

## License

Wrist Store is free software, released under the [GNU General Public License v3.0 or later](LICENSE) (GPL-3.0-or-later).
