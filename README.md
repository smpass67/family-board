# Family Board for Fire TV / Android TV

A lightweight (~57 KB), dark-mode, always-on family wall dashboard and system screensaver (`DreamService`) built for Fire TV (Fire OS 7 / Android 9+) and Android TV—with zero cloud accounts, zero Google Play Services, and a built-in local Wi-Fi phone control page.

Also included: the procedural bright cartoon wallpaper theme generator for [CleanYourTV](https://github.com/Gathin23/cleanyourtv) and Fire OS 7 debloat/restore helper scripts.

## Features

- **5-Day Family Calendar (left 72%):** Five side-by-side day columns (Today + next 4 days) supporting multiple colour-coded **Google Calendar Secret iCal (`.ics`)** feeds, all-day banners, timed events, multi-day spans, and RFC 5545 recurring events (`DAILY`, `WEEKLY` + `BYDAY`, `MONTHLY`, `YEARLY`, `EXDATE`, `RECURRENCE-ID`). Refreshes every 15 minutes.
- **Today + 5-Day Weather (top strip):** Live temperature (°C), feels-like, rain chance, wind speed (mph), and custom anti-aliased Canvas vector icons via [Open-Meteo](https://open-meteo.com/) (free, no API key). Refreshes every 30 minutes.
- **Family To-Do List (right 28%):** Colour-tagged household tasks checkable directly with the TV remote (`OK`) or from any phone/PC on your home Wi-Fi.
- **Dual Mode:**
  - **Always-on app (`MainActivity`):** Keeps the TV screen awake indefinitely (`FLAG_KEEP_SCREEN_ON`) until you press Home/Back.
  - **System Screensaver (`FamilyBoardDream`):** Automatically activates as the Fire TV / Android TV screensaver when idle, with gentle 3px pixel-shift burn-in protection every 3 minutes.
- **Built-in Phone Web UI (port `8765`, LAN-only):** Press **Setup** (or **Menu** on the remote) to display a scannable QR code (`http://<tv-ip>:8765`). From any phone or browser on your home Wi-Fi, you can manage To-Do items, paste Google Calendar `.ics` URLs with instant sync verification, and search/change your weather town.

## Repository Layout

| Folder | Contents |
|---|---|
| `app/` | Family Board Android TV / Fire TV Gradle project (`minSdk 26`, `targetSdk 34`, Java 17) |
| `theme-bright-cartoon/` | PowerShell `.NET System.Drawing` generator for a bright 1920×1080 cartoon landscape wallpaper + CleanYourTV `config.json` |
| `firetv-tools/` | Fire OS 7 (`AFTSHN02` / `shine`) reversible debloat package list (`debloat_packages.txt`) and generic rollback scripts (`restore.ps1`, `undo-launcher.ps1`) |

## Build & Install

Requirements: **JDK 17**, **Android SDK 34** (`platforms;android-34`, `build-tools;34.0.0`), and **ADB**.

```powershell
# 1. Build release APK (~57 KB)
.\gradlew.bat --no-daemon assembleRelease

# 2. Install onto Fire TV / Android TV over ADB
adb connect <tv-ip>:5555
adb -s <tv-ip>:5555 install -r app\build\outputs\apk\release\app-release.apk

# 3. (Optional) Set as the 5-minute system screensaver
adb -s <tv-ip>:5555 shell settings put secure screensaver_components com.simon.familyboard/.FamilyBoardDream
adb -s <tv-ip>:5555 shell settings put secure screensaver_default_component com.simon.familyboard/.FamilyBoardDream
adb -s <tv-ip>:5555 shell settings put secure screensaver_enabled 1
adb -s <tv-ip>:5555 shell settings put system screen_off_timeout 300000
```

## Connecting Google Calendar

1. Launch **Family Board** on your TV and select **Setup** (or press **Menu**) to see the QR code and `http://<tv-ip>:8765` address.
2. Open that address from your phone or PC on the same Wi-Fi and switch to the **Calendars** tab.
3. Click **Open Google Calendar Settings**, select a calendar on the left, scroll to **Integrate calendar**, and copy **Secret address in iCal format** (`...basic.ics`).
4. Paste it into Family Board, pick a label & colour, and click **Save & Sync Calendar**.

## Bright Cartoon Theme (`theme-bright-cartoon/`)

Generates a 1920×1080 daytime cartoon coastal landscape JPEG for CleanYourTV:

```powershell
powershell -ExecutionPolicy Bypass -File theme-bright-cartoon\make_wallpaper.ps1
```

Then copy `theme-bright-cartoon\wallpaper.jpg` and `theme-bright-cartoon\config.json` to your Fire TV launcher theme directory (`/sdcard/Android/data/com.gathin.tvhome/files/`).

## License

MIT
