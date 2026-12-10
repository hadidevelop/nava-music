# نوا · Nava Music

<p align="center">
<img src="docs/screenshots/01-home.jpg" width="200"> <img src="docs/screenshots/06-now-playing.jpg" width="200"> <img src="docs/screenshots/07-lyrics.jpg" width="200"> <img src="docs/screenshots/03-library.jpg" width="200">
</p>

<div dir="rtl">

## فارسی

**نوا** یک پخش‌کنندهٔ موسیقی رایگان و متن‌باز برای اندروید است: آهنگ‌های روی گوشی و رادیوی اینترنتی رایگان. فارسی (راست‌به‌چپ) اول، انگلیسی دوم. بدون حساب کاربری، بدون تبلیغ، بدون ردیابی.

- **ظاهر شیشه‌ای**: نوار زبانه‌های شناور شیشه‌ای (خانه، تازه‌ها، رادیو، کتابخانه) با دکمهٔ گرد جستجو، پخش‌کنندهٔ کوچک شیشه‌ای که با کشیدن یا لمس به پخش‌کنندهٔ کامل باز می‌شود، عنوان‌های درشت که هنگام پیمایش در نوار بالا کوچک می‌شوند. حالت تیرهٔ مشکی خالص و حالت روشن.
- **پخش‌کنندهٔ کامل**: پس‌زمینهٔ متحرک از رنگ‌های جلد، جلدی که هنگام پخش بزرگ و هنگام توقف کوچک می‌شود، نوار پیشرفت باریک شیشه‌ای، متن ترانهٔ همگام با لمس برای پرش، صف پخش با تصادفی و تکرار.
- **کتابخانه**: آهنگ‌ها، آلبوم‌ها، هنرمندان، پوشه‌ها، فهرست‌های پخش، پسندیده‌ها، تازه افزوده‌شده‌ها، میکس‌های روزانه.
- **رادیو**: فهرست Radio Browser با اولویت ایستگاه‌های ایرانی و فارسی‌زبان، و حافظهٔ موقت برای اینترنت ناپایدار.
- **پخش**: پخش در پس‌زمینه، کنترل از اعلان و صفحهٔ قفل، زمان‌سنج خواب، سرعت پخش، اکولایزر، محو شدن بین آهنگ‌ها.
- قلم: استعداد (Estedad)، با ارقام فارسی در رابط فارسی.

**نصب**: فایل APK را از بخش [Releases](../../releases) بردارید. برای بیشتر گوشی‌های امروزی `arm64-v8a`، برای گوشی‌های قدیمی‌تر ۳۲ بیتی `armeabi-v7a` و اگر مطمئن نیستید `universal`. درستی فایل را با `SHA256SUMS` بسنجید.

</div>

## English

A free, open-source music player for Android: the songs on the phone plus free internet radio. Persian (RTL) first, English second. No account, no ads, no tracking.

- Package: `com.navamusic.app`, minSdk 24, targetSdk 37
- App name: `app_name` in `app/src/main/res/values/strings.xml` (Persian) and `values-en/strings.xml` (English).
- Install: grab an APK from [Releases](../../releases): `arm64-v8a` for most current phones, `armeabi-v7a` for older 32-bit phones, `universal` if unsure. Check it against `SHA256SUMS`.

## What it does

**Library** (MediaStore): songs, albums, artists, folders, playlists (Room),
liked songs, recently played, most played, search that folds Persian/Arabic
letter variants and digits. Untagged files get title/artist from the file
name (`b6a310_26Bala-Ba-Tohi-Sami-Beigi.m4a` -> "Bala Ba Tohi" / "Sami Beigi").

**Covers**: the picture inside the file first; if none, iTunes Search and then
Deezer by artist + title (only those two words are sent; switch off in
Settings), checked so a wrong song's cover is not taken, saved to disk, one
request at a time, paused while offline. Otherwise a generated cover: colors
and a pattern from the title's hash, with the title in Estedad.

**Mixes** made on the phone from the library and listening history: Daily
Mix, On Repeat, per-artist, per-genre, Fresh Arrivals, Rediscover. Same mixes
all day, new ones the next day.

