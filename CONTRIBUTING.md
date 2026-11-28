# Contributing to PotFlix 🍿

Thank you for your interest in PotFlix! Whether you write code or just want PotFlix to work on **your ISP's media server**, you can help.

---

## 🌟 Why community help matters

PotFlix streams from BDIX/ISP media servers (DhakaFlix, Nagordola, and many others like CircleFTP, ICC, AmberIT, SamOnline…). These servers **only work inside their own ISP's network**. The maintainer can only test the servers reachable from their own connection, so **support for your ISP depends on someone on that network**: you.

---

## 🗺️ Ways to contribute

1. **Get your ISP's server supported**: no coding needed, see below *(most requested!)*
2. **Write the support yourself**: developer guide below
3. **Fix bugs / improve playback, subtitles and the UI** (Kotlin + Jetpack Compose)
4. **Fix TMDB matches in the app**: sign in with Google, open a title, tap the TMDB edit button and pick the right match. Your fix is shared with every PotFlix user.
5. **Help others** in the [Telegram community](https://t.me/PotFlixx)

---

## 🔌 Get your ISP's server supported (no coding)

1. Make sure you can play a video from the server in a browser or VLC **while on your ISP's network**.
2. Download [`scripts/probe-server.ps1`](scripts/probe-server.ps1) and run it on that network (Windows):
   ```powershell
   powershell -ExecutionPolicy Bypass -File probe-server.ps1 -Url "http://YOUR-SERVER-ADDRESS/"
   ```
   It reads the server's public directory pages (like a browser does), detects the server type and folder layout, checks that a sample video can be streamed, and saves `server-report.md`. It uploads nothing.
3. Open a **[🔌 Add my ISP's media server](https://github.com/ReduanNurLabid/PotFlix/issues/new?template=new-server.yml)** issue and paste the report.
4. Stay around if you can: someone on your network will be needed to **test a build** before the server goes live for everyone.

---

## 🧑‍💻 Developer guide: adding a server

### How PotFlix works (30-second version)

```
Server (h5ai / AList / …) ──scraper──▶ local library (Room DB on the phone) ──▶ UI & player
            ▲                                   ▲
            │ incremental sync                  │ bundled snapshot (assets JSON) on first run
```

- The app **does not crawl on every launch.** On first run it imports a **bundled snapshot** of the server's library (JSON in the APK), then a **sync** fetches only what changed.
- Posters and descriptions come from TMDB (stored in the snapshot, or looked up for new titles).
- **Series episodes are always listed live** when a series is opened, so new episodes need no sync.

### Server types we already support

| Type (`ServerType`) | Server software | Scraper | Example |
|---|---|---|---|
| `FTP` | HTTP directory listings (**h5ai**, Apache/nginx "Index of") | [`PotFlixScraper`](app/src/main/java/com/potflix/data/remote/PotFlixScraper.kt) (Jsoup) | DhakaFlix |
| `ALIST` | **AList** (JSON API `/api/fs/list`) | [`AListScraper`](app/src/main/java/com/potflix/data/remote/AListScraper.kt) | Nagordola |

If your server is one of these, most of the work is configuration. Anything else (Emby, Jellyfin, a custom site…) needs a new `DirectoryScraper` implementation: one method, `scrapeDirectory(url) -> List<ScrapedEntry>`.

### Step by step

**1. Register the server**: [`ServerConfig.kt`](app/src/main/java/com/potflix/data/local/preferences/ServerConfig.kt)

Add an entry to `BUILT_IN_SERVERS` (`id`, display `name`, `baseUrl`, `type`). It then appears in onboarding and Settings.

**2. Reachability**: [`ServerReachability.kt`](app/src/main/java/com/potflix/util/ServerReachability.kt)

Make the check pass **only on the ISP's network**. Careful: many BDIX servers answer `403 Forbidden` to everyone else, so "the server responded" isn't enough. Check for a real directory page or API answer.

**3. Wire the scraper in**

Search the code for `ServerType.ALIST`. Today, `MovieRepositoryImpl`, `SyncWorker` and `MovieWithDetails` pick the scraper and rewrite URLs with `if (ALIST) … else …`. A third server means extending those checks. Moving them behind a single `ContentSource` interface (one class per server) is planned. If you're adding a server, that refactor is a very welcome PR.

**4. The bundled library snapshot**: `app/src/main/assets/database/<folder>/<category>.json`

One JSON file per category. `SyncWorker` picks the folder per server (today `nagordola` for AList, `dhakaflix` otherwise; extend it to use the server `id`). Each file is a list of titles in either shape:

```jsonc
// several files/qualities (preferred)
{ "title": "Iron Man", "year": "2008", "category": "Hollywood", "posterUrl": "https://image.tmdb.org/t/p/w500/…",
  "tmdbId": 1726, "overview": "…", "rating": 7.6, "isTvSeries": false,
  "videos": [ { "name": "Iron.Man.2008.1080p.mkv", "url": "http://…/Iron.Man.2008.1080p.mkv", "quality": "1080p" } ] }

// single link (a video file for movies, the series folder for TV)
{ "title": "Dark", "year": "2017", "category": "TV Series", "posterUrl": "…", "tmdbId": 70523, "overview": "…",
  "rating": null, "url": "http://…/Dark (TV Series 2017–2020) 720p/" }
```

- `category` is free text and becomes a Home row. A category containing `Series` (or starting with `tvshows`) is treated as TV.
- Folder names are parsed as `Title (Year) quality…` and `Title (TV Series 2019–2022) …`. Collection numbering like `01 - Iron Man` is cleaned automatically ([`TitleCleaner`](app/src/main/java/com/potflix/util/TitleCleaner.kt)), and titles that really start with a number are left alone.
- The `ftp_crawler/` scripts in this repo are what produced the DhakaFlix snapshot.

**5. Keeping the library fresh**: [`DhakaFlixSync.kt`](app/src/main/java/com/potflix/worker/DhakaFlixSync.kt)

For h5ai servers, listings show each folder's **modified time**, and a folder's time changes when something inside it is added or renamed. The sync starts from a list of category **roots** and only opens folders changed since the last sync, so a typical sync is a few dozen small requests. For a new h5ai server, copy this pattern with your server's roots (`category`, `url`, movie/TV). For AList, `SyncWorker` lists folders through the API instead.

When you regenerate a bundled snapshot, move `BUNDLE_SNAPSHOT_CUTOFF` forward to the snapshot date.

**6. Test on the ISP's network**

- [ ] Onboarding shows the server as reachable **only** when on that network
- [ ] First import finishes and Home fills with titles and posters
- [ ] A movie plays, seeking works, and subtitles load if the folder has `.srt` files
- [ ] A series opens with its seasons and episodes
- [ ] *Settings → Sync* finds a newly added title
- [ ] DhakaFlix and Nagordola still work (or at least nothing changed in their code paths)

### Local setup

1. **Prerequisites:** Android Studio (recent), JDK 17, Android SDK 35. The app supports Android 7.0+ (minSdk 24).
2. **Clone the repo:**
   ```bash
   git clone https://github.com/ReduanNurLabid/PotFlix.git
   cd PotFlix
   git checkout android
   ```
3. **Build a debug APK:** outputs go to `app/build/outputs/apk/debug/`.
   ```bash
   ./gradlew assembleDebug
   ```
4. **Optional:** add your own `TMDB_API_KEY=...` to `local.properties`. A shared key is used otherwise.
5. **Google sign-in:** it won't work in *your* debug build until your debug key's SHA-1 is registered in the project's Firebase app. Use **Continue as Guest**, or send the SHA-1 from `./gradlew signingReport` to the maintainer.

**Release builds:** only the maintainer has the release signing key. CI signs releases with it from repository secrets.

---

## 📋 Pull request guidelines

1. **Branches:** `feat/<server>-support`, `fix/<what>`. Open PRs against `android`.
2. **Commits:** conventional style: `feat: add Link3 FTP server`, `fix: series episodes not sorted`.
3. **Style:** official Kotlin conventions and Compose guidelines. Keep server-specific code in server-specific places.
4. **Never commit secrets:** keystores (`*.jks`), `local.properties`, Firebase service-account JSON, API keys or ISP credentials.
5. **Real users run this app.** Don't change another server's behaviour unless you can test it, and say in the PR what you tested and on which network.

---

## 🚀 Release process (maintainer)

1. Bump `versionCode` / `versionName` in `app/build.gradle.kts`.
2. Update `update.json` (version plus `releaseNotes`). These notes become the GitHub release text, which is what the in-app update prompt shows.
3. Commit and push a tag `Android.vX.Y.Z`. CI builds the signed APKs and publishes the GitHub release.
4. Installed apps (v3.1.0+) check for updates once a day and prompt users automatically.

---

## 💬 Questions

- **[Telegram group](https://t.me/PotFlixx)**
- **[GitHub Issues](https://github.com/ReduanNurLabid/PotFlix/issues)**

Thank you for helping make PotFlix work for everyone! 🍿
