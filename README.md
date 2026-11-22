# Global Quran apps

The web reader (`../quran-anywhere`) in its own app for iPhone, iPad, Android, Windows, Mac and Linux. Nothing of the reader is copied by hand or edited:
`npm run web` copies it into `www/` and adds the app layer in `native/`. Quest and Apple Vision Pro are separate native projects.

| Where | How |
| --- | --- |
| iPhone / iPad | Capacitor (`ios/`), bundle id `com.globalquran.app` |
| Android | Capacitor (`android/`), JDK 21 needed for Gradle |
| Windows / Mac / Linux | Electron (`electron/`), the reader is served from `gq://app/` so the service worker and Offline library work as on the website |

## Commands
- `npm run web` sync the reader into `www/`
- `npm run ios` / `npm run android` sync and open Xcode / Android Studio; `scripts/ios-sim.sh "iPhone 17"` builds and runs in a simulator
- `npm run desktop` run the desktop app; `npm run dist:mac | dist:win | dist:linux | dist:store-win` build installers (`dist/`)
- `npm run icons` rebuild every icon and splash from `../../icon.png` (`scripts/make-icons.py`, needs Pillow)

## Decisions (do not undo without asking)
- **The app layer is `native/native.js`.** It is loaded before the reader, which waits (`type="text/gq-defer"`) until it is ready. It sets `GQ_APP`, usage statistics on (`GQ_GA`), links inside the app (`GQ_URLS`), and **no GlobalQuran.com top bar or site footer in any app** (`GQ_SITE=false`).
- **iPhone offline**: the web view has no service worker, so `native.js` gives the reader a Cache Storage backed by files in `Library/gq-offline` (not backed up), plus `plugins/gq-store` (free space, backup exclusion).
- **Android keeps the reader's service worker between app updates**, so `native.js` is versioned by content in `index.html` (`sync-web.mjs`).
- **Icons**: the logo's own slight corner curve (about 5 %), corners transparent, never white. iOS cannot have transparency, so it is full-bleed dark. Android's adaptive icon is the full art, so the phone's own shape is filled by the logo.
- **Sign-in is optional and goes through the system browser** (Google and Apple work there; the app never sees a password): login page `?mode=app` -> one-time code (PKCE) -> device token in Keychain / Android Keystore / Electron `safeStorage` -> short access tokens added to the reader's calls to the login service. Return address: `com.globalquran.app://auth` on phones, `http://127.0.0.1:<port>/callback` on desktop. The reader's `login.js` is untouched: `native.js` answers its session and sync calls and turns its sign-in pop-up into the browser. "Delete account" is added next to "Sign out" in Settings (store rule). On iPhone/iPad the sheet is Apple's `ASWebAuthenticationSession` (`GqStore.webSignIn` in `plugins/gq-store`): it shares Safari's logins and hands the code back without the "Open in Global Quran?" question; Android uses the Chrome Custom Tab, desktop the normal browser. To test the return on the simulator without a login service, point the login address at a local page that redirects to `com.globalquran.app://auth?code=..&state=..`.
- **Login service settings the apps need** (`microservices/login-auth`): migration `000018_app_tokens`, and `TRUSTED_ORIGINS` must include `gq://app`, `capacitor://localhost`, `https://localhost`.
- **Over-the-air updates**: web changes reach installed phone apps without a store release. `npm run ota` makes `ota/` (latest.json + bundle zip); deploy it with `microservices/gq-link-previews/deploy.sh` (staged into `/app-updates/` on globalquran.com). `ota.json` `minShell` is the oldest app build that may receive bundles; raise it when a native change ships. The desktop apps update the same way (`electron/ota.js`; `minDesktopShell` / `SHELL`; only installers built after it was added can update). Native changes still need a store build (bump iOS build number and Android versionCode). The Android release uses R8 to stay under the Play upload size limit.

## Testing against a local login service
Run `login-auth` and `login-frontend` locally (see their READMEs). Desktop: `GQ_DEV_QUERY='?auth=http://localhost:8000&loginurl=http://localhost:3000' GQ_AUTH_URL=http://localhost:8000 GQ_LOGIN_URL=http://localhost:3000 GQ_PRINT_LOGIN_URL=1 npm run desktop` (prints the login address instead of opening a browser).
Phones: set `localStorage["gq.dev.auth"]` / `["gq.dev.login"]` in the web view (Android needs `127.0.0.1` for the API, plus `server.cleartext` and `android.allowMixedContent` in a throw-away build; never ship those). Keychain needs a signed build (an unsigned simulator build fails with -34018).
