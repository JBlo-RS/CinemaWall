# CinemaWall — Code Audit (Stage 1)

Audited commit: `379ba4f` ("Reconnect live TV only on real errors; retry films and series; crash log"), branch `claude/new-session-xkvpry`.
Audit date: 9 Dec 2026. No application code was changed. The only additions are this report and a stand-alone parser test harness in `audit/parser-tests/`, which is not part of the app build.

No real credentials, playlist URLs or provider endpoints were used. All tests use synthetic data.

---

## 1. Executive summary

CinemaWall is a compact (~5,200 lines of Kotlin), readable Jetpack Compose launcher. The parsers, Xtream URL handling and file downloads are mostly done well. Streaming JSON parsing, gzip detection, atomic `.part` → rename downloads, and a guide parser that tolerates truncated files are all good signs.

The serious problems are in **lifecycle and data-refresh logic**, not in the parsers:

1. **Full-screen live and VOD playback never pauses when the app leaves the foreground** (CW-001). Audio and streaming carry on behind other apps or while the device sleeps, using up the provider's connection limit.
2. **The private signing key and its passwords are committed to a public repository** (CW-002). Anyone can sign an APK that installs over a user's copy and reads the stored IPTV credentials.
3. **The playlist and guide never refresh while the app process stays alive**, and the guide only covers 36 hours from the time it was parsed (CW-003). The accessibility service keeps the process alive, so the guide is likely to go blank after about 1.5 days.
4. **Xtream users never load from the on-device cache at startup** (CW-004). Every start re-downloads all six catalogues. If the network isn't up yet, for example straight after boot, Xtream users get no channels until they press Refresh.
5. **A bad or failed refresh can replace working data** with an empty list (CW-005), or throw away a working guide (CW-006). Overlapping refreshes write to the same temporary files (CW-007).

Other confirmed problems:
- Every non-Latin channel name collides in guide matching, so those channels all show the same programmes (CW-008).
- The phone setup page shows the saved M3U URL (usually username and password) to anyone on the LAN and accepts cross-site form posts (CW-009).
- The live player can jump back to the channel it was opened on when the list refreshes (CW-011).
- Movies, Series and Home re-sort the whole library on every D-pad move (CW-012).

Overall: a good structure for a personal project. Reliability problems over long uptime and around refreshes matter more here than code style. None of the High items needs a large refactor to fix.

**Counts:** High 4 · Medium 8 · Low 12 · Informational 6.

---

## 2. Architecture (from the code)

| Item | Actual value (source) |
|---|---|
| Language / UI | Kotlin 2.0.21, Jetpack Compose (BOM 2024.12.01), no Leanback / tv-material (`app/build.gradle.kts`) |
| AGP / Gradle / JDK | AGP 8.7.3, Gradle wrapper 8.10.2, Java/JVM target 17 |
| SDK levels | `minSdk 22`, `targetSdk 34`, `compileSdk 35` |
| Playback | Media3 ExoPlayer 1.5.1 (+ HLS, UI); `DefaultHttpDataSource`, decoder fallback on |
| Networking | OkHttp 4.12.0 (downloads, ntfy relay); images via Coil 2.7.0 |
| Persistence | One `SharedPreferences` file (`cinemawall`) wrapped in Compose state (`Prefs.kt`); downloaded playlist, guide and Xtream JSON in `filesDir/iptv/` |
| Build variants | `debug` and `release`, **both signed with the committed keystore**, no minification, lint does not fail the build |
| Tests | None in the repository before this audit |

**Components**

```
CinemaWallApp (Application, Main-dispatcher scope)
 ├─ Prefs                 settings + favourites/resume JSON in SharedPreferences
 ├─ IptvRepository        download → parse (M3uParser | Xtream) → XmltvParser → ChannelFilter → StateFlow<IptvState>
 ├─ AppRepository         PackageManager query of LAUNCHER/LEANBACK_LAUNCHER apps, icons/banners
 └─ RemoteControl         ntfy.sh long-poll listener + status/reply publisher (phone remote)
MainActivity (singleTask, HOME + LAUNCHER + LEANBACK_LAUNCHER) → Navigator (in-memory route stack) → Compose screens
 ├─ Home, Live (guide grid + LivePreview), Movies, Series, SeriesDetail, Apps, Search, Settings
 └─ LivePlayerScreen / VodPlayerScreen (ExoPlayer created per screen)
PhoneSetupServer          raw ServerSocket on :8765, only while Settings › Live TV & guide is on screen
HomeButtonService         AccessibilityService: on Amazon-launcher window or KEYCODE_HOME → start MainActivity
BootReceiver              BOOT_COMPLETED → start MainActivity (if homeOverride)
docs/index.html           GitHub Pages phone remote; talks only to ntfy.sh
```

**Journeys traced:**
- First launch: no source, so Home shows "Add playlist".
- Phone setup: POST → `Prefs` → `refresh()`.
- M3U and Xtream load: `IptvRepository.load`.
- Guide: `XmltvParser.parse`, matched by tvg-id or normalised name.
- Live browsing, preview and player: `LiveScreen`, `LivePreview`, `LivePlayerScreen`.
- VOD, series and resume: `VodPlayerScreen`, `Prefs.saveResume`.
- Search: in-memory filters.
- Apps: `dockApps`, pin, hide and move in `Prefs`.
- Home button: accessibility events.
- Boot: `BootReceiver`.
- Back: root `BackHandler` → `Navigator.back()`. Back never leaves the app.

