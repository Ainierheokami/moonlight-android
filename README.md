# 🎮 Moonlight Android - AinierHeokami Premium Edition

> [🇨🇳 简体中文](README-zh.md) | 🇬🇧 English

[![Android Platform](https://img.shields.io/badge/Platform-Android_5.0%2B-brightgreen.svg?style=flat-square)](https://developer.android.com)
[![Gradle Build](https://img.shields.io/badge/Gradle-9.4.1-blue.svg?style=flat-square)](https://gradle.org)
[![NDK Version](https://img.shields.io/badge/NDK-28.2-orange.svg?style=flat-square)](https://developer.android.com/ndk)
[![License](https://img.shields.io/badge/License-GPL_v3-red.svg?style=flat-square)](LICENSE.txt)

> **✨ AinierHeokami Premium Edition**: A deeply refactored and highly extended game streaming client built upon the official Moonlight Android codebase. Tailored for power users and enthusiasts, it integrates minimalist performance overlays, advanced OSK macros with custom keymapping, intuitive haptic hold-to-disconnect transitions, and robust system-level backup & recovery. Experience a butter-smooth, deeply customizable cloud gaming journey.

---

## 📥 Download

*   **[Stable](https://github.com/Ainierheokami/moonlight-android/releases/latest)**: recommended for everyday use.
*   **[Pre-release](https://github.com/Ainierheokami/moonlight-android/releases)**: marked Pre-release; new features earlier, with less testing.

Get the `release` APK for normal use. The `debug` APK is for troubleshooting and can be installed next to it. The app checks for updates in Settings, where you can follow stable or pre-release builds (since 12.1-heokami-20261222.1435). If GitHub is slow for you, "Download source" offers free third-party accelerators; every download is checked [Testing].

---

## 🚀 Key Features

**[Foundation]** features need [Foundation Sunshine](https://github.com/AlkaidLab/foundation-sunshine) on the host. **[Testing]** features are only in pre-release builds for now.

### 🖥️ Multiple Displays
*   **Switch the streamed display** [Foundation]: move to another monitor of the host, or a virtual display, while streaming.
*   **Display switch buttons** [Foundation] [Testing]: give a virtual keyboard button a "switch streamed display" step: ask each time, next display, or one fixed display.
*   **Automatic bitrate** [Foundation] [Testing]: lowers the bitrate while the network is bad and raises it again afterwards. Off by default.
*   **Hide the host's physical screens** [Foundation] [Testing]: turn them off or show a privacy picture while streaming. Needs Foundation Sunshine 2026.12 or later on Windows.
*   **Display scaling (DPI)** [Foundation]: adjust the host display's DPI from the phone, saved per host.

### ⌨️ Virtual Keyboard, Macros & Hotkeys
*   **Visual editor**: drag to move, drag a corner to resize, preview the look live, and group buttons to show or hide them together.
*   **Macros**: arrange keys, combinations, delays and controls on a timeline, and drag to reorder.
*   **Several layouts**: tie a layout to a computer or a game; long-press either one to choose it [Testing].
*   **Floating keyboard and mouse**: the floating mouse has adjustable opacity and width [Testing].
*   **Custom hotkeys**: send them with one tap from the stream menu.

### 🔗 Connection & Network
*   **Automatic reconnect**: retries after a drop, and tries the computer's other addresses when the current one does not answer, for example after moving from Wi-Fi to mobile data.
*   **Connection screen** [Testing]: progress, current stage, retry countdown and cancel. Without a network it waits, and reconnects as soon as one is back.
*   **EasyTier networking**: built in, so you can reach your host from anywhere without using the system VPN.
*   **Routes page**: see the host's addresses and pin the one to use.

### 🌙 Background Streaming
*   **Stay connected**: the stream keeps running in the background and can keep playing sound.
*   **Power saving**: pauses decoding while the picture is hidden and asks supported hosts for a lower bitrate.
*   **Disconnect timers**: separate timers for the background and for no input.

### 🎙️ Audio, Microphone & Gamepads
*   **Microphone** [Foundation]: send the phone's microphone to the host, with mute and a level indicator. Muting releases the microphone for calls and voice input [Testing].
*   **Audio buffering** [Testing]: low latency, balanced or smooth, to suit the device or external display.
*   **DualSense** [Foundation]: report the gamepad as a DualSense, with its light effects.

### 📋 Clipboard & Files
*   **Clipboard sync** [Foundation]: text and images between phone and host.
*   **File transfer** [Foundation]: send files both ways.

### 🌈 HDR
*   **HDR formats** [Foundation] [Testing]: HDR10+, Dolby Vision, HLG and HDR Vivid besides HDR10, chosen automatically or by hand. Needs an HDR screen; the performance overlay shows the format in use.

### 📊 Performance Overlay & Stream Menu
*   **Performance overlay**: frame rate, bitrate, latency and more, with content and style set by templates.
*   **Stream menu**: change bitrate, volume and touch mode, switch the virtual gamepad and keyboard, and save or apply presets while streaming.
*   **Hold to disconnect**: vibration and a colour transition guard against accidental exits.
*   **Touch test**: see how touches and gestures are recognized on the real stream screen.

### 💾 Backup & Restore
*   **Full backup**: export settings, the host list, keyboard layouts and hotkeys to one file.
*   **Restore on another device**: pairing credentials can be protected with a password and moved to a new phone.

---

## ⚡ Quick Start (Build)

How the repositories fit together (this fork, the `moonlight-common-c` submodule, EasyTier, releases): [.docs/00-仓库与依赖关系.md](.docs/00-仓库与依赖关系.md) (Chinese).

A fresh clone builds directly; nothing outside the repository is required except the Android SDK.

### Prerequisites
1.  **JDK 17 or newer** (Android Studio's bundled JBR works).
2.  **Android SDK** with `compileSdk 36.1`. Gradle (AGP 9.2) installs NDK `28.2.13676358` and the build tools on first build once the SDK licenses are accepted.
3.  `sdk.dir` in `local.properties`, or `ANDROID_HOME` set (Android Studio writes `local.properties` for you).

### Steps
1.  **Clone with submodules** (`moonlight-common-c` comes from this fork, not upstream):
    ```bash
    git clone --recursive https://github.com/Ainierheokami/moonlight-android.git
    cd moonlight-android
    # existing clone: git submodule sync --recursive && git submodule update --init --recursive
    ```
2.  **Fetch the EasyTier library** (optional, recommended). `libheokami_easytier.so` is not in git; this downloads the prebuilt one that matches your commit:
    *   Linux / macOS: `scripts/fetch-easytier.sh`
    *   Windows: `powershell -ExecutionPolicy Bypass -File scripts\fetch-easytier.ps1`

    Without it the app still builds and streams; only EasyTier networking is unavailable. To compile it yourself, see `native/easytier-bridge/build.sh`.
3.  **Build** (non-root flavor):
    *   Linux / macOS: `./gradlew assembleNonRootDebug` (or `assembleNonRootRelease`)
    *   Windows: `.\gradlew.bat assembleNonRootDebug`

    APKs are written to `app/build/outputs/apk/nonRoot/<debug|release>/`.

### Release signing (optional)
Release builds use your key when these environment variables are set, and the debug key otherwise:
`MOONLIGHT_RELEASE_STORE_FILE`, `MOONLIGHT_RELEASE_STORE_PASSWORD`, `MOONLIGHT_RELEASE_KEY_ALIAS`, `MOONLIGHT_RELEASE_KEY_PASSWORD`.
Keep the same key between builds, or hosts will need to be paired again.

---

## 👥 Credits

*   **Project Tailoring & Refactoring**: [ainierheokami](https://github.com/ainierheokami)
*   **Official Upstream Client**: [Moonlight Stream Team](https://github.com/moonlight-stream)
*   **Classic GameMenu Reference**: [kmreisi](https://github.com/kmreisi/limelight-android)
*   **Foundation Sunshine host**: [AlkaidLab/foundation-sunshine](https://github.com/AlkaidLab/foundation-sunshine)
*   **Built-in networking**: [EasyTier](https://github.com/EasyTier/EasyTier)

---

> **⚠️ Disclaimer**: This premium edition client is developed strictly for personal learning, communication, and research on cloud game streaming technologies. Please use it reasonably under local laws and regulations.