**Radio**: Radio Browser directory (de1 / fi1 / de2 / all mirrors, https then
http), Iran + Persian-language first, genres, countries, search, favorites.
Every good answer is cached, so a filtered or dropped connection shows the
last list with an "offline" note instead of an error. No click reporting.

**Links**: paste a direct audio link (or share / "open with" one) to play it,
queue it, or save it to `Music/Nava` with the system downloader.

**Playback** (Media3 ExoPlayer + MediaSessionService): background play,
notification and lock-screen controls, Bluetooth/headset buttons, audio focus,
becoming-noisy pause, gapless, shuffle (reorders the visible queue), repeat
off/all/one, queue drag-reorder and swipe-remove, play next / add to queue,
sleep timer (minutes or end of song, with fade-out), speed 0.5x-2x,
equalizer + bass boost (android.media.audiofx), optional fade between songs
(a volume fade on one player, not a two-player overlap), queue restored on
next launch and for Bluetooth "play" (playback resumption).

**Lyrics**: a lyrics file the user picks, a sidecar `.lrc` next to the song,
or lyrics inside the file (ID3 USLT/SYLT/TXXX, FLAC Vorbis LYRICS, M4A ©lyr).
Synced lyrics scroll and fill karaoke-style (word by word with enhanced LRC);
plain text otherwise. Nothing is fetched online.

**UI** (Compose, 1.1.0 redesign): an Apple Music-style layout with a
"liquid glass" feel, built from scratch (no Apple assets, fonts or logos).
Floating glass tab bar (Home, New, Radio, Library) with a separate round
search button; a floating glass mini player above it that expands into the
full player with the cover as one shared element, drag-down to dismiss while
the screens behind sink back like a card. Large bold titles that shrink into
a glass top bar. Accent red-pink `#FA2D48`, true-black dark mode and a clean
light mode. Full player: slowly moving mesh of the cover's colors over the
blurred cover, cover that grows while playing and shrinks when paused, thin
glass seek bar that thickens under the finger, big transport glyphs, lyrics /
audio output / queue row; big bold synced lyrics (tap a line to seek), queue
with shuffle and repeat pills. Glass = Haze backdrop blur (RenderEffect,
Android 12+) + tint + grain + light edge + top highlight; tinted fallback on
Android 11 and older and on low-RAM phones. Reduce-motion setting respected.
Text never ends in "…": it wraps, shrinks (`FitText`) or, on one line, glides
(marquee). Touch targets are at least 48dp. Font: Estedad (Persian + Latin).

## Build

```
./gradlew :app:testDebugUnitTest      # unit tests + Robolectric screen walk and screenshots
./gradlew :app:assembleDebug          # debug APKs per ABI + universal
./gradlew :app:assembleRelease        # signed when NAVA_KEYSTORE_* are set (see below)
./gradlew :app:testDebugUnitTest -Proborazzi.test.record=true   # also writes screenshots to app/build/shots
```

## Releases (GitHub Actions)

`.github/workflows/release.yml` runs on every `v*` tag (and by hand). It runs
the unit tests, builds signed release APKs and publishes a GitHub Release with
`armeabi-v7a`, `arm64-v8a` and `universal` APKs plus `SHA256SUMS`. The tag must
match `appVersionName` in `app/build.gradle.kts` (tag `v1.1.0` for 1.1.0).

Repository secrets (Settings → Secrets and variables → Actions):

| Secret | Value |
|---|---|
| `NAVA_KEYSTORE_BASE64` | `base64 -w0 nava.jks` |
| `NAVA_KEYSTORE_PASSWORD` | keystore password |
| `NAVA_KEY_ALIAS` | key alias |
| `NAVA_KEY_PASSWORD` | key password |

Make a key once with
`keytool -genkeypair -v -keystore nava.jks -alias nava -keyalg RSA -keysize 4096 -validity 10000`
and keep it safe: updates must be signed with the same key. A tag build
without the keystore fails instead of publishing unsigned APKs.

## Licenses

Code: MIT (`LICENSE`). Estedad font: SIL OFL 1.1 (`licenses/Estedad-OFL.txt`,
also in the APK under `assets/licenses/`). Material Symbols (Apache 2.0),
Haze, AndroidX / Compose / Media3 / Room (Apache 2.0). Radio directory by
radio-browser.info. See `licenses/README.md`.
