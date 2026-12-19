<div align="center">

# WLED 2D Mapper (Android)

<p align="center">
  <img src="https://github.com/eoncire/WLED-Mapper/raw/main/images/tree1.gif" alt="2D Wave Effect on Mapped LED Tree" height="400">
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="https://github.com/eoncire/WLED-Mapper/raw/main/images/tree2.gif" alt="2D Plasma Effect on Mapped LED Tree" height="400">
</p>

Native standalone Android app (**Kotlin + Jetpack Compose + Material 3 + CameraX**) to visually map irregular 3D/2D addressable LED layouts (Christmas trees, bushes, garlands, props) into a ready-to-use WLED 2D `ledmap.json` matrix directly from your phone.

</div>

## Features

### 1. Network Discovery & Persistent Working List
- **mDNS Auto-Discovery** via Android `NsdManager` (`_wled._tcp` and WLED `_http._tcp`) with `WifiManager.MulticastLock`.
- **`/24` Deep LAN Sweep Fallback** for routers/networks that block multicast mDNS.
- **Manual IP / Hostname Entry** and locally persisted Working List & Saved Scan Sessions.

### 2. Live Camera Scanner (CameraX + Camera2 Interop)
- **Hardware Exposure / Focus / White-Balance Lock** (`Camera2CameraControl`) + screen & partial wake lock during scans.
- **Draggable ROI Crop Box** to isolate your LEDs and ignore reflections outside the target area.
- **Pre-Scan Aim & Test Detect Calibration** with live differential heatmap overlay and SNR/noise readout.
- **Two Scan Modes**:
  - **Sequential (1-by-1)** *(default)*: Illuminates one LED at a time over WLED HTTP JSON API (`/json/state`) or fast **DDP (UDP port 4048)** with Y-plane differential dark-frame subtraction, 3×3 spatial smoothing, SNR filtering, sub-pixel centroiding, and periodic dark-frame refresh every 30 LEDs.
  - **Fast Parallel (Coded)**: 4-batch interleaved differential bit-planes + parity check (inspired by ChaosDisplay) that maps hundreds of LEDs in $O(\log N)$ frames (~64 frames for 300 LEDs, ~72 frames for 1000 LEDs) over DDP.
- **Live Camera HUD** with progress, ETA, Peak Δ, and real-time detected LED dots.

### 3. Unfound / Hidden LED Verification
- Cleanly omits hidden/occluded LEDs from `ledmap.json` (empty cells = `-1`).
- Tap any unfound LED (or step **Prev / Next**) to blink it physically on WLED, **Light All Unfound** in red, compare **Found (Green) vs. Unfound (Red)**, **Exclude** false reflections, and **Re-scan Unfound Only** (automatically in 1-by-1 Sequential mode to isolate overlapping stragglers).

### 4. 2D Matrix Builder & One-Click WLED 0.15.1 Deploy
- Aspect-preserving `width × height` auto-fit with expanding Chebyshev-ring nearest-free-cell collision resolution.
- **Flip X / Flip Y**, interactive tap-to-light 2D matrix preview & scene snapshot overlay, **Live 2D Wave Test**, native **Share JSON**, and raw JSON inspector.
- **One-Click Deploy**: Uploads `ledmap.json` (`ledmap1.json`–`ledmap9.json`) via explicit non-chunked `Content-Length` multipart `POST /upload` with read-back verification, configures WLED 2D Matrix (`POST /settings/2D` with `SOMP=1`), reboots, activates the slot, and unfreezes Segment 0.

### 5. Full Settings Backups, Safe Revert & Reset to 1D
- Automatically saves an **Original (Pre-Map)** backup (`cfg`, `presets.json`, live `state`, and `ledmap*.json`) locally before modifying WLED.
- **Safe Revert** restores ledmaps, 1D/2D matrix config, and non-network settings without ever touching Wi-Fi credentials (`nw` / `ap` / `wifi`).
- One-click **Clear LED Map & Reset to 1D** (`DELETE /edit` + `SOMP=0` + reboot + unfreeze Segment 0) to unstick devices for re-scanning.

## Download APK

Every push to `main` automatically runs all unit tests, builds the Android APK via GitHub Actions, and publishes it to [**GitHub Releases**](https://github.com/eoncire/wled-android-mapper/releases/latest).

## Build & Test

Requires Android SDK (API 36) and JDK 17+:

```powershell
# Run JVM unit & WLED 0.15.1 MockWebServer integration tests
.\gradlew.bat testDebugUnitTest

# Build debug APK
.\gradlew.bat assembleDebug
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`