---

## 3. Build and test results

| What | Command | Result |
|---|---|---|
| Local Android build | `./gradlew assembleDebug assembleRelease` | **Not run.** This environment has no Android SDK. `dl.google.com` (SDK downloads) is blocked by the network policy (`CONNECT tunnel failed, response 403`). |
| CI build of the audited commit | GitHub Actions "Build APK", run `48385502154`, commit `379ba4f` | **Success** (`./gradlew --no-daemon assembleRelease`). I downloaded and read the log. Only deprecation warnings: `quadraticBezierTo` (Components.kt:178–204) and `Icons.Filled.ArrowBack` (3 files). |
| Lint | `./gradlew lint` | **Not run** (no SDK). Note that `lint { abortOnError = false; checkReleaseBuilds = false }`, and CI runs no lint. |
| Unit / instrumentation tests | — | The repository has none. Instrumentation tests are not possible without a device or emulator. |
| New parser tests (added) | `cd audit/parser-tests && gradle test` (Gradle 8.14.3, JDK 21) | **17/17 passed.** These tests compile the app's real `M3uParser.kt`, `XmltvParser.kt`, `Xtream.kt` and `Models.kt` against Robolectric's `android-all` jar (real `Uri`, `JsonReader`, `XmlPullParser`). The tests that are tagged with a finding ID assert the **current, defective** behaviour, so they pass now. After a fix, flip each assertion so it becomes the regression test. |
| Dependency vulnerability check | — | Not run (no OWASP or Gradle dependency-check plugin, and offline databases are unavailable). The library versions are recent for late 2024. No known critical CVEs come to mind for OkHttp 4.12, Media3 1.5.1 or Coil 2.7, but this was **not verified**. |

CI consistency: the workflow builds `assembleRelease` with JDK 17 and the committed keystore, the same as a local build would. It publishes to a moving `latest` pre-release on every push to `main`.

---

## 4. Findings

Confidence levels: **Confirmed** means proven by a test or by an unambiguous code path. **Likely** means the code path is clear but the effect depends on runtime conditions. **Needs device verification** means the outcome depends on Fire OS behaviour.

### High

#### CW-001 — Full-screen live and VOD players keep streaming after the app leaves the foreground
| | |
|---|---|
| Severity / Confidence | High / Confirmed in code (the exact background behaviour needs device verification) |
| Area | Playback lifecycle |
| Location | `ui/screens/PlayerScreens.kt` — `LivePlayerScreen` L202–326, `VodPlayerScreen` L495–549 |
| Problem | Neither player observes the Activity lifecycle. The player is released only when the composable leaves composition (`onDispose`). `LivePreview` (L162–185) handles `ON_STOP` correctly; the full-screen players do not. The live player also sets `C.WAKE_MODE_NETWORK`, which holds a wake lock and a Wi-Fi lock while playing. |
| Evidence | No `LifecycleEventObserver`, `pause()` or `stop()` exists in either player apart from `onDispose`. `MainActivity` has no `onStop` handling. Pressing Home does not change the route stack unless the Home-button service runs and succeeds (`MainActivity.onNewIntent`). |
| Impact | The live picture keeps playing audio behind another app in these cases: "Alexa, open Netflix", Home when the helper is off or Amazon has broken it, the long-press Home overlay, or putting the Fire TV to sleep. It uses bandwidth and a provider connection (often `max_connections = 1`, so other devices get blocked), and stops the device from sleeping fully. A VOD title also continues in the background. |
| Reproduction | Turn off "Open Cinema Wall when Home is pressed", start a live channel, press Home. Audio continues (on device). |
| Recommended fix | In both players, add a lifecycle observer. On `ON_STOP`: live → `stop()`; VOD → `save()` then `pause()`. On `ON_START`: live → `prepare()` and `play()`; VOD → stay paused. Also stop the retry loop while stopped. Consider moving live playback to a `DisposableEffect(lifecycle)` like `LivePreview` does. |
| Regression test | Compose UI test with `TestLifecycleOwner` moved to `CREATED`: assert `player.isPlaying == false` and `playbackState` is `IDLE` for live. Manual device check: Home and Alexa app-launch scenarios. |

#### CW-002 — Release signing key and passwords are public
| | |
|---|---|
| Severity / Confidence | High / Confirmed |
| Area | Security, distribution |
| Location | `app/cinemawall.keystore` (committed in `9eb50e5`); `app/build.gradle.kts` L18–25 (`storePassword/keyPassword = "cinemawall"`) |
| Problem | The repository is **public** (GitHub API: `"visibility": "public"`). It contains the only signing key (CN=Cinema Wall, RSA, valid until 2054, SHA-256 `19:28:F5:…:55:07`) and its passwords. |
| Evidence | `keytool -list -v -keystore app/cinemawall.keystore -storepass cinemawall` succeeds. |
| Impact | Anyone can build an APK with package `com.cinemawall.launcher`, sign it with this key, and give it to a user as an "update", for example through a short link in Downloader. Android installs it over the real app without a warning, and the attacker's code then reads `shared_prefs/cinemawall.xml`, which holds the Xtream password and M3U URL in plain text. |
| Reproduction | Sign any APK with this keystore and `adb install -r` it over an existing install. It installs and keeps the data. |
| Recommended fix | Generate a new key outside the repository. Store it base64-encoded with its passwords in GitHub Actions secrets, and decode it in the workflow. Delete the keystore from the repository. History rewriting is optional, because the old key must be treated as compromised either way. **Consequence:** users must uninstall once, which loses settings, before the new build installs. Say this in the README and consider adding settings export/import first. Do not change this without the owner's go-ahead. |
| Regression test | CI step that fails if `*.keystore` / `*.jks` is tracked, or if `storePassword` is a literal. |

