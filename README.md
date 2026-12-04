<div align="center">

# Clearway

**A calm, single-screen launcher for Android TV and Google TV.**

![Platform](https://img.shields.io/badge/Android%20TV%20%2F%20Google%20TV-11%2B%20(API%2030)-3DDC84?style=flat-square&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-blue?style=flat-square)

</div>

Clearway replaces ad-heavy TV home screens with a frosted glass dock for your HDMI inputs and favorite apps, a translucent clock, optional weather and calendar feeds, automatic night dimming, and a guided phone setup page.

---

## Highlights

- **Frosted Glass UI** — Pre-rendered dithered backgrounds, 12 OKLCH colorways, a sun-aware **time-of-day Earth slideshow** (40 open-licensed Day, Evening, and Night photos) plus Space theme, glassy native app icons (with per-tile Original fallback), and automatic sunset / late-night dimming.
- **HDMI & Apps Dock** — Pin 1–6 HDMI inputs or Android TV apps alongside All Apps, Settings, and optional Power Off, with optional always-visible dock labels. Works on smart TVs and streaming boxes (Nvidia Shield, Chromecast, Onn, etc.).
- **All Apps + Edit Mode** — Browse every installed app, then press **Edit** (or hold **Select** on any app) to reorder, hide/restore, or uninstall apps right from your remote.
- **Guided Phone Setup** — Scan a QR code on the same Wi-Fi to configure your dock, look, weather, and calendars in 4 quick steps with live TV updates. The local server stops automatically when you close the sheet.
- **Ambient Info & Calendar** — Toggleable welcome message, Open-Meteo weather/AQI/UV, optional US NWS alerts, Word of the Day, Wikipedia "On this day", moon phase, subtle bouncing icon, and `.ics` calendar feeds (Google, iCloud, Outlook) with a 7-day upcoming-event pill and Day / Week / Month views.
- **Power & Auto-Return** — Optional Accessibility Service unlocks two-press Power Off, Sleep Timer, and automatic return home when an HDMI device powers down.

---

## Install & Setup

**Requirements:** Android TV or Google TV running **Android 11 (API 30)+**.

1. Enable **Developer options** and **USB / Network debugging** on your TV.
2. Grab the latest APK from [Releases](../../releases) (or build from source below) and sideload over ADB:
   ```bash
   adb connect <TV-IP>:5555
   adb install -r Clearway.apk
   ```
3. Open **Clearway** from your TV's app list. **Phone Setup** opens automatically on first launch — scan the QR code to customize, or press **Back** to explore first.
4. Reopen setup anytime via the top-right pill, or hold **Select** on **Settings** (or press **Back** 5×).

<details>
<summary><strong>Optional: Set Clearway as your default launcher (ADB)</strong></summary>

Once everything works as expected, disable the stock launcher so **Home** always opens Clearway.

**Google TV:**
```bash
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
```

**Android TV (e.g., Nvidia Shield):**
```bash
adb shell pm disable-user --user 0 com.google.android.tvlauncher
```

Press **Home** on your remote and choose **Clearway → Always**.

**Restore stock launcher later:**
```bash
adb shell pm enable com.google.android.apps.tv.launcherx
adb shell pm enable com.google.android.tungsten.setupwraith
# or on Android TV:
adb shell pm enable com.google.android.tvlauncher
```

**Optional — disable stock screensaver & allow overlay fallback:**
```bash
adb shell settings put secure screensaver_enabled 0
adb shell appops set com.clearway.tv SYSTEM_ALERT_WINDOW allow
```

</details>

<details>
<summary><strong>Optional: Power Off & HDMI Auto-Return (Accessibility)</strong></summary>

Clearway works without Accessibility enabled. Turning on **Settings → System → Accessibility → Clearway power control** enables:

- Two-press **Power off** and **Sleep timer** (hold Select on Power off)
- Automatic return to Clearway when an HDMI input powers off or shows "No Signal"

*Note: Most Android TVs reset accessibility permissions after sideloading an update — re-enable if needed.*

</details>

---

## Remote Shortcuts

| Shortcut | Action |
|---|---|
| Hold **Select** on **Settings** (or **Back** ×5) | Open Clearway Settings |
| Hold **Select** on **Power off** | Cycle sleep timer (Off / 30 / 60 / 90 min) |
| Hold **Select** on an **HDMI** tile | Wake sleeping CEC device |
| **Up** from the dock | Focus Calendar / Setup pill |
| **Down** ×3 on the dock | Show bouncer corner-hit counter |
| Hold **Select** on an app (or **Up → Edit**) in **All Apps** | Reorder, hide, or uninstall apps |

---

## Build from Source

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug     # signed, non-debuggable APK ready to sideload
```

---

## Licenses

- **Source code:** [MIT License](LICENSE)
- **Inter fonts:** [SIL Open Font License 1.1](INTER_OFL_LICENSE.txt)
- **Earth & Space photos:** Public Domain / CC0 / CC BY — see [THIRD_PARTY_MEDIA_LICENSES.md](THIRD_PARTY_MEDIA_LICENSES.md)
