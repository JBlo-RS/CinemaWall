# Cinema Wall

A home-screen launcher for Fire TV (and any Android TV box) that puts your IPTV channels, films, series and apps in one place.

- **Home** – whatever's on now fills the screen, with a row of your favourite channels on now, your app dock, continue watching and recently added films
- **Live TV** – a programme guide with a muted live preview, channel groups and favourites
- **Movies / Series** – your IPTV film and series library, with episodes, seasons and resume
- **Apps** – every installed app with its real banner; pin, reorder or hide apps
- **Search** – one search across channels, what's on, films, series and apps
- **Settings** – playlist and guide addresses (paste them from your phone), four colour themes, Home button setup
- **Player** – full-screen live TV (▲▼ to change channel, OK for the channel list) and films/episodes that remember where you stopped

Works on Fire TV models running **Fire OS** (Android-based). It will **not** run on the Fire TV Stick 4K Select (2025), which runs Vega OS.

---

## 1. Get the APK (no Android tools needed)

The included GitHub Actions workflow builds the app in the cloud for free.

1. Create a **public** repository on GitHub (public, so your Fire TV can download the file without signing in).
2. Upload this folder to it:
   ```bash
   cd CinemaWall
   git init -b main
   git add .
   git commit -m "Cinema Wall"
   git remote add origin https://github.com/YOUR-NAME/cinema-wall.git
   git push -u origin main
   ```
   The `.github` folder must be included. Finder and Explorer can hide it, so use git or GitHub Desktop rather than dragging files.
3. Add your signing key (once). Builds are signed with a key that is kept in GitHub's secret store, never in the code. Make one on any computer with Java:
   ```bash
   keytool -genkeypair -storetype PKCS12 -keystore cinemawall-release.p12 -alias cinemawall \
     -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=Cinema Wall"
   base64 -w0 cinemawall-release.p12   # on a Mac: base64 -i cinemawall-release.p12
   ```
   Then in the repository open *Settings › Secrets and variables › Actions* and add four secrets: `CW_KEYSTORE_B64` (the base64 text), `CW_STORE_PASSWORD` and `CW_KEY_PASSWORD` (the password you chose), and `CW_KEY_ALIAS` (`cinemawall`). Keep `cinemawall-release.p12` and its password somewhere safe: every future update must be signed with it.
4. Open the **Actions** tab and wait for “Build APK” to go green (about 5 minutes).
5. The APK is then always at:
   `https://github.com/YOUR-NAME/cinema-wall/releases/download/latest/CinemaWall.apk`

Each push to `main` rebuilds that same link. New builds install over the old one and keep your settings.

> **Upgrading from 0.3.0 or earlier:** older builds were signed with a key that was published in this repository, so it has been replaced. The first build signed with the new key won't install over an old one: uninstall Cinema Wall first (*Settings › Applications › Manage installed applications*), then install the new APK and enter your IPTV details again. Later updates install over it as normal.

**Prefer to build it yourself?** Open the folder in Android Studio, then choose *Build › Build APK(s)*, or run `./gradlew assembleRelease`. To sign a local release build, set `CW_KEYSTORE_FILE` (path to the `.p12`), `CW_STORE_PASSWORD`, `CW_KEY_PASSWORD` and `CW_KEY_ALIAS` first; without them the release APK is left unsigned.

## 2. Install it on the Fire TV

1. On the Fire TV, go to *Settings › My Fire TV › Developer options* and allow installs from **Downloader**. If you don't see Developer options, open *About*, then click the device name seven times.
2. Open **Downloader**, enter the APK link above (or a short link to it), and install.
3. Open Cinema Wall from *Your apps*.

## 3. Add your IPTV

In Cinema Wall, go to **Settings › Live TV & guide**. The screen shows an address like `http://192.168.1.20:8765` and a 6-digit code. Open the address on your phone (on the same Wi-Fi), type the code, and paste:

- **Xtream Codes login**: the server address, username and password your provider sent you. Films and series come from the provider's library, and episodes load when you open a show. If live channels won't play, turn on *Play live channels as HLS*.
- **or an M3U playlist link**: your provider's M3U link
- **TV guide address** (optional): an XMLTV link. Leave it blank to use your provider's own guide.

Channels, films and series are sorted into your provider's categories automatically.

To trim the channel list, use **Settings › Live TV & guide › Which channels to show**. Type a country such as `UK` to keep only those channels, choose **Prefer HEVC** to show one version of each channel, and switch off individual groups under **Channel groups**. The playlist and guide refresh every 12 hours (checked whenever Cinema Wall comes to the front, and every 15 minutes while it runs), or straight away with *Refresh now*. If a refresh fails or your provider sends back an empty list, the last ones that worked are kept.

For your security the phone page never shows saved logins or playlist links: leave a box blank to keep what's saved.

## 4. Make the Home button open Cinema Wall

Fire TV always opens Amazon's home screen first. Cinema Wall uses the same accessibility trick as Projectivy to take over straight after it.

- Go to *Settings › Accessibility* on the Fire TV and turn on **Cinema Wall Home button**, or
- if it isn't listed, run this once from a computer with ADB:
  ```bash
  adb connect FIRE-TV-IP
  adb shell settings put secure enabled_accessibility_services com.cinemawall.launcher/com.cinemawall.launcher.service.HomeButtonService
  adb shell settings put secure accessibility_enabled 1
  ```

Amazon changes this behaviour in some updates. If Home stops working, the app still opens normally from *Your apps*.

## Remote shortcuts

| Where | Button | Does |
|---|---|---|
| Any channel | ≡ Menu | Add or remove a favourite |
| Any app | ≡ Menu, or hold OK | Pin, move, hide, app info |
| Watching live | ▲ ▼ | Previous / next channel |
| Watching live | OK | Channel list |
| Watching live | ◀ ▶ | Show what's on |
| Anywhere | Back | Step back towards Home |

## Project layout

```
app/src/main/java/com/cinemawall/launcher/
  data/       playlist (M3U) and guide (XMLTV) parsing, downloads, settings, installed apps, phone setup page
  ui/         theme, shared components, navigation
  ui/screens/ Home, Live TV, Movies, Series, Apps, Search, Settings, players
  service/    Home button helper and start-on-boot
```

The design was laid out on a 1280×720 grid and scales to any TV resolution.