#### CW-003 — Playlist and guide never refresh while the process is alive; the guide expires 36 h after it was parsed
| | |
|---|---|
| Severity / Confidence | High / Likely (the uptime pattern needs device verification) |
| Area | Refresh scheduling, EPG |
| Location | `data/IptvRepository.kt` `start()` L84–91 (only caller: `CinemaWallApp.onCreate` L43); `data/XmltvParser.kt` L22–24 (`to = now + 36h`, set when parsing) |
| Problem | The 12-hour staleness check runs only when the process starts. There is no timer, WorkManager job or `onResume` check. The guide keeps programmes only from −3 h to +36 h **relative to the parse time**. |
| Evidence | `grep` shows that `iptv.start()` is called only from `Application.onCreate`, and `refresh()` only from Settings and the phone page. A process with a bound accessibility service is kept alive by the system for long periods. |
| Impact | On a Fire TV that runs for days (the normal case for a launcher with the Home helper on), "On now", the guide grid and Home cards show "No guide information" for everything after about 36 h. The channel list itself also never refreshes, which matters for providers that rotate tokens. The README promises "refreshes every 12 hours". |
| Reproduction | Load a guide, keep the process alive, and advance the device clock by 40 h. The guide is empty. |
| Recommended fix | Call a `refreshIfStale()` from `MainActivity.onResume` (cheap: compares `lastRefresh`), plus a coroutine ticker in the repository, for example hourly while the app is in the foreground. Re-parse the cached guide when `now` passes the parse window, even without downloading again. |
| Regression test | Unit test using an injectable clock: after advancing 13 h, `refreshIfStale()` starts a download. After 30 h with no network, the cached guide is re-parsed. |

#### CW-004 — Xtream: on-device cache is never used at startup; offline or early boot means no channels
| | |
|---|---|
| Severity / Confidence | High / Confirmed |
| Area | Xtream, startup, offline behaviour |
| Location | `data/IptvRepository.kt` L87–89 |
| Problem | `start()` checks `playlistFile.exists()`, which is the **M3U** file (`playlist.m3u`), whatever the source type. Xtream never writes that file. So for Xtream users the cached load is skipped and `load(downloadFirst = true)` always runs. |
| Evidence | `if (playlistFile.exists()) load(downloadFirst = false)` followed by `if (!playlistFile.exists() || stale) load(downloadFirst = true)`. The Xtream cache files are `xt_*.json` (L165). |
| Impact | (a) Every app start re-downloads the account plus six catalogues, which can be tens of MB for big VOD libraries, so the launcher shows "Updating channels…" on every boot. (b) If the network or provider is unavailable at that moment, which is common straight after `BOOT_COMPLETED` while Wi-Fi associates, the download fails, the state stays empty with an error, and **Live, Movies and Series are empty until the user presses Refresh**, even though full cached JSON is on disk. (c) More provider load, and a higher chance of being rate-limited. |
| Reproduction | Xtream source, load once, put the device in airplane mode or block the server, restart the app. Expected: cached channels. Actual: "Couldn't load your channels". |
| Recommended fix | Make the cache check depend on the source: `hasCache = if (isXtream) xtFiles.all(File::exists) else playlistFile.exists()`. When a startup download fails, fall back to `load(false)`. |
| Regression test | Repository test with a fake HTTP layer that throws: given cached `xt_*.json`, `start()` publishes the cached channels. |

### Medium

#### CW-005 — A "successful" but bad refresh replaces working data with nothing
| | |
|---|---|
| Severity / Confidence | Medium / Confirmed (parser behaviour proven by tests; download path from code) |
| Area | Refresh integrity (M3U and Xtream) |
| Location | `IptvRepository.download` L203–215, `loadM3u` L149–152, `loadXtream` L166–180; `Xtream.forEachObject` L405–408 |
| Problem | Any HTTP 2xx body is written over the cached file without checks. An HTML error page, an empty body or an `#EXTM3U`-only reply parses to 0 entries (test `CW-005 HTML error page…`). An Xtream error object where an array was expected also parses to an empty list (test `CW-005 error object…`). Xtream downloads the six files one by one, so a failure part-way leaves a mix of new and old files. |
| Impact | A provider hiccup or a captive-portal page silently wipes every channel, film and series until the next good refresh, and the empty files are then also used at the next startup. |
| Recommended fix | Download to `.part`, parse it, and only rename it into place (and publish) if the result looks valid (for example `channels + movies + series > 0`, or no less than some fraction of the previous count, with the user able to confirm a large drop). For Xtream, download all six to `.part` files and commit them together. |
| Regression test | Fake server returns `200 <html>`: assert the previous state and files are kept and an error is shown. |

