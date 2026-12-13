# Wrist Store

Sklep z apkami open source z F-Droid na zegarki z Wear OS. Pokazuje apki z F-Droid, które działają na zegarku, i instaluje je bez telefonu i bez adb.

## Jak to działa

```
F-Droid index-v2.json (dziesiątki MB)
        │  GitHub Action, raz dziennie
        ▼
tools/build_wear_index.py  → zostawia tylko apki z android.hardware.type.watch
        │
        ▼
GitHub Pages: wear-index.json (kilka kB)
        │
        ▼
zegarek: lista → pobranie APK z f-droid.org → SHA-256 → PackageInstaller
```

## Konfiguracja (raz)

1. Wypchnij repo na GitHuba (publiczne, wtedy Pages jest za darmo)
2. **Settings > Pages > Build and deployment > Source: GitHub Actions**
3. **Actions > Wear index > Run workflow**, poczekaj aż będzie zielone
4. Wejdź na https://insanesupersand9.github.io/WristStore/, powinna być lista apek
5. `Config.kt` już wskazuje na `https://insanesupersand9.github.io/WristStore/wear-index.json`
6. Run na zegarek

Akcja potem sama odświeża listę codziennie o 04:17 UTC.

## Uruchomienie na zegarku

1. Zegarek: Opcje programisty > Debugowanie bezprzewodowe
2. `adb pair IP:PORT` (kod z zegarka), potem `adb connect IP:PORT`
3. Android Studio: wybierz zegarek, Run
4. W apce: **Zezwól na instalację**. Jeśli zegarek nie ma tego ekranu:
   `adb shell appops set io.github.insanesupersand9.wriststore REQUEST_INSTALL_PACKAGES allow`

## Test skryptu lokalnie

```bash
python3 tools/build_wear_index.py --out site/wear-index.json
```

Bez argumentu `--input` pobiera prawdziwy indeks z f-droid.org.

## Pliki

| Plik | Co robi |
|---|---|
| `tools/build_wear_index.py` | filtruje indeks F-Droid do apek na Wear OS |
| `.github/workflows/wear-index.yml` | codzienny build + publikacja na Pages |
| `site/index.html` | podgląd listy w przeglądarce |
| `Config.kt` | adres `wear-index.json` |
| `WearIndex.kt` | pobieranie, cache i parsowanie listy, wybór wersji pod zegarek (SDK, ABI) |
| `MainViewModel.kt` | flow: Wi-Fi > pobranie > SHA-256 > instalacja |
| `Http.kt` | GET + pobieranie z postępem i SHA-256 |
| `WifiLease.kt` | żądanie Wi-Fi na czas pobierania |
| `Installer.kt` | sesja `PackageInstaller` |
| `MainActivity.kt` | status instalacji, ekran potwierdzenia |
| `WearApp.kt` | UI (Compose for Wear OS) |

## Znane ograniczenia

- Brak ikon apek w UI (adresy są już w `wear-index.json`)
- Brak aktualizacji w tle
- Lista pokazuje tylko apki, które deklarują `android.hardware.type.watch` jako wymagane
- GitHub wyłącza zaplanowane akcje w repo bez aktywności przez 60 dni, wtedy wystarczy je włączyć w zakładce Actions
