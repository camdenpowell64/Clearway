# Other TV Platforms (Samsung Tizen, Roku OS, Vizio SmartCast)

Clearway is built for **Android TV and Google TV (Android 11 / API 30+)** because Android TV is the only mainstream consumer smart TV operating system that lets a third-party app act as a true home launcher with HDMI input switching, installed-app management, and optional Accessibility-based power/no-signal automation.

This document summarizes technical feasibility research (current as of 2026) for porting Clearway natively to **Samsung Smart TVs (Tizen OS)**, **Roku TVs (Roku OS)**, and **Vizio SmartCast TVs (Vizio OS)** — and outlines the recommended workaround for running Clearway on those TVs today.

---

## Quick Verdict

| Platform | Native Launcher Port? | Code Reuse | Best Path Today |
|---|---|---|---|
| **Android TV / Google TV** *(Clearway)* | **Supported** | 100% | Install Clearway APK directly |
| **Samsung Smart TV (Tizen 6.0–10.0)** | **Not feasible** *(ambient dashboard only)* | 0% (JS/WebGL or C#/NUI rewrite) | Plug in a Google TV box & disable *Start with Smart Hub Home* |
| **Roku TV (Roku OS 14.1–16.0)** | **Not feasible** *(flat dashboard / passive screensaver only)* | 0% (BrightScript + SceneGraph rewrite) | Plug in a Google TV box & lock `Power on → HDMI 1` |
| **Vizio SmartCast (Vizio OS)** | **Impossible (0%)** *(closed NDA/partner-only OS)* | 0% (no consumer app runtime) | Plug in a Google TV box & set `Input at Power On → Last Used` |

---

## Side-by-Side Feature Comparison

| Clearway Feature | Android TV / Google TV | Samsung Tizen | Roku OS | Vizio SmartCast |
|---|---|---|---|---|
| **Consumer Sideloading** | Open (`adb` / APK) | Dev Mode (`12345`) + yearly DUID cert | Dev Mode (**1 dev channel max**) | **Impossible** (NDA + serial whitelist) |
| **Replace Default Home / Home Key** | **Retained** (`CATEGORY_HOME`) | **Lost** (Smart Hub locked) | **Lost** (Roku Home locked) | **Lost** |
| **HDMI Switching & Active Input Dots** | **Retained** (`TvInputManager`) | **Degraded** (`tvwindow` overlay conflicts; no background polling) | **Lost** (in-app ECP blocked OS 14+) | **Lost** on-TV |
| **No-Signal Auto-Return & Power Off** | **Retained** (Accessibility + Power) | **Lost** (no Accessibility/background daemon; no standby API) | **Lost** (~5 s suspend cap; no power API) | **Lost** on-TV |
| **All Apps + Launch + Hide/Uninstall** | **Retained** (`PackageManager`) | **Degraded** (sandboxed icons; uninstall is Platform-only) | **Lost** (no list/launch/uninstall in-app) | **Lost** on-TV |
| **Frosted Glass, Rounded Clock, Photo Themes, Lensing, Night Dimming** | **Retained** | **Retained** (Canvas2D + WebGL rewrite; no CSS `backdrop-filter`) | **Heavily Degraded** (no WebGL/Canvas2D/custom shaders) | **Lost** on-TV |
| **Ambient Feeds (`.ics`, Weather, WOTD, OTD)** | **Retained** | **Degraded** (`file://` CORS blocks `.ics` without proxy or `.NET`) | **Retained** (`roUrlTransfer`, CORS-free) | **Lost** on-TV |
| **Guided Phone Setup QR (Local HTTP Server)** | **Retained** | **Lost** in Tizen Web (no inbound TCP sockets; needs external relay or `.NET`) | **Retained** (`roStreamSocket` TCP server while foregrounded) | **Lost** on-TV |
| **Boot-to-HDMI for External Box** | Native | Varies (often pushes Smart Hub) | **Excellent** (lock directly to `HDMI 1`) | **Good** (`Last Used Input`) |

---

## Platform-by-Platform Breakdown

### 1. Samsung Smart TVs (Tizen OS 6.0–10.0)
- **Runtime & Deployment:** Tizen OS (Linux + Chromium M76–M130 for Tizen Web `.wgt`, or C# / Tizen.NUI `.tpk`). Zero Kotlin/Compose reuse. Personal sideloading requires TV Developer Mode (`12345`), SDB/VS Code Tizen Extension, and a Samsung Author + Distributor certificate bound to each TV's DUID (expires roughly yearly, breaking launch until re-signed; Partner certificates require an approved corporate Partner Seller account). Individual Samsung Seller Office accounts are US-only, and Samsung QA rejects Smart Hub replacements.
- **Core Blockers:**
  - **Home button & launcher locked:** `tizen.tvinputdevice.registerKey()` explicitly restricts `Home`, `Power`, and `Source`. Only commercial Samsung Hospitality / Signage (SSSP) displays support custom boot launchers.
  - **HDMI switching degraded:** `tizen.tvwindow.setSource()` (`Public`) renders HDMI *inside* the app window rather than cleanly handing off to native HDMI Game Mode / VRR / HDR / CEC. `VIDEOSOURCE` gives basic connected/disconnected info while foregrounded, but Tizen suspends background apps so live background monitoring and fast no-signal auto-return are impossible.
  - **No hardware standby or app uninstall:** `tizen.power` (`Public`) only toggles wake locks (`SCREEN_OFF` / `SCREEN_NORMAL`) and cannot power off the TV. Uninstalling apps (`packagemanager.install`) is Platform-only.
  - **Hybrid LAN/Cloud workarounds are fragile:** Discrete `KEY_HDMI1`–`4` commands over Samsung's local WebSocket (`wss://<tv>:8002`) were stripped on most 2022–2025 firmware; `KEY_POWER` works via an external bridge only (Chromium rejects the TV's self-signed TLS cert from inside a Tizen Web app). SmartThings cloud REST API can switch named HDMI ports, but Samsung capped Personal Access Tokens to 24 hours, requiring an external OAuth 2.0 server (e.g., Home Assistant).
- **What *would* work:** Clearway's pre-baked frosted glass, rounded clock, Earth/Space photo schedule, night dimming, and GPU pill refraction could run at 50–60 fps if rewritten in **Canvas2D + WebGL** (avoiding CSS `backdrop-filter`). Ambient `.ics` feeds require a CORS proxy (or Tizen `.NET`), and Phone Setup requires an external pairing relay.

### 2. Roku TVs (Roku OS 14.1–16.0)
- **Runtime & Deployment:** Proprietary Roku OS using **BrightScript + Roku SceneGraph (RSG)** XML. Developer Mode (`Home×3, Up×2, R, L, R, L, R`) allows sideloading `.zip` packages over port 80, but enforces a **hard limit of 1 sideloaded dev channel** at a time. Private/Non-Certified Channels were permanently retired in Feb 2022, Beta Channels auto-expire after **120 days** (20 testers max), and Roku Channel Store certification bans launcher/app-hub behavior.
- **Core Blockers:**
  - **Home button & screensaver restrictions:** Roku Home cannot be replaced, and there is no auto-launch-channel-on-boot setting. Roku Screensaver channels (`RunScreenSaver()`) are strictly **non-interactive** — any remote keypress immediately terminates them.
  - **In-app ECP blocked (Roku OS 14+):** Roku blocked channels from calling localhost External Control Protocol (`127.0.0.1:8060`) both in Static Analysis and at runtime, removing HDMI switching, installed-app listing/launching, and `PowerOff` from inside a channel. `roAppManager.LaunchApp()` is also banned in certification.
  - **No background execution:** Leaving a channel freezes/kills it within ~5 seconds, eliminating no-signal auto-return and active input monitoring.
  - **Graphics limitations:** SceneGraph has **no WebGL, no Canvas2D, and no custom GLSL shaders** (Roku OS 16's `<Effect>` node adds rounded corners, borders, and gradients, not live backdrop blur or refraction), alongside tight ~40–95 MB texture RAM budgets on lower-tier TVs.
- **What *would* work:** Photo themes, custom clock font, night dimming, CORS-free external/LAN feeds (`roUrlTransfer`), and even a foregrounded local HTTP setup server (`roStreamSocket` in a `Task` node).

### 3. Vizio SmartCast TVs (Vizio OS)
- **Runtime & Deployment:** Embedded Linux running a closed, server-driven Chromium HTML5 shell. There is **no public SDK, no consumer Developer Mode, and no sideloading** — app development requires an NDA, Partner ID, domain whitelisting, and submitting TV serial numbers to Vizio. Following Walmart's acquisition of Vizio (finalized Dec 2024), SmartCast Home is tightly monetized around Walmart Connect ads.
- **On-TV Feasibility:** **0%** — no consumer or independent app can run on the TV.
- **External LAN API Note:** Vizio TVs still expose a local HTTPS REST API (`https://<tv>:7345`, 4-digit PIN pairing) that an external device can use to switch HDMI inputs and power off the TV, though it does not report inactive-port HDMI signal presence or enumerate installed apps.

---

## Recommended Workaround: External Google TV Box + Boot-to-HDMI

To run Clearway on a Samsung, Roku, or Vizio TV without losing launcher features, plug in an inexpensive **Android TV / Google TV streaming device** (e.g., Onn 4K / Onn 4K Pro, Google TV Streamer, Nvidia Shield), install the existing Clearway APK, and configure the TV to boot straight to that HDMI port:

- **Roku TV:** `Settings → System → Power → Power on` → select **`HDMI 1`** (or whichever port the box uses). Boots straight into Clearway and bypasses Roku Home completely.
- **Vizio TV:** `Settings → System → Power → Input at Power On` → **`Last Used TV Input`** (wake via the Google TV remote over HDMI-CEC to avoid Vizio's "No Signal" fallback race to SmartCast Home).
- **Samsung TV:** `Settings → General & Privacy → Start Screen Options` → turn off **`Start with Smart Hub Home`** so the TV wakes to the last active HDMI input.

### Trade-Off & Potential Future Enhancement
When running Clearway on an external Google TV box, you retain 100% of Clearway's launcher UI, clock, time-of-day photo themes, apps + Edit Mode, weather, calendar, QR setup, and CEC TV power control — the main limitation is that the box cannot natively switch the host TV's *other* physical HDMI ports (e.g., PS5 or Switch) unless those devices pass through an AVR/HDMI switch or wake via CEC.

Because **Roku TVs** (external ECP on `:8060` when *Control by mobile apps* is set to `Enabled`) and **Vizio TVs** (SmartCast local REST API on `:7345` after PIN pairing) still expose reliable local LAN control APIs, a future optional Clearway feature ("Network TV Inputs") could switch a host Roku or Vizio TV's physical HDMI ports and send TV `PowerOff` directly over Wi-Fi from a Google TV box.