#### CW-006 — A failed guide download throws away the working guide; the guide also blanks during every refresh
| | |
|---|---|
| Severity / Confidence | Medium / Confirmed |
| Area | EPG |
| Location | `IptvRepository.load` L108–116 (publishes `epg = emptyMap()`), L121–129 |
| Problem | If `download(epgUrl, guideFile)` throws, the code never parses the existing `guide.xml`, so `epg` stays empty. Also, the first `publish` of every refresh clears the guide until the new guide has downloaded and parsed, which can take a minute for big XMLTV files. |
| Impact | One timeout on a 100 MB guide means a fully blank guide until the next successful refresh, and with CW-003 that can be days. Every manual refresh blanks the guide for a while. |
| Recommended fix | Keep the previous `epg` in the intermediate publish. In the guide `catch`, fall back to parsing the cached `guideFile` if it exists, and show a "guide from <time>" note. |
| Regression test | Fake guide download throws: assert that `state.epg` equals the guide parsed from the cached file. |

#### CW-007 — Overlapping refreshes: cancellation does not stop the blocking download; both write the same `.part` files
| | |
|---|---|
| Severity / Confidence | Medium / Likely |
| Area | Concurrency |
| Location | `IptvRepository.refresh` L93–97, `start` L84–91, `load` L99, `download` L208 |
| Problem | `job?.cancel()` cannot interrupt `OkHttp execute()` or `copyTo`, and `load` has no suspension points between steps. So the cancelled job carries on, writes `playlist.m3u.part` / `xt_*.json.part` at the same time as the new job, and still calls `publish()`. |
| Triggers | Editing Server, then Username, then Password in Settings (each `onSave` calls `refresh()`, L285–294). Saving from the phone during the startup refresh. Toggling HLS. Pressing "Refresh now" twice. |
| Impact | Corrupted cache files, an out-of-date result published after a newer one, wasted downloads, and errors from credentials that were only partly entered. |
| Recommended fix | Serialise loads with a `Mutex`, or use `Call.cancel()` through `suspendCancellableCoroutine` and `ensureActive()` between steps. Use a unique `.part` name per job. Debounce Settings-triggered refreshes, or refresh only when leaving the source section. |
| Regression test | Call `refresh()` twice quickly against a slow fake server: assert one publish and an intact file. |

#### CW-008 — Non-Latin channel names all match the same guide entry
| | |
|---|---|
| Severity / Confidence | Medium / Confirmed (test `CW-008 …`) |
| Area | EPG matching |
| Location | `data/XmltvParser.kt` L31–32, L58, `norm()` L94 |
| Problem | `norm()` deletes everything except `[a-z0-9]`, so Greek, Arabic, Cyrillic, CJK and symbol-only names all become `""` and land in one `byName[""]` bucket. Any guide channel whose display-name is also non-Latin is then attached to **all** of them. |
| Evidence | Test: one Greek guide channel ends up attached to two Greek channels and an Arabic one (`[c:1, c:2, c:3]`). |
| Impact | Wrong programme information across whole non-English packages. Separator entries such as `"------"` are also affected. |
| Recommended fix | Normalise with `Normalizer` (NFKD) and `\p{L}\p{N}`, and never insert or look up an empty key. Prefer tvg-id over name, and only use the name match when it is unique. |
| Regression test | Flip the assertion in `NonLatinTest` to expect only `c:1`. |

