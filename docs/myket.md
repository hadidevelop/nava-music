# Aviko Beat on Myket (مایکت)

Checklist for publishing «اویکو بیت» / Aviko Beat on Myket, the Iranian
Android store. Rules checked against Myket's documentation in December 2026
(https://myket.ir/docs/en/publishing-rules/ and
https://myket.ir/docs/en/publishing-guide/).

## Package

| Item | Value |
|---|---|
| Package name | `com.navamusic.app` (unchanged since 1.0, so installs from GitHub update in place) |
| APK to upload | `Aviko-Beat-<version>-myket.apk` from the GitHub release (the `myket` build, universal: armeabi-v7a, arm64-v8a, x86_64) |
| Signing | The same private release key as every earlier version (certificate SHA-256 `53018395…ef36`). Never an AOSP test key: Myket rejects those. v2 and v3 signatures, no v1 (minSdk 24). |
| minSdk / targetSdk | 24 / 37 (Myket requires target 34 or higher since Aban 1405) |
| versionCode | Must grow with every upload; Myket and GitHub builds share the numbers |
| In-app updates | The `myket` build never downloads an APK. An update prompt (soft or forced) opens `myket://details?id=com.navamusic.app`, or https://myket.ir/app/com.navamusic.app when Myket is not installed. Its versions come from `update.myket` in `catalog/app-config.json` (see below), so it only asks for a version Myket has actually published. |
| Payments | None (free app, no Myket billing) |

Myket also accepts several APKs in one release (one per ABI); the universal
APK is enough and keeps uploads simple. Every APK of one app must have the
same package name and signing key.

### Update settings for the Myket build

In `catalog/app-config.json`:

```json
"update": {
  "latestVersionCode": 6, "minVersionCode": 0, "apkUrl": "https://github.com/…/Aviko-Beat-1.5.0-universal-release.apk",
  "myket": { "latestVersionCode": 5, "minVersionCode": 0 }
}
```

Set `update.myket` only after Myket has approved and published that version.
Without it the Myket build shows no update prompt. A message link
`nava://update` opens the right place for each build (APK for GitHub, the
Myket page for Myket); a message link to a release `.apk` is sent to Myket in
the Myket build.

## Store page

- **Title**: Persian «اویکو بیت», English "Aviko Beat". Must be the same as
  the name on the installed app (it is: `app_name` in both languages).
- **Icon**: square, `docs/store/beato-icon-512.png` (512×512). Must be the
  same as the launcher icon (it is: same mark on #FF5C39).
- **Category**: Music & Audio (موسیقی و صدا). Type: app.
- **Description**: Persian is mandatory, English recommended. Complete and
  specific; no superlatives ("best", "largest"), no keyword lists.
- **Screenshots**: at least 3, taken inside the app, 9:16 portrait or 16:9,
  no borders, no cropping that hurts the content, nothing that mentions other
  stores. 1080×1920 works. The 1.4.0 ones are in `docs/store/screens/`
  (1080×1920, taken on the CI emulator by `scripts/ci/store_screens.py`;
  every CI run uploads fresh ones as the `store-screens` artifact).
- **Cover / banner**: `docs/store/beato-cover-1024x500.png`. The video banner
  must be 16:9 landscape and is shown only when an Aparat video is set.
- **Release notes (تغییرات بسته)**: mandatory for every upload, Persian and
  English, only what changed in this version (take them from
  `docs/release-notes/v<version>.md`).
- **Contact**: an email address is mandatory (preferably not the developer
  account's). A website only if it is your own site; social pages do not
  count.
- **Price**: free. A free app cannot become paid later.

## Privacy, permissions and content

- **Privacy policy**: the app collects nothing and sends no personal data
  (only artist and title for cover lookups, when online covers are on). Say
  so in the description and keep the in-app text (Settings > About). A short
  privacy page on your own site is recommended for the store's contact
  section.
- **Permissions** (each needs a reason if Myket asks):
  - `READ_MEDIA_AUDIO` (Android 13+) / `READ_EXTERNAL_STORAGE` (up to
    Android 12, `maxSdkVersion 32`): play the songs on the phone.
  - `INTERNET`, `ACCESS_NETWORK_STATE`: Aviko Beat songs, covers, lyrics; retry
    when the network comes back.
  - `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK`:
    playback with the screen off.
  - `POST_NOTIFICATIONS`: the playback notification.
  - Not used: `REQUEST_INSTALL_PACKAGES`, `QUERY_ALL_PACKAGES`,
    `MANAGE_EXTERNAL_STORAGE`, location, contacts, camera, microphone, SMS.
- **Network**: https only (`usesCleartextTraffic="false"` and a network
  security config that allows no plain http).
- **Code**: no dynamic code loading, no native libraries, no downloaded code.
- **Exported components**: the launcher activity and the media playback
  service (so the system, Bluetooth and car controls can reach the player).
  The cover-fill job service is not exported.
- **Content rating / music rights**: Myket reviews content against Iranian
  rules. Every song in the Aviko Beat catalog must be one you have the right to
  distribute; explicit songs can be hidden from the app with the remote
  config (flag `explicit` set to false). Expect the reviewer to ask about the source and
  rights of the music; have the permissions ready. Choose the age rating
  that matches the catalog (3+ only if nothing explicit is shown).
- **Notes for the reviewer**: use the "notes for the app reviewer" field (not
  the release notes) to explain that the app plays the phone's own music and
  a catalog of songs published by the app's owner.

Review takes up to three working days. "Manual publication" lets you choose
when an approved version goes live.

## Play Protect warning on install

When the APK is installed from a file (GitHub release, Telegram, a download),
many phones show Google Play Protect's **"Scan app" / "Install without
scanning"** prompt ("Play Protect hasn't seen this app before"). Why:

- Play Protect asks to scan apps that Google has not seen before: apps that
  are not on Google Play and whose signing certificate and package are not
  yet known to it. It is about the app being unknown, not about anything
  found in it.
- No code change can hide or skip that dialog, and nothing should try to.

What reduces it over time:

- **A clean scan.** Tapping "Scan app" sends the APK's details to Google; the
  app should come back clean: no sensitive permissions it does not need, no
  install-other-apps permission, no cleartext traffic, no dynamic code
  loading, no obfuscated native code. 1.4.0 was cleaned up for exactly this.
- **A stable signing key.** Every version is signed with the same release
  key (certificate SHA-256 `53018395…ef36`); the release workflow refuses to
  publish anything else. Changing the key would make every install "new" to
  Play Protect again and would break updates.
- **Install count.** As more people install and scan the same app with the
  same key, Google recognises it and stops prompting.
- **Android developer verification / package registration.** Google's
  Android Developer Console lets a developer verify their identity and
  register package names with the signing certificate's SHA-256
  (https://developer.android.com/developer-verification). Registered apps from
  verified developers are recognised by Android. Enforcement started on
  30 September 2026 for installs from seven partner stores in Brazil,
  Indonesia, Singapore and Thailand, and Google plans to extend it to all
  installs on certified devices from 2027. Myket is not one of the partner
  stores and sideloading still works, but registering `com.navamusic.app`
  with the release certificate is the long-term fix. It needs an identity
  Google can verify (and, for full distribution, a fee); check whether that
  is possible from Iran before relying on it.

Installs through the Myket app itself go through Myket's installer; Play
Protect may still scan them on phones that have Google services.
