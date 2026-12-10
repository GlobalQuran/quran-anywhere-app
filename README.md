# Global Quran app: iPhone, iPad, Android, Mac, Windows and Linux

**One app, six kinds of device.** Read the Quran in the Mushaf lettering with tajweed colours, read 100+ translations, listen verse by verse, and save surahs to use offline.

| Device | Get it |
|---|---|
| 📱 **iPhone and iPad** | [**App Store**](https://apps.apple.com/app/global-quran-read-listen/id6837541898) |
| 💻 **Mac** | [**Mac App Store**](https://apps.apple.com/app/global-quran-read-listen/id6837541898) |
| 🤖 **Android phones and tablets** | [**Google Play**](https://play.google.com/store/apps/details?id=com.globalquran.official) |
| 🪟 **Windows** | Coming soon (or [build it yourself](#for-developers)) |
| 🐧 **Linux** | Coming soon (or [build it yourself](#for-developers)) |

> **Developers, start here:** this repo is **one codebase for all six**. It wraps the web reader ([`quran-anywhere`](https://github.com/GlobalQuran/quran-anywhere)) with **Capacitor** for iPhone, iPad and Android, and **Electron** for Mac, Windows and Linux. TVs, watches and headsets are separate native apps with their own repos (see the [list at the bottom](#part-of-quran-anywhere)).

<p align="center"><img src="docs/screenshots/desktop-read.jpg" alt="The app on a Mac: Al-Fatiha in the Mushaf font with tajweed colours, the translation beside each verse" width="880"></p>

<table>
<tr>
<td width="33%" align="center"><img src="docs/screenshots/iphone-read.jpg" alt="iPhone: reading with tajweed colours" width="240"><br><sub><b>iPhone</b> · read</sub></td>
<td width="33%" align="center"><img src="docs/screenshots/iphone-listen.jpg" alt="iPhone: listening verse by verse" width="240"><br><sub><b>iPhone</b> · listen</sub></td>
<td width="33%" align="center"><img src="docs/screenshots/android-night.jpg" alt="Android: night theme" width="240"><br><sub><b>Android</b> · night</sub></td>
</tr>
<tr>
<td align="center"><img src="docs/screenshots/android-read.jpg" alt="Android: reading" width="240"><br><sub><b>Android</b> · read</sub></td>
<td align="center"><img src="docs/screenshots/android-menu.jpg" alt="Android: the surah menu" width="240"><br><sub><b>Android</b> · all 114 surahs</sub></td>
<td align="center"><img src="docs/screenshots/iphone-night.jpg" alt="iPhone: night theme" width="240"><br><sub><b>iPhone</b> · night</sub></td>
</tr>
</table>

<table>
<tr>
<td width="50%" align="center"><img src="docs/screenshots/desktop-listen.jpg" alt="Desktop: listening"><br><sub><b>Mac, Windows, Linux</b> · listen</sub></td>
<td width="50%" align="center"><img src="docs/screenshots/desktop-night.jpg" alt="Desktop: night theme"><br><sub><b>Mac, Windows, Linux</b> · night</sub></td>
</tr>
</table>

## What you get

- 📖 The full Arabic text in a Mushaf-style page, with optional tajweed colours
- 🌍 100+ translations and transliterations, verse by verse
- 🎧 Verse-by-verse recitation, with repeat for memorising
- 🧭 Four ways to read: **Read**, **Understand**, **Listen** and **Memorise**
- 📥 **Offline**: save any surah, text and audio, for a plane or no signal
- 🌗 Day and night themes, adjustable text size
- 🔄 Optional sign-in to keep your place and saved verses on all your devices
- 🆓 Free, no ads

## Get started

1. Install it from your device's store (links above).
2. Open it. It starts on Al-Fatiha. Tap the menu to pick any of the 114 surahs.
3. Tap the cloud button on a surah to save it for offline.

---

## For developers

### How it fits together

```text
quran-anywhere/          the web reader (its own repo), never edited here
        │  npm run web copies it into www/
        ▼
quran-anywhere-app/      this repo
  native/native.js       the app layer, shared by every device
  plugins/gq-store/      a small native plugin (storage, the sign-in sheet, CarPlay)
  ios/   android/        Capacitor projects
  electron/              the desktop app (Mac, Windows, Linux)
```

**Clone both repos side by side** (or set `READER_DIR` to wherever the reader is):

```bash
git clone https://github.com/GlobalQuran/quran-anywhere.git
git clone https://github.com/GlobalQuran/quran-anywhere-app.git
cd quran-anywhere-app && npm install
```

### Run and build

| Device | Command | Needs |
|---|---|---|
| iPhone / iPad | `npm run ios` (opens Xcode), or `scripts/ios-sim.sh "iPhone 17"` | Xcode |
| Android | `npm run android` (opens Android Studio) | Android Studio, JDK 21 |
| Mac, Windows, Linux | `npm run desktop` | Node |
| Installers | `npm run dist:mac`, `dist:win`, `dist:linux`, `dist:store-win` | Node, run on that OS |

App IDs: iPhone, iPad and Mac `com.globalquran.app`; Android `com.globalquran.official`.

Other commands: `npm run web` (copy the reader into `www/`), `npm run icons` (rebuild every icon and splash), `npm run ota` (make an over-the-air update bundle).

### Decisions (please don't undo without asking)

- **The app layer is `native/native.js`.** It loads before the reader, which waits until it is ready. It switches the reader into app mode: links stay inside the app, and the website's top bar and footer are hidden.
- **Offline on iPhone:** the web view has no service worker there, so `native.js` gives the reader a file-backed cache (`Library/gq-offline`, not backed up to iCloud).
- **Android keeps the reader's service worker between app updates**, so `native.js` is versioned by its content.
- **Sign-in is optional and happens in the system browser** (Google and Apple work there, and the app never sees a password). It returns a one-time code, and the device token is kept in Keychain, Android Keystore or Electron `safeStorage`. "Delete account" sits next to "Sign out", as the stores require.
- **Over-the-air updates:** web changes reach installed apps without a store release. A native change (plugins, permissions, icons) still needs a store build: bump the iOS build number and the Android `versionCode`, and raise `minShell` in `ota.json`.
- **Icons:** the logo's own slight corner curve, corners transparent and never white. iOS can't have transparency, so its icon is full-bleed dark.
- Release builds are signed with keys kept outside this repo. Text, translations and audio come from the [Global Quran API](https://docs.globalquran.com); the API key in the code only identifies the app and isn't a secret.

## Part of Quran Anywhere

The Global Quran reader on every screen: [web](https://github.com/GlobalQuran/quran-anywhere) · **phones, tablets and computers** · [Apple TV](https://github.com/GlobalQuran/quran-anywhere-apple-tv) · [Android TV](https://github.com/GlobalQuran/quran-anywhere-android-tv) · [LG TV](https://github.com/GlobalQuran/quran-anywhere-lg-tv) · [Apple Watch and Wear OS](https://github.com/GlobalQuran/quran-anywhere-watch) · [Apple Vision Pro](https://github.com/GlobalQuran/quran-anywhere-vision-pro) · [Meta Quest](https://github.com/GlobalQuran/quran-anywhere-quest-vr) · [WordPress](https://github.com/GlobalQuran/quran-anywhere-wordpress)

## License

The code is licensed under [Apache 2.0](LICENSE). The names "Global Quran" and "Quran Anywhere" and their logos are not part of that license, so if you build on this code, please give your app its own name.

The Quran text, translations, recitations and Mushaf fonts (from [Quran.com](https://quran.com)) come from their own sources and keep their own terms.
