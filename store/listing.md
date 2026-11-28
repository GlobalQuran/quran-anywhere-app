# Store listing drafts (Global Quran app 1.0)

Review before pasting into App Store Connect / Google Play Console. Nothing here has been submitted.

## Shared text

**Name:** Global Quran (30 chars max on both stores)
**Subtitle (App Store, 30):** Read, listen, memorise
**Short description (Play, 80):** Read and listen to the Quran with tajweed colours. Text and audio work offline.

**Promotional text (App Store, 170):**
Read the Quran in colour-coded tajweed, listen to recitation, and save surahs, text and audio, to use offline. Free, no ads.

**Full description (4000):**
Global Quran is a calm, beautiful Quran reader for your phone, tablet and computer.

READ
- The full Arabic text in a mushaf-style page with optional tajweed colours (madd, ghunnah, qalqalah and more)
- 100+ translations and transliterations, shown verse by verse
- Four ways to read: Read, Understand (translation first), Listen and Memorise
- Day and night themes, adjustable text size

LISTEN
- Verse-by-verse recitation with repeat and loop for memorisation
- Follow along as each verse is highlighted

OFFLINE
- Save any of the 114 surahs, text and audio, to read and listen on a plane or with no signal
- See how much space the offline library uses and manage it in one place

SAVE AND SYNC (optional)
- Save verses and keep your place
- Sign in with Google, Apple or email to resume where you stopped on any device
- You never have to sign in to read

PRIVATE
- No ads. No tracking across other apps or sites
- Anonymous usage statistics only if you allow them
- Delete your account and data from inside the app

Global Quran is part of GlobalQuran.com, built and maintained since 2006.

**Keywords (App Store, 100 chars):** quran,koran,tajweed,tafsir,recitation,islam,muslim,surah,translation,memorize,hifz,arabic,offline

**Category:** Books (primary), Reference (secondary). Play: Books & Reference.
**Support URL:** https://globalquran.com
**Privacy policy URL:** https://globalquran.com/privacy
**Marketing URL:** https://globalquran.com
**Age rating:** 4+ (App Store, no objectionable content); Play: Everyone. No user-generated content, no purchases, no web browsing inside the app.
**Price:** Free, no in-app purchases.
**Copyright:** 2006-2026 GlobalQuran.com

## App Privacy (App Store "nutrition label")

Data not used to track you. Collected only if the person signs in or allows statistics:
- Contact info: email address, name (linked to identity; app functionality, account sync)
- User content: saved verses, reading position and settings (linked to identity; app functionality)
- Usage data: product interaction (anonymous analytics, only after consent; not linked to identity)
- Identifiers/diagnostics: none collected by the app itself

Tracking: No. Required-reason APIs are declared in `ios/App/App/PrivacyInfo.xcprivacy`.
Export compliance: ITSAppUsesNonExemptEncryption = false (HTTPS only).
Sign in with Apple: offered next to Google (guideline 4.8). Account deletion: in-app (Settings).

## Google Play Data safety

- Collects: email, name, saved app content (verses/place/settings), app interactions (analytics).
- Shared with third parties: analytics (Google Analytics) only after consent; nothing sold.
- Data encrypted in transit: yes. Users can request deletion: yes (in app and via the privacy page).
- Account creation: optional; account deletion available in the app.
- Target audience: 13+ is not required; content rating questionnaire answers: no violence, no sexual content, no user interaction beyond optional sign-in.

## Screenshots (in `release/screenshots/`, git-ignored)

- iphone-6.9 (1320x2868): 5 shots. ipad-13 (2064x2752): 5 shots. android-phone (1080x2400): 5 shots (light first, then dark; Read, Listen, Menu, Verse actions, Night).
- mac (2880x1800): 5 shots from `node scripts/mac-shots.mjs` (Read, Listen, surah picker, shortcuts, Night). Mac App Store build: `npm run dist:mas` (see rules/apps.md).
- In every store language (prepared 27 Nov 2026, `release/screenshots/phones/`): `node scripts/phone-shots.mjs <dir> iphone|ipad|android` and the Play feature graphic from `node scripts/play-headers.mjs <dir>`; texts from `store/phones/listing.py`. See rules/apps.md.
- Play 512x512 icon: `resources/play-store-icon-512.png`.

## Desktop

- Mac: Mac App Store build uploaded (1.0.0, `npm run dist:mas`). The direct-download `dist/Global Quran-1.0.0-universal.dmg` is not signed with Developer ID or notarised and is not the route we use.
- Windows: `dist/Global Quran Setup 1.0.0.exe` (not yet code signed, SmartScreen warns). Microsoft Store: needs Partner Center identity; `npm run dist:store-win`.
