<div align="center">

<img src="docs/logo.svg" width="100" height="100" alt="PotFlix Logo" />

# 🍿 PotFlix Multi-Platform

### Stream Movies & TV Shows Across Android, Windows & Linux
**Blazing-fast streaming, seamless server switching, rich TMDB metadata, and subtitle controls — powered by BDIX & Nagordola CDN.**

[![Android Latest](https://img.shields.io/badge/Android-v3.0.0-E50914?style=for-the-badge&logo=android&logoColor=white)](https://github.com/ReduanNurLabid/PotFlix/releases/tag/Android.v3.0.0)
[![Desktop Latest](https://img.shields.io/badge/Desktop-v2.0.0-0078D7?style=for-the-badge&logo=windows&logoColor=white)](https://github.com/ReduanNurLabid/PotFlix/releases/tag/Desktop.v2.0.0)
[![Linux Ready](https://img.shields.io/badge/Linux-x64-FCC624?style=for-the-badge&logo=linux&logoColor=black)](https://github.com/ReduanNurLabid/PotFlix/releases/tag/Desktop.v2.0.0)
[![Website](https://img.shields.io/badge/Website-GitHub_Pages-6C5CE7?style=for-the-badge&logo=githubpages&logoColor=white)](https://reduannurlabid.github.io/PotFlix/)
[![Telegram](https://img.shields.io/badge/Telegram-Community_Chat-2CA5E0?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/PotFlixx)
[![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)](LICENSE)

<br/>

### 🌐 Live Web Portal & Wi-Fi Compatibility Tester
Check if your Wi-Fi network has active peering with PotFlix BDIX & CDN streaming servers directly in your browser:  
👉 **[reduannurlabid.github.io/PotFlix](https://reduannurlabid.github.io/PotFlix/)**

---

## ⚡ 1-Click Direct Downloads

### 📱 Android (Phones, Tablets & Android TV)

| Platform / Architecture | Size | Target Devices | Direct Download |
|:---|:---|:---|:---:|
| **ARM64 (`arm64-v8a`)** | **~54 MB** | Phones & Tablets (Samsung, Xiaomi, Pixel, OnePlus) | [📥 Download APK](https://github.com/ReduanNurLabid/PotFlix/releases/download/Android.v3.0.0/potflix-arm64-v8a-release.apk) |
| **ARMv7 (`armeabi-v7a`)** | **~50 MB** | TV Boxes, Fire TV Stick, Mi Box & 32-bit Smart TVs | [📺 Download APK](https://github.com/ReduanNurLabid/PotFlix/releases/download/Android.v3.0.0/potflix-armeabi-v7a-release.apk) |
| **Universal / x86_64** | **~61 MB** | PC Emulators (BlueStacks, LDPlayer) & Chromebooks | [🌐 Download APK](https://github.com/ReduanNurLabid/PotFlix/releases/download/Android.v3.0.0/potflix-x86_64-release.apk) |

<br/>

### 🪟 Windows Desktop (10 / 11 64-bit)

| Package Format | Size | Description | Direct Download |
|:---|:---|:---|:---:|
| **Windows Setup Installer (`.exe`)** | **~97 MB** | NSIS Installer with Start Menu & Desktop shortcuts | [🪟 Download Setup](https://github.com/ReduanNurLabid/PotFlix/releases/download/Desktop.v2.0.0/PotFlix.Setup.2.0.0.exe) |
| **Windows Portable (`.exe`)** | **~97 MB** | Zero installation needed • Run straight from USB or desktop | [🚀 Download Portable](https://github.com/ReduanNurLabid/PotFlix/releases/download/Desktop.v2.0.0/PotFlix.2.0.0.exe) |

*Note: Desktop streaming requires [VLC Media Player](https://www.videolan.org/vlc/) installed on your computer.*

<br/>

### 🐧 Linux Desktop (x64)

| Package Format | Size | Compatibility | Direct Download |
|:---|:---|:---|:---:|
| **Tarball Package (`.tar.gz`)** | **~120 MB** | Ubuntu, Debian, Fedora, Arch & openSUSE | [🐧 Download .tar.gz](https://github.com/ReduanNurLabid/PotFlix/releases/download/Desktop.v2.0.0/potflix-desktop-2.0.0.tar.gz) |
| **Zip Package (`.zip`)** | **~120 MB** | All x64 Linux distributions • Extract & run `./potflix-desktop` | [📦 Download .zip](https://github.com/ReduanNurLabid/PotFlix/releases/download/Desktop.v2.0.0/potflix-desktop-2.0.0.zip) |

</div>

---

## 🚀 Key Features

| Feature | 📱 Android App | 💻 Desktop (Windows / Linux) |
|:---|:---:|:---:|
| **Playback Engine** | Hardware MediaCodec + ExoPlayer | Native VLC Media Player integration |
| **BDIX & CDN Streaming** | Nagordola CDN + DhakaFlix FTP | Nagordola CDN + DhakaFlix FTP + Local Mirrors |
| **Subtitle System** | Embedded & Online Subtitles | Full Subtitle Suite: Live offset sync, size presets, local `.srt`/`.vtt`/`.ass` loader |
| **TMDB Metadata** | High-res posters, backdrops, ratings, synopsis | High-res posters, TMDB rating, synopsis, trailers |
| **YouTube Trailers** | Seamless in-app player | Cinematic dark overlay trailer player |
| **Offline Downloads** | Built-in background download manager | Direct stream to VLC caching |
| **Series / TV Shows** | Season & episode browser | Smart grouping with auto binge-watch playlists |
| **Watchlist / Favorites** | Cloud synced / Guest storage | Filtered Movies vs. TV Shows segregation |
| **UI Aesthetics** | Modern Jetpack Compose Dark Mode | Sleek Netflix-inspired Electron dark interface |

---

## 🌟 Desktop Highlights (v2.0.0)

- **Comprehensive Subtitle Control**:
  - Live subtitle overlay with high-contrast text and responsive backdrop pill.
  - Companion subtitle auto-discovery across BDIX FTP & Nagordola CDN servers.
  - Multi-track selection with origin badges (`AUTO`, `SRT`, `LOCAL`, `EMBED`).
  - Real-time subtitle timing sync & offset stepper (`-0.5s`, `+0.5s`, `Reset`).
  - Text sizing controls (`Small`, `Normal`, `Large`, `Huge`).
  - Local subtitle file picker (`.srt`, `.vtt`, `.ass`).
- **Official Brand Icon**:
  - Multi-resolution icon for Windows (`.ico`) and Linux (`.png`) with full taskbar, window frame, and desktop shortcut integration.
- **Enhanced Watchlist (My List)**:
  - Smart media categorization isolating TV series and multi-season shows into their dedicated TV Shows section.
- **Instant VLC Integration**:
  - Direct shell integration automatically streams 1080p and 4K media directly through VLC Media Player.

---

## 📱 Android Highlights (v3.0.0)

- **Architecture Splits**: Up to 75% smaller APK downloads (~50-54 MB) tailored for specific device chipsets.
- **Hardware Acceleration**: MediaCodec GPU decoding ensures smooth playback without overheating or battery drain.
- **Guest & Auth Mode**: Immediate guest browsing with optional cloud synchronization for favorites and watch progress.
- **Download Manager**: Background downloads with pause, resume, and offline playback.
- **In-App Updater**: Automatic notifications when new versions are published.

---

## 🛠️ Building From Source

### Android Build
```bash
# Clone repository
git clone https://github.com/ReduanNurLabid/PotFlix.git
cd PotFlix

# Build split release APKs
./gradlew assembleRelease
# Output APKs will be in: app/build/outputs/apk/release/
```

### Desktop Build (Windows & Linux)
```bash
# From the potflix_windows_ref directory
cd potflix_windows_ref

# Install dependencies
npm install

# Run locally in development mode
npm start

# Build Windows installer & portable binaries
npm run build:win

# Build Linux tarball & zip archives
npm run build:linux
# Output files will be generated in: dist/
```

---

## 🤝 Community & Support

- **Telegram Community**: Join discussion, request movies, or report bugs at [t.me/PotFlixx](https://t.me/PotFlixx).
- **Issue Tracker**: File bug reports on [GitHub Issues](https://github.com/ReduanNurLabid/PotFlix/issues).

---

## 📄 License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.
*Media metadata provided by [The Movie Database (TMDB)](https://www.themoviedb.org/).*
