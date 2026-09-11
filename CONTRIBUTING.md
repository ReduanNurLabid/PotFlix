# Contributing to PotFlix 🍿

Thank you for your interest in contributing to PotFlix! Whether you are a developer looking to add features or an enthusiast wanting to connect your local ISP's FTP server, your help makes PotFlix better for everyone.

---

## 🌟 Philosophy: Why Open Source?

PotFlix was built to make high-speed streaming on local BDIX and regional broadband networks accessible, beautiful, and effortless. Because broadband networks in Bangladesh and other regions utilize hundreds of distinct FTP servers (DhakaFlix, CircleFTP, ICC, AmberIT, SamOnline, etc.), **no single developer can maintain scrapers for every ISP alone**.

By opening up PotFlix to community contributions, anyone can write and maintain support for their own ISP's media server while benefiting from a unified, modern streaming experience across Android and Desktop.

---

## 🗺️ Ways You Can Contribute

1. **Add Support for Your ISP's FTP Server** *(Most Requested!)*
2. **Improve Video Playback & Subtitle Handling**
3. **Enhance UI & Animations (Jetpack Compose on Android / CSS on Desktop)**
4. **Report Bugs & Server Incompatibilities**
5. **Help Other Users in the [Telegram Community](https://t.me/PotFlixx)**

---

## 🔌 Adding a New FTP Server / Scraper

The most frequent request from users is: *"Can you add support for my ISP's FTP?"*  
Here is how the server architecture is structured and how you can contribute:

### 1. Requirements for Supported Servers
To be integrated into PotFlix, an FTP or media server must:
- Be accessible over standard HTTP/HTTPS or FTP (HTTP web directories and Alist/Emby endpoints are preferred for speed).
- Provide direct video links (`.mp4`, `.mkv`, `.avi`) that can be streamed without proprietary browser DRM.
- Have a reasonably consistent folder hierarchy (e.g. `/Movies/`, `/TV Series/`, `/Animation/`).

### 2. Scraper Architecture

#### 📱 Android (`app/src/main/java/com/potflix/data/remote/`)
- Scrapers implement the server fetching interface to parse HTML directories or JSON APIs.
- Key components:
  - `ServerUrlMapper.kt`: Maps internal endpoints and handles dynamic ISP IP resolution.
  - `PotFlixScraper.kt`: Uses Jsoup / Cheerio-style DOM parsing to extract media cards (title, year, poster URL, stream URL).
  - `MovieRepositoryImpl.kt`: Aggregates scraped data and enriches it via TMDB.

#### 💻 Desktop (`potflix_windows_ref/`)
- Backend scrapers reside in `server.js` and `scraper.js`.
- Utilizes `cheerio` and `axios`/`fetch` to crawl directories and cache search indices in local JSON files.
- Companion subtitle search is handled via `/api/subtitles` in `server.js`.

### 3. Submitting a New Server
If you want your ISP's server added:
- **If you are a developer**:
  1. Fork the repository.
  2. Implement the scraper following the existing patterns (see `Nagordola` or `DhakaFlix` implementations).
  3. Test streaming in local network conditions.
  4. Submit a Pull Request with a clear description and example directory URLs.
- **If you are not a developer**:
  - Open a **[Feature Request Issue](https://github.com/ReduanNurLabid/PotFlix/issues)** with:
    - Your ISP name.
    - The server's web URL or IP address (e.g., `http://172.16.x.x` or `http://ftp.yourisp.com`).
    - Screenshots of the web directory layout.
    - Confirmation that you can stream videos from it in VLC.

---

## 🛠️ Local Development Setup

### Android App (Kotlin & Jetpack Compose)

1. **Prerequisites**:
   - Android Studio Ladybug (or newer)
   - JDK 17
   - Android SDK 35 (Minimum SDK 24 / Android 7.0+)
2. **Setup**:
   ```bash
   git clone https://github.com/ReduanNurLabid/PotFlix.git
   cd PotFlix
   git checkout android
   ```
3. **Build APK**:
   ```bash
   ./gradlew assembleRelease
   ```
   Outputs will be located in `app/build/outputs/apk/release/`.

---

### Desktop App (Electron & Node.js)

1. **Prerequisites**:
   - Node.js v18+ and npm
   - [VLC Media Player](https://www.videolan.org/vlc/) installed locally
2. **Setup**:
   ```bash
   cd potflix_windows_ref
   npm install
   ```
3. **Run in Development Mode**:
   ```bash
   npm start
   ```
4. **Package Desktop Binaries**:
   ```bash
   # Windows (NSIS Installer + Portable .exe)
   npm run build:win

   # Linux (.tar.gz + .zip)
   npm run build:linux
   ```

---

## 📋 Pull Request (PR) Guidelines

1. **Branch Naming**:
   - Feature: `feat/server-name-support` or `feat/subtitle-improvement`
   - Fix: `fix/player-aspect-ratio` or `fix/crash-on-scroll`
2. **Commit Messages**:
   - Use conventional commit style: `feat: add XYZ FTP scraper`, `fix: resolve TV shows watchlist sorting`.
3. **Code Style**:
   - **Android**: Follow official Kotlin coding conventions and Compose guidelines.
   - **Desktop**: Maintain clean, vanilla JavaScript and modular CSS in `public/index.css`.
4. **Sensitive Data**:
   - **Never commit personal API keys, passwords, or private ISP credentials.** Always use environment variables (`.env`) or config constants.

---

## 💬 Community & Questions

Need help getting started?
- Join the discussion in our **[Telegram Group](https://t.me/PotFlixx)**.
- Open a discussion or issue on **[GitHub Issues](https://github.com/ReduanNurLabid/PotFlix/issues)**.

Thank you for helping make PotFlix the best multi-platform streaming experience! 🍿
