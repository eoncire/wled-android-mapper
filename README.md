<div align="center">

# 🎄 WLED 2D Mapper (Android)

<p align="center">
  <img src="https://github.com/eoncire/WLED-Mapper/raw/main/images/tree1.gif" alt="2D Wave Effect on Mapped LED Tree" height="400">
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="https://github.com/eoncire/WLED-Mapper/raw/main/images/tree2.gif" alt="2D Plasma Effect on Mapped LED Tree" height="400">
</p>

**100% standalone native Android camera scanner for [WLED](https://kno.wled.ge/)**

Map addressable LEDs wrapped around a Christmas tree, bush, garland, or any irregular 3D surface into a clean 2D WLED `ledmap.json` matrix directly from your Android phone — no PC or server required.

[![Build & Publish APK](https://github.com/eoncire/wled-android-mapper/actions/workflows/build-apk.yml/badge.svg)](https://github.com/eoncire/wled-android-mapper/actions/workflows/build-apk.yml)
[![Latest Release](https://img.shields.io/github/v/release/eoncire/wled-android-mapper?style=flat-square&label=Download%20APK&color=22C55E)](https://github.com/eoncire/wled-android-mapper/releases/latest)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![WLED](https://img.shields.io/badge/WLED-0.14%20%E2%80%93%200.16%2B-FF6600?style=flat-square)](https://kno.wled.ge/)

[Walkthrough](#-app-walkthrough) • [Download APK](#-download--install) • [Scan Modes](#-two-scan-modes) • [Features](#-features) • [Quick Start](#-quick-start) • [Safety & Backups](#%EF%B8%8F-safety--backups) • [Build & Test](#%EF%B8%8F-build--test)

</div>

---

## ✨ Overview

Wrapping LED strings around irregular objects like Christmas trees makes standard 2D matrix effects look scrambled. **WLED 2D Mapper** turns your Android phone into a self-contained optical LED scanner — flashing coded or sequential patterns while CameraX records every visible LED's exact 2D position, building an aspect-preserving `ledmap.json`, and deploying it straight to your WLED controller over Wi-Fi.

> Looking for the desktop / browser version? Check out the companion project **[eoncire/WLED-Mapper](https://github.com/eoncire/WLED-Mapper)**.

---

## 🎬 App Walkthrough

<p align="center">
  <img src="images/walkthrough.gif" alt="WLED 2D Mapper Android end-to-end walkthrough (2x speed)" width="300">
</p>

*Full end-to-end demo (2× speed) recorded directly on Android:*

1. **Discover & Select Controller** — Scan the local network to find WLED controllers on your LAN and add the target controller to your active working list.
2. **Reset to 1D (with Optional Backup)** — On the **Scanner** tab, the controller is detected as already configured in 2D matrix mode. Tap **Reset to 1D** to clear the existing map and switch back to 1D strip mode (with full settings backups available anytime to easily revert).
3. **Verify Live Camera & LEDs** — In the live camera preview, confirm the controller is back in 1D mode and toggle **All On / All Off** to verify framing across every physical LED.
4. **Fast Parallel Scan** — Select **Fast Parallel (Coded)** and scan the entire tree in just a few seconds while detected LED positions populate live on screen.
5. **Review, Test & Deploy** — Open the **Review & 2D** tab to run a live 2D wave test pattern, illuminate all found or unfound LEDs, selectively re-scan specific LEDs, and push `ledmap.json` + 2D matrix settings directly to the controller so 2D effects run immediately.

---

## 📲 Download & Install

Every commit to `main` automatically runs all unit & integration tests, compiles the app, and publishes a fresh APK to GitHub Releases:

1. Open [**Releases → Latest**](https://github.com/eoncire/wled-android-mapper/releases/latest) on your Android phone.
2. Download **`WLED-2D-Mapper-latest.apk`**.
3. Tap the downloaded APK to install (allow *"Install unknown apps"* for your browser/files app if prompted).

---

## ⚡ Two Scan Modes

Choose the best scanning strategy for your setup right on the **Scanner** tab:

| Mode | How It Works | Frames (300 LEDs) | Best For |
| :--- | :--- | :---: | :--- |
| **Fast Parallel (Coded)** | ChaosDisplay-inspired 4-batch interleaved differential bit-planes + parity check over **DDP (UDP 4048)** | **~64 frames (~12–16s)** | Medium & large trees/props (100–1000+ LEDs) |
| **Sequential (1-by-1)** *(default)* | Flashes 1 LED at a time with dark-frame subtraction, 3×3 smoothing & periodic dark refreshes | ~300 frames (~60–80s) | Maximum isolation, heavy diffusion, and stragglers |

> **Best of both worlds:** Run **Fast Parallel (Coded)** to map an entire tree in seconds, then tap **Re-scan Unfound Only** on the Review tab — it automatically runs just the remaining stragglers in **Sequential (1-by-1)** mode!

---

## 🌟 Features

### 🔍 Smart Discovery & Persistent Working List
* **Zero-Config Discovery:** Finds WLED controllers automatically via Android `NsdManager` (`_wled._tcp` & WLED `_http._tcp`), backed by a concurrent **`/24` LAN Sweep** fallback and manual IP/hostname entry.
* **Segment-Aware Control:** Inspects live LED counts, firmware versions (WLED `0.14` / `0.15` / `0.16+`), and active segments — scan the current segment, a specific segment, or the full physical output.
* **Saved Sessions:** Save completed scans (with scene snapshots) locally on your phone to revisit, adjust grid sizing, or redeploy anytime.

### 📸 Precision CameraX Scanner
* **Hardware Camera2 Interop Lock:** Locks Auto-Exposure (AE), Auto-White-Balance (AWB), and pauses Continuous Auto-Focus (AF) so your phone never hunts or shifts exposure in a dark room.
* **Draggable ROI Crop Box:** Drag a region of interest directly on the live camera feed to ignore reflections on walls or windows.
* **Pre-Scan Aim & Test Detect:** Flash **All On / All Off**, run **Test Detect** on a single LED to see a live differential heatmap, Peak Δ, noise floor, and SNR before scanning.
* **Fast Protocols:** Supports both WLED's **HTTP JSON API** (`/json/state`) and ultra-fast **DDP (UDP port 4048)**.

### 🔎 Unfound & Hidden LED Verification
* **Clean Omission:** LEDs hidden on the back of a tree are cleanly omitted from `ledmap.json` (empty matrix cells = `-1`) instead of distorting your 2D effects.
* **Interactive Physical Verification:**
  * Tap any unfound LED chip (or step **Prev / Next**) to blink that exact physical LED.
  * Illuminate **All Unfound** in red or compare **Found (Green) vs. Unfound (Red)**.
  * **Exclude** false wall reflections with one tap, or **Re-scan Unfound Only**.

### 🚀 2D Matrix Builder & One-Click Deploy
* **Aspect-Preserving Auto-Fit:** Suggests practical `width × height` matrix dimensions with expanding Chebyshev-ring nearest-free-cell collision resolution.
* **Interactive Preview & Live Wave Test:** Flip X/Y axes, tap any cell on the 2D matrix preview to light that physical LED, toggle the scene snapshot overlay, and run a **Live 2D Wave Test** on your tree before saving.
* **One-Click WLED Deployment:** Uploads `ledmap.json` (`ledmap1.json`–`ledmap9.json`) via explicit non-chunked `Content-Length` multipart `POST /upload` with read-back verification, configures WLED **2D Matrix (`SOMP=1`)**, waits for flash flush, reboots cleanly, activates the slot, and unfreezes Segment 0.
* **Share / Export:** Share the generated `ledmap.json` via Android's native share sheet or inspect/copy the minified JSON.

---

## 🚀 Quick Start

1. Connect your Android phone to the **same Wi-Fi** as your WLED controller.
2. Open **WLED 2D Mapper**, tap **mDNS Scan** (or **/24 Sweep** / add IP manually), and tap **Select & Open Scanner**.
3. Mount your phone steady facing the LEDs, tap **Start Camera**, tap **Lock Exp**, and optionally **Draw ROI** around your tree.
4. *(If the controller already has a `ledmap.json` or 2D mode active, tap **Reset to 1D** first so every physical LED lights up.)*
5. Choose **Fast Parallel (Coded)** or **Sequential (1-by-1)** and tap **Start Scan**.
6. On the **Review & 2D** tab, verify unfound LEDs, test with **Live 2D Wave Test**, and tap **One-Click Upload & Configure WLED**!

---

## 🛡️ Safety & Backups

* **Automatic Pre-Map Snapshots:** Before modifying WLED, the app automatically saves an **Original (Pre-Map)** backup (`cfg`, `presets.json`, live `state`, and any existing `ledmap*.json` files) locally on your phone.
* **Safe One-Click Revert:** Open the **Backups** shield icon in the top bar anytime to revert WLED — **your Wi-Fi credentials (`nw` / `ap` / `wifi`) are never touched or overwritten**.
* **Unstick / Reset to 1D:** Tap **Clear LED Map & Reset to 1D** to delete stuck `ledmap*.json` files (supports both WLED `0.14/0.15` `DELETE /edit` and WLED `0.16+` `GET /edit?func=delete`), set `SOMP=0`, wait for `/cfg.json` flash flush, reboot, and unfreeze Segment 0 across the full strip.

---

## 🛠️ Build & Test

Requires **Android SDK (API 36)** and **JDK 17+**:

```powershell
# Run JVM unit & WLED 0.15 / 0.16 MockWebServer integration tests
.\gradlew.bat testDebugUnitTest

# Build debug APK
.\gradlew.bat assembleDebug
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`