#### CW-009 — Phone setup page shows saved secrets to the LAN and accepts unauthenticated, cross-site saves
| | |
|---|---|
| Severity / Confidence | Medium / Confirmed |
| Area | Phone setup server, security |
| Location | `data/PhoneSetupServer.kt` L31 (`ServerSocket(PORT)` on all interfaces), L64–92 (POST), L132–143 (form values); started from `SettingsScreen.kt` L255–259 |
| Problem | While Settings › Live TV & guide is on screen, any device on the network can `GET http://<tv>:8765/`. The response contains the saved **M3U URL**, which for most providers includes `username=` and `password=`, plus the Xtream server and username. The Xtream password is correctly not shown. POST needs no token and no `Origin`/`Referer` check, so a web page open on any LAN device can submit a form to overwrite the source and guide. The server binds every interface (including any VPN or tunnel). |
| Impact | Credential disclosure on shared, guest or office networks, and a hijacked playlist source (for example pointing it at an attacker's stream list). The exposure window is limited to the time Settings is open. |
| Recommended fix | Show a short one-time PIN on the TV and require it in the form (or put a random token in the displayed URL). Never put the saved M3U URL into the page: show a masked hint and treat a blank field as "keep". Check `Origin` on POST. Bind to the Wi-Fi interface's address only. Add `Cache-Control: no-store`. |
| Regression test | JVM test of `handle()` with a fake socket: GET does not contain the M3U URL, and POST without the token returns 403 and leaves `Prefs` unchanged. |

#### CW-010 — Duplicate Xtream stream IDs give duplicate Compose keys, which crashes the app
| | |
|---|---|
| Severity / Confidence | Medium / Confirmed for the parser (test `CW-010 …`); whether it happens depends on the provider |
| Area | Xtream, list rendering |
| Location | `data/Xtream.kt` L306 (`id = "x:$id"`), L329, L348; used as keys in `LiveScreen.kt` L512, `HomeScreen.kt` L244, `MediaScreens.kt` L148/210, `PlayerScreens.kt` L466, `AppsAndSearch.kt` L310/322/325 |
| Problem | M3U IDs are made unique (`M3uParser.unique`), but Xtream IDs are not. Some panels list a stream twice (once per category). Lazy lists throw `IllegalArgumentException: Key "x:5" was already used`. |
| Impact | The app crashes when opening the Live guide "All" group, Movies, or the player channel list. The crash handler then shows it under About. |
| Recommended fix | De-duplicate by stream_id while parsing (keep the first one, or keep one per category with the key `x:$id:$cat`). |
| Regression test | Flip the `CW-010` test to expect distinct IDs. |

#### CW-011 — Live player jumps back to the channel it was opened on when the channel list changes
| | |
|---|---|
| Severity / Confidence | Medium / Likely |
| Area | Live playback |
| Location | `PlayerScreens.kt` L211–216 |
| Problem | `index` is `remember(list)` and is reset to `indexOfFirst { it.id == channelId }`, where `channelId` is the **route argument** (the channel first opened), not the channel being watched. When `iptv.channels` changes while the player is open (a background refresh finishing, or the startup refresh after "Start on last channel"), the player switches back to that channel. If that channel is gone, it switches to the first one. |
| Impact | Zapping is "undone" unexpectedly, and the playing channel changes for no visible reason. |
| Recommended fix | Re-locate by the current channel: `remember(list) { list.indexOfFirst { it.id == (currentChannelId ?: channelId) } }`, where the current ID is held in a `rememberSaveable`. |
| Regression test | Compose test: open A, step to B, publish a new list. Assert the playing channel is still B. |

#### CW-012 — Whole-library sorts and lookups on every D-pad move
| | |
|---|---|
| Severity / Confidence | Medium / Likely (measure on a Fire TV Stick) |
| Area | Performance |
| Location | `MediaScreens.kt` L106–112 and L165–171 (sort + `focusedIdx` read in the same scope); `HomeScreen.kt` L121–128 (`favs` O(F×N), `resumeList()` JSON parse, `movies.sortedByDescending`, and `heroId` read in the body); `LiveScreen.kt` L99–125 (`groups`, `channelsIn`, `favs` recomputed when `selChannel` changes) |
| Problem | The focus callbacks write state (`focusedIdx`, `heroId`, `selChannel`) that is read in the same composable that sorts and filters the whole catalogue, so every focus move redoes O(N log N) work on the main thread. `IptvState.channel(id)` is a linear scan. |
| Impact | Noticeable input lag with tens of thousands of VOD items on low-end sticks (the git history already mentions a "navigation lag fix"). |
| Recommended fix | Wrap the derived lists in `remember(iptv.movies, group) { … }`. Precompute an `id → Channel` map in `IptvState`. Move the banner into a child composable that alone reads `focusedIdx` / `heroId`. |
| Regression test | Compose recomposition-count test, or a macrobenchmark scrolling Movies with 50k items. |

### Low

| ID | Area / Location | Problem → Impact | Evidence / Confidence | Recommended fix · Regression test |
|---|---|---|---|---|
| **CW-013** | Audio · `PlayerScreens.kt` `buildPlayer` L96–108 | No `setAudioAttributes(..., handleAudioFocus = true)` and no `MediaSession`, so there is no audio-focus handling and Alexa/transport commands cannot reach the player. Audio can overlap other apps. | Confirmed (not present) | Set audio attributes with focus handling and add a Media3 `MediaSession`. · Instrumented test that requesting focus elsewhere pauses playback. |
| **CW-014** | Phone remote · `RemoteControl.kt` L217–220 | `readTimeout(0)` on the ntfy stream, so a half-open TCP connection (NAT timeout, Wi-Fi roam) is never detected. The remote stops responding while Settings shows "Ready". | Likely | Use `readTimeout(~90 s)` (ntfy sends keepalives about every 45 s) so the loop reconnects. · Fake server that stops sending: assert a reconnect within 2 min. |
| **CW-015** | EPG times · `XmltvParser.parseTime` L104–115 | An offset with no space (`20240101120000+0100`) is ignored and treated as UTC, so times are off by the offset. | Confirmed (test `CW-015`) | Take the rest of the value after the 14 digits and trim it, with or without a space. · Flip the test. |
| **CW-016** | M3U · `M3uParser.parse` L237–240 | A UTF-8 BOM before `#EXTM3U` is not stripped, so the header `url-tvg` is lost and no automatic guide is used. | Confirmed (test `CW-016`) | `raw.trim().removePrefix("﻿")`. · Flip the test. |
| **CW-017** | M3U · `attrRegex` L209 | Unquoted attributes (`tvg-id=bbc1.uk group-title=News`) are ignored, so there is no tvg-id or group. | Confirmed (test) | Also accept `key=value` up to whitespace or comma. · Flip the test. |
| **CW-018** | M3U classification · L308–316 | A live group containing "movie", "film" or "vod" (for example "UK \| Sky Movies") is treated as films, so live channels disappear from Live TV. | Confirmed (test) | Prefer URL shape (`/live/`, `.ts`, `.m3u8`, no file extension usually means live) before group keywords. · Flip the test. |
| **CW-019** | Resume · `Prefs.saveResume`, `HomeScreen.kt` L288, `MediaScreens.kt` L223–230, `M3uParser` L335 | Continue Watching stores and replays the full stream URL (with credentials). After a password change or token rotation, every resume item fails. M3U film IDs are `m:<url>`, so resume positions are lost when URLs rotate. Credentials are also duplicated in prefs. | Confirmed (code) | Store the item ID and look the URL up in the current library when playing. · Unit test: after changing credentials, resume plays the new URL. |
| **CW-020** | Backup · `AndroidManifest.xml` `allowBackup="true"` | Fire OS 7/8 (Android 9/11) allows `adb backup`, and ADB debugging is commonly left on for sideloading, so the plain-text credentials can be extracted. | Confirmed (config) | `allowBackup="false"` or backup rules that exclude `shared_prefs/cinemawall.xml`. · Manifest check in CI. |
| **CW-021** | Exported activity · `MainActivity.handleRemote` L26–47 | Any installed app can send `vod_url` / `play_channel` extras, which plays an arbitrary URL and adds it to Continue Watching. | Confirmed (code) | Accept remote extras only from an internal, non-exported trampoline or a `PendingIntent`. · Intent test from another UID is ignored. |
| **CW-022** | Remote keys · `PlayerScreens.kt` L351–352 | `CHANNEL_UP` goes to the previous (lower-numbered) channel, the opposite of TV convention. Held ▲/▼ key repeats start a new stream connection on every repeat (no debounce, unlike the preview's 800 ms). | Confirmed (code) | Map `CHANNEL_UP` to `+1`. Debounce `load()` by about 300 ms and show the banner immediately. · Key-event test. |
| **CW-023** | Menu key · `Components.kt` L97–103, `PlayerScreens.kt` L357 | Menu toggles on every `KeyDown`, including auto-repeat, so holding ≡ flips a favourite on and off many times. | Confirmed (code) | Ignore `repeatCount > 0`. · Key-event test. |
| **CW-024** | Setup server robustness · `PhoneSetupServer.kt` L27–48, L72–75 | `server` is assigned inside the thread, so a quick `start()`→`stop()` (focus moving across the Settings side menu) can leave the socket listening after Settings is closed. A bind failure (port in use) is swallowed while the address is still displayed. A malformed `%` closes the connection with no reply. "Saved" is reported without checking the values. | Likely | Bind on the calling thread (or use an `AtomicReference` and close it after accept), show bind errors, return 400 on bad input, and check URL shapes. · JVM test for a start/stop loop. |

### Informational

| ID | Topic | Detail |
|---|---|---|
| **CW-025** | Home-button service (`service/HomeButtonService.kt`) | The manifest setup is correct (`BIND_ACCESSIBILITY_SERVICE`, `canRetrieveWindowContent=false`, events limited to window-state). Points to check on a device: (1) whether Fire OS delivers `KEYCODE_HOME` to `onKeyEvent` at all (often it does not); the window-state path is what really works. (2) Any crash of Cinema Wall on start-up turns every Amazon-home appearance into a relaunch loop. Consider a "crashed N times in 60 s → stop overriding" safety switch. (3) `isHomeServiceEnabled` reads only `enabled_accessibility_services`, not `accessibility_enabled`. (4) The package list (`com.amazon.tv.launcher`, `com.amazon.firebat`, …) may change with Fire OS updates. Nothing here can guarantee interception, which the README already says. Vega OS is correctly described as unsupported. |
| **CW-026** | Background activity starts | `BootReceiver` and `RemoteControl.open` call `startActivity` from the background. On Android 10+ (Fire OS 8) this is normally blocked unless an exemption applies, for example the bound accessibility service. Expect boot auto-launch and the phone remote "bring to front" to work only while the Home helper is on. Needs device verification. |
| **CW-027** | Unbounded downloads | `download()` has no size limit, so a misbehaving endpoint can fill the storage. A cap (for example 500 MB) and a free-space check are cheap. |
| **CW-028** | Thread safety | `episodeCache` is a plain `HashMap` used from Main and IO threads. `applyFilters` reads `raw` and can overwrite a newer publish (small window). `Prefs` state is written from IO (`lastRefresh`). This is fine in practice but worth tidying when fixing CW-007. |
| **CW-029** | Scaling and text size | `Navigation.kt` L96 forces `fontScale = 1f`, so the user's text-size setting is ignored. The 1280-wide grid scaling itself is sound for 720p, 1080p and 4K. Overscan: 48 dp horizontal and 32 dp vertical padding is within typical TV safe areas. |
| **CW-030** | Engineering hygiene | No tests in the app module. Lint never fails the build and is not run in CI. `isMinifyEnabled = false`. Five deprecation warnings. The `User-Agent` says `CinemaWall/0.1` while the app is 0.3.0. |

---

## 5. What appears sound (inspection plus tests)

- **Xtream URL building:** credentials and paths are `Uri.encode`d. The server is normalised from pasted `player_api.php` / `get.php` URLs. Tested with spaces, `&`, `/` and `#`.
- **Xtream account checks:** `auth`, `status` (expired or banned) and expiry are reported clearly (tested). Big lists are parsed as streams with `JsonReader`, not loaded into memory.
- **Downloads:** written to `.part` and then renamed, so a cut-off transfer never replaces the cached file. Gzip is detected by magic bytes for both the playlist and the guide.
- **XMLTV:** streaming pull parser, off the main thread. A truncated file keeps what was read (tested). Duplicate starts are removed (tested). Only a −3 h…+36 h window is kept in memory. Standard `"YYYYMMDDhhmmss +zzzz"` times are correct (tested).
- **M3U:** CRLF, commas in names and `#EXTGRP` are handled (tested). Unique IDs for duplicate names (tested).
- **Live reconnect:** retries only on a real error or ended stream, with back-off (5/10/20/30/60 s). `BEHIND_LIVE_WINDOW` jumps back to live. VOD retries up to 5 times from the same position.
- **Preview lifecycle:** `LivePreview` stops on `ON_STOP`, waits 800 ms before tuning, and releases on dispose. Only one player exists at a time, because routes are swapped by `key(r)`.
- **Phone remote:** 16-character `SecureRandom` code (about 79 bits). The code is in the URL fragment, so GitHub never sees it. The phone page uses `textContent` throughout (no XSS from channel names). No stream URLs or credentials pass through ntfy. The feature is off by default and disclosed in the UI.
- **Installed apps:** `<queries>` for LAUNCHER/LEANBACK, banner fallback to the application banner, list reloaded on every resume (so removed or updated apps disappear), and the launch intent falls back to `getLaunchIntentForPackage`.
- **Logging:** nothing is written to logcat. The crash file is local only.
- **Back:** consistent. Back steps towards Home, from the player goes to the guide on that channel, and overlays close first.

## 6. Not verified (needs hardware, an emulator or a provider)

- APK build, lint and instrumentation tests in this environment (no SDK, network policy).
- Real Fire OS 6/7/8 behaviour: Home-key delivery, Amazon launcher package names, background-start rules, sleep/CEC behaviour (CW-001, CW-003, CW-025, CW-026).
- D-pad focus order, focus traps and restoring focus after dialogs. These were reviewed in code; `AutoFocus` and `RowFocus` look reasonable, but the real feel needs a remote.
- Real providers: Xtream duplicate IDs (CW-010), stream formats, HLS-vs-TS behaviour, how large catalogues perform (CW-012), whether redirects keep the `User-Agent`.
- Text readability and layout at 720p, 1080p and 4K, and long-name clipping on screen.
- Dependency CVE scan.

## 7. Recommended fix order

1. **CW-002** signing key: decide first, because it decides whether users must reinstall. If so, combine it with a settings export.
2. **CW-001** players stop in the background.
3. **CW-004** Xtream cache at startup, plus offline fallback.
4. **CW-003** staleness checks on resume and a periodic refresh, plus re-parsing the guide when its window runs out.
5. **CW-005 / CW-006 / CW-007** refresh integrity. One change to `IptvRepository`: a mutex, parse before replacing, keep the old guide.
6. **CW-010** de-duplicate Xtream IDs (crash).
7. **CW-009** PIN/token on the setup page and no secret echo.
8. **CW-008, CW-011, CW-012.**
9. Low items, starting with the one-line parser fixes (CW-015/016/017), then CW-013, CW-014 and CW-022/023.

## 8. Worthwhile improvements (not defects)

- Add a `test` source set to `app/` and move the parser tests from `audit/parser-tests` into it. Run `test` and `lint` in CI.
- Show the time of the last successful refresh separately from "status", so stale data is visible.
- Settings export/import through the phone page (also softens a key rotation).
- Memoised `IptvState` indices (`byId`, `byGroup`, sorted VOD) built once per publish.
- Media3 `MediaSession` for Alexa voice control ("Alexa, pause").

---

## 9. Stage 2 — change log

Fixes applied on `claude/new-session-xkvpry`. CW-002 (signing key) is **not** done yet; it needs the owner's decision (see below).

| Finding | Fix | Files |
|---|---|---|
| CW-001 | Live player stops streaming on `ON_STOP` and retunes on `ON_START`; VOD saves its position and pauses (and stays paused on return). The retry loop is paused while in the background. | `ui/screens/PlayerScreens.kt` |
| CW-003 | `refreshIfStale()` runs on every `MainActivity.onResume` and every 15 min while the app runs. It downloads again after 12 h, and re-reads the saved guide after 12 h so "on now" never runs off the end of its 36 h window. | `data/IptvRepository.kt`, `data/RefreshRules.kt`, `MainActivity.kt` |
| CW-004 | The cache check depends on the source (the six `xt_*.json` files for Xtream). Each cache carries a `.src` stamp naming the account it came from, so a different account's files are never shown. Files from older versions without a stamp are adopted. | `data/IptvRepository.kt` |
| CW-005 | Downloads go to a unique `.part` file, are parsed, and only replace the saved copy if they contain channels, films or series. Xtream downloads all six lists before replacing any of them. The error says the last working lists are still shown. | `data/IptvRepository.kt`, `data/RefreshRules.kt` |
| CW-006 | The previous guide stays visible while refreshing. A failed or empty guide download falls back to the saved guide for the same address. | `data/IptvRepository.kt` |
| CW-007 | One load at a time (`Mutex`). Starting a new load cancels the old job **and** its HTTP call. A cancelled load publishes nothing. `.part` names are unique. | `data/IptvRepository.kt` |
| CW-008 | Name matching keeps letters and digits of every script (NFKD, accents removed), never uses an empty key, and is only used when no tvg-id matches. | `data/XmltvParser.kt` |
| CW-009 | Saving needs a 6-digit code shown on the TV (it changes after 5 wrong tries). The page never contains saved logins or links (blank boxes keep the saved value; a tick box clears the guide address). Cross-origin POSTs are refused. The server binds only to the Wi-Fi/Ethernet address. Responses send `no-store`, `no-referrer` and `DENY` framing headers. | `data/PhoneSetupServer.kt`, `data/SetupForm.kt`, `ui/screens/SettingsScreen.kt`, `README.md` |
| CW-010 | Xtream live, film and series lists drop repeated ids. | `data/Xtream.kt` |
| CW-011 | The live player stays on the channel being watched when the list changes. | `ui/screens/PlayerScreens.kt` |
| CW-012 | Derived lists are `remember`ed by their inputs (Movies, Series, Home, Live). `IptvState.channel()` uses a map. The resume list is parsed once per change. | `ui/screens/*.kt`, `data/IptvRepository.kt`, `data/Prefs.kt` |
| CW-013 | Full-screen players take audio focus (previews don't). A Media3 `MediaSession` lets Alexa and the remote's transport keys reach the player. **New dependency:** `androidx.media3:media3-session:1.5.1` (same version as the other Media3 libraries). | `ui/screens/PlayerScreens.kt`, `app/build.gradle.kts` |
| CW-014 | The phone-remote stream has a 90 s read timeout, so a dead connection reconnects. | `data/RemoteControl.kt` |
| CW-015 | XMLTV offsets work with or without a space, with a colon, or as `Z`. | `data/XmltvParser.kt` |
| CW-016 / 017 | BOM stripped. Unquoted attributes read. The name is split at the first comma outside quotes. | `data/M3uParser.kt` |
| CW-018 | Live-looking addresses (`/live/`, `.ts`, `.m3u8`, bare stream number) stay live whatever the group is called. | `data/M3uParser.kt` |
| CW-019 | Continue watching plays the library's current link, or an Xtream link rebuilt with today's login. Episodes are keyed by series and number (old keys still match, and old progress is picked up). M3U film ids no longer include the address. **One-time effect:** M3U films opened from the library start from the beginning once (old resume entries still play from Continue watching). | `data/Models.kt`, `data/Prefs.kt`, `data/Xtream.kt`, `data/M3uParser.kt`, `ui/screens/MediaScreens.kt`, `ui/screens/PlayerScreens.kt`, `data/RemoteControl.kt` |
| CW-020 | `android:allowBackup="false"`. | `AndroidManifest.xml` |
| CW-021 | Playback instructions to `MainActivity` need a per-run in-app token. They are no longer replayed when the activity is re-created. | `MainActivity.kt`, `data/RemoteControl.kt` |
| CW-022 | Channel + / − go to the next / previous number. Zapping is tuned 350 ms after the last press (the banner updates at once). | `ui/screens/PlayerScreens.kt` |
| CW-023 | Menu acts once per press, everywhere. | `ui/Components.kt`, `ui/screens/PlayerScreens.kt` |
| CW-024 | Race-free start/stop, a visible message if the port is busy, 400/403/404/413 replies, and addresses checked before saving. | `data/PhoneSetupServer.kt`, `data/SetupForm.kt` |
| CW-025 | The Home helper and boot launch stand down after 3 crashes in 2 min. The "enabled" check also reads `accessibility_enabled`. Crash reports are redacted. | `data/CrashGuard.kt`, `service/HomeButtonService.kt`, `CinemaWallApp.kt`, `ui/screens/SettingsScreen.kt` |
| CW-027 | Downloads are capped at 1 GiB. | `data/IptvRepository.kt` |
| CW-028 | `ConcurrentHashMap` for episodes. Publishing and filtering share one lock. | `data/IptvRepository.kt` |
| CW-030 | No compiler warnings (deprecated `quadraticBezierTo` and `ArrowBack` replaced). The `User-Agent` follows the app version. CI runs the tests before building. | `ui/Components.kt`, `ui/screens/*.kt`, `.github/workflows/build.yml` |

**Not changed:** CW-026 (Android background-start rules; nothing to fix in code) and CW-029 (honouring the system font scale could clip fixed-height controls; left as a design decision).

**Verification:**
- `./gradlew -p audit/parser-tests test`: 35/35 pass (locally and in CI).
- GitHub Actions "Build APK" via `workflow_dispatch` on this branch: tests and `assembleRelease` **succeeded** with no compiler warnings.
- Not verified: on-device behaviour (background playback, Home helper, media session with Alexa, focus), real providers, and lint. These still need a Fire TV.

**Persisted data:** no formats were removed. New files sit next to the cache (`*.src` stamps). New preference file: `cinemawall_crashes`. Episode resume and last-episode keys use a new form, and the old form is still read.

**CW-002 (done in code, owner action needed):** the old keystore was removed from the repository and the build no longer has passwords in it. Release builds are signed from four Actions secrets (`CW_KEYSTORE_B64`, `CW_STORE_PASSWORD`, `CW_KEY_PASSWORD`, `CW_KEY_ALIAS`). Builds of `main` and `v*` tags fail with a clear error until the secrets exist; other branches build an unsigned APK so CI still checks compilation. A new 4096-bit key was generated outside the repository and given to the owner; the proxy in the audit environment does not allow writing Actions secrets, so the owner adds them. The old key stays in git history and must be treated as compromised. **Consequence:** existing installs must uninstall once (settings are lost); the README says so. Debug builds now use the standard per-machine debug key.
