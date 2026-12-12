# اویکو بیت · Aviko Beat

<p align="center">
<img src="docs/screenshots/01-home.jpg" width="200"> <img src="docs/screenshots/06-now-playing.jpg" width="200"> <img src="docs/screenshots/07-lyrics.jpg" width="200"> <img src="docs/screenshots/03-library.jpg" width="200">
</p>

<div dir="rtl">

## فارسی

**اویکو بیت** (نام‌های قبلی: نوا، بیتو موزیک) یک پخش‌کنندهٔ موسیقی رایگان برای اندروید است، با دو بخش: **آهنگ‌های گوشی** و **آهنگ‌های اویکو بیت** (آهنگ‌هایی که سازندهٔ برنامه منتشر می‌کند). فارسی و راست‌به‌چپ. بدون حساب کاربری، تبلیغ و ردیابی.

- **شیشهٔ مایع**: نوار زبانه‌ها (خانه، تازه‌ها، کتابخانه)، دکمهٔ جستجو، پخش‌کنندهٔ کوچک و نوارهای بالا شیشه‌ای‌اند. روی اندروید ۱۳ به بالا لبه‌های شیشه مثل عدسی پشت‌شان را خم می‌کنند (شیدر AGSL)، با برق لبه و کمی پخش رنگ. زبانهٔ انتخاب‌شده مثل یک قطره بین زبانه‌ها می‌لغزد و کش می‌آید. روی گوشی‌های قدیمی‌تر همان نور و براقی با گرادیان کشیده می‌شود.
- **آهنگ‌های اویکو بیت**: فهرستی که از همین مخزن خوانده می‌شود (اول jsDelivr، بعد raw.githubusercontent و github)، آخرین نسخه برای بی‌اینترنتی نگه داشته می‌شود، پخش آنلاین با حافظهٔ موقت و «دانلود برای بی‌اینترنتی» برای هر آهنگ.
- **کاور**: اول کاوری که خودت انتخاب کرده‌ای (نگه داشتن انگشت روی آهنگ، «تغییر کاور»)، بعد کاور داخل فایل، بعد جستجوی هم‌زمان در فهرست اویکو بیت، فهرست کاورهای این مخزن، سایت‌های موسیقی ایرانی، MusicBrainz، iTunes و Deezer. فقط کاوری قبول می‌شود که هم خواننده و هم اسم آهنگ دقیقاً بخواند (فارسی و فینگلیش)، ریمیکس و اجرای زنده جای اصل نمی‌نشیند. اگر پیدا نشد، با وصل شدن اینترنت یا روشن شدن VPN دوباره امتحان می‌شود.
- **پخش‌کنندهٔ کامل**: پس‌زمینه از رنگ‌های کاور، نوار پیشرفت شیشه‌ای که زیر انگشت بزرگ می‌شود، متن ترانهٔ همگام، صف پخش، زمان‌سنج خواب، سرعت، اکولایزر.
- **کتابخانه**: آهنگ‌ها، آلبوم‌ها، هنرمندان، پوشه‌ها، پلی‌لیست‌ها، پسندیده‌ها و میکس‌ها.

### افزودن آهنگ به «آهنگ‌های اویکو بیت» (برای صاحب مخزن)

> فقط آهنگ‌هایی را منتشر کنید که حق پخش‌شان را دارید (اثر خودتان، یا با اجازهٔ کتبی صاحب اثر، یا با مجوز آزاد). انتشار آهنگ دیگران بدون اجازه مجاز نیست.

۱. یک بار: `pip install mutagen` و یک توکن گیت‌هاب با دسترسی `contents: write` روی همین مخزن بسازید و در `GITHUB_TOKEN` بگذارید.
۲. آهنگ را اضافه کنید (نام، خواننده، آلبوم، مدت و کاور از برچسب‌های فایل خوانده می‌شود؛ با گزینه‌ها می‌شود عوض‌شان کرد):

```
export GITHUB_TOKEN=...
python3 scripts/catalog/add_song.py song.mp3 --section new
python3 scripts/catalog/add_song.py song.mp3 --cover cover.jpg --title "اسم آهنگ" --artist "خواننده" --genre "پاپ"
```

فایل‌ها به‌طور پیش‌فرض در ریلیزِ `catalog` همین مخزن آپلود می‌شوند. با `--host repo` در پوشهٔ `catalog/media/` می‌روند و از jsDelivr خوانده می‌شوند (در ایران معمولاً بهتر باز می‌شود؛ هر فایل زیر ۲۰ مگابایت).
۳. `catalog/catalog.json` را کامیت و push کنید. برنامه چند دقیقه بعد (یا با باز کردن دوباره) فهرست تازه را می‌بیند. بخش‌ها (`sections`) و پلی‌لیست‌ها (`playlists`) را هم می‌شود دستی در همین فایل نوشت.

**ربات تلگرام (بدون سرور)**: آهنگ را برای ربات خودتان در تلگرام بفرستید تا چند دقیقه بعد در «آهنگ‌های اویکو بیت» بیاید. کار را یک گردش‌کار گیت‌هاب (`.github/workflows/telegram.yml`) انجام می‌دهد که هر بار حدود ۵ ساعت و ۴۵ دقیقه پیوسته به ربات گوش می‌دهد و پیش از پایان، اجرای بعدی را راه می‌اندازد؛ زمان‌بندی ۱۵ دقیقه‌ای فقط برای وقتی است که این زنجیره قطع شود.
۱. در تلگرام به `@BotFather` پیام دهید، `/newbot` بزنید، اسم و نام کاربری بدهید و توکن را بردارید.
۲. شناسهٔ عددی حساب خودتان را بگیرید: به `@userinfobot` پیام دهید (عددی مثل `123456789`).
۳. در گیت‌هاب: Settings → Secrets and variables → Actions دو راز بسازید: `TELEGRAM_BOT_TOKEN` (توکن) و `TELEGRAM_ALLOWED_IDS` (شناسه‌ها، با ویرگول جدا). فقط پیام این شناسه‌ها پذیرفته می‌شود.
۴. به ربات‌تان یک پیام بدهید، بعد فایل صوتی را بفرستید. در توضیح فایل می‌شود نوشت (هر کدام در یک خط): `عنوان: ...`، `خواننده: ...`، `آلبوم: ...`، `سبک: ...`، `بخش: new`. ربات نتیجه را جواب می‌دهد.
محدودیت تلگرام: فایل تا ۲۰ مگابایت. فایل‌ها با `--host repo` در `catalog/media/` گذاشته و از jsDelivr خوانده می‌شوند. بدون این دو راز، گردش‌کار بی‌صدا رد می‌شود. فقط آهنگ‌هایی را بفرستید که حق انتشارشان را دارید.

**اسپاتیفای برای کاور (اختیاری)**: اسپاتیفای یکی از منابع کاور است (بعد از منابع ایرانی، چون از ایران همیشه در دسترس نیست)، ولی جستجو در آن کلید می‌خواهد.
۱. در https://developer.spotify.com/dashboard با حساب اسپاتیفای وارد شوید و «Create app» بزنید (رایگان؛ Redirect URI هر چیزی مثل `https://example.com` باشد، Web API را تیک بزنید).
۲. Client ID و Client Secret را بردارید.
۳. در گیت‌هاب: Settings → Secrets and variables → Actions → New repository secret، دو راز `SPOTIFY_CLIENT_ID` و `SPOTIFY_CLIENT_SECRET` را بسازید. هیچ‌وقت این دو را در کد کامیت نکنید.
ریلیز بعدی با این کلیدها ساخته می‌شود. توجه: کلید داخل APK است و با باز کردن APK قابل استخراج است؛ برای همین یک اپ جدا فقط برای اویکو بیت بسازید. بدون کلید، اسپاتیفای فقط برای آهنگ‌هایی به کار می‌رود که لینکشان را دارید: `spotifyUrl` در `catalog.json` یا یک لینک `https://open.spotify.com/track/...` به‌جای عکس در `covers-index.json`.

**فهرست کاورها**: برای آهنگ‌هایی که روی گوشی مردم است و کاورش پیدا نمی‌شود:

```
python3 scripts/catalog/add_cover.py "محسن یگانه" "رگ خواب" cover.jpg
```

بعد `catalog/` را کامیت و push کنید. فقط کاور خود همان آهنگ را بگذارید.

**نصب**: فایل APK را از بخش [Releases](../../releases) بردارید. برای بیشتر گوشی‌های امروزی `arm64-v8a`، برای گوشی‌های قدیمی‌تر ۳۲ بیتی `armeabi-v7a` و اگر مطمئن نیستید `universal`. درستی فایل را با `SHA256SUMS` بسنجید.

</div>

## English

**Aviko Beat** (formerly Nava, then Beato Music) is a free music player for Android with two parts: the songs on your phone and **Aviko Beat songs**, a catalog published by the app's owner. Persian (RTL) first, English second. No account, no ads, no tracking.

- Package: `com.navamusic.app`, minSdk 24, targetSdk 37
- App name: `app_name` in `app/src/main/res/values/strings.xml` (Persian) and `values-en/strings.xml` (English).
- Install: grab an APK from [Releases](../../releases): `arm64-v8a` for most current phones, `armeabi-v7a` for older 32-bit phones, `universal` if unsure. Check it against `SHA256SUMS`.

## What it does

**Library** (MediaStore): songs, albums, artists, folders, playlists (Room),
liked songs, recently played, most played, search that folds Persian/Arabic
letter variants and digits. Untagged files get title/artist from the file
name (`b6a310_26Bala-Ba-Tohi-Sami-Beigi.m4a` -> "Bala Ba Tohi" / "Sami Beigi").

**Covers**: a cover the user picked (long-press a song, "Change cover") first,
then the picture inside the file, then an online lookup that asks every source
at once with short timeouts and prefers Spotify: Spotify (Web API search when
the build has `SPOTIFY_CLIENT_ID`/`SPOTIFY_CLIENT_SECRET` from repo secrets;
without them only known track links via the public oEmbed endpoint), the Aviko Beat catalog, the community index
(`catalog/covers-index.json` via jsDelivr), Iranian music sites
(mytehranmusic.com, upmusics.com, melovaz.ir, through their WordPress search),
MusicBrainz + Cover Art Archive (images through the wsrv.nl proxy), iTunes and
Deezer. Only artist and title are sent; it can be switched off in Settings.
A cover is used only when artist AND title match exactly (Persian letter
variants, ZWNJ, digits and Finglish are folded; "Tohi" = "تهی"), the length
agrees within 3 s when both sides know it, and remix/live/instrumental
versions are never taken for the original. A miss is retried with a backoff
and at once when the network changes (a VPN coming on). Until then a quiet
placeholder; the real cover fades in when it arrives.
Not tested from inside Iran: jsDelivr and the Iranian sites are expected to
work without a VPN; iTunes, Deezer and archive.org usually do not.

**Aviko Beat songs**: `catalog/catalog.json` (schema: `version`, `updated`,
`items[{id,title,artist,album,coverUrl,audioUrl,durationSec,lyricsUrl?,genre?}]`,
`playlists[{id,title,titleEn,description,coverUrl,items}]`,
`sections[{id,title,titleEn,kind: featured|row|list|playlists,items,playlists}]`;
relative urls resolve against the mirror that answered). Fetched through
jsDelivr, then raw.githubusercontent.com, then github.com; the last good copy
is kept for offline use. Songs stream through ExoPlayer with a 256 MB disk
cache (the same mirror fallback applies to audio) and can be downloaded for
offline play. Owner tools: `scripts/catalog/add_song.py` and
`scripts/catalog/add_cover.py` (see the Persian section). The repo ships an
empty catalog; only publish songs you have the right to distribute.

**Mixes** made on the phone from the library and listening history: Daily
Mix, On Repeat, per-artist, per-genre, Fresh Arrivals, Rediscover. Same mixes
all day, new ones the next day.

**Mood mixes** (غمگین، شاد، عاشقانه، آرام، پرانرژی) on Home and in the
Library, made on the phone with no network: words in the title, album and
genre (Persian, Finglish, English), the catalog's `mood` field, and for phone
songs the sound of a 30 s excerpt (tempo, loudness, brightness, major/minor),
measured by a JobScheduler job while the phone charges and kept per file and
change time. A song with no clear mood is left out. Long-press a song,
"Mood", to set it by hand; that always wins. The bot takes `mood: عاشقانه`
(or `حال: ...`) in a caption.

**Telegram bot** (no server): `.github/workflows/telegram.yml` long-polls
`getUpdates` (50 s waits) for about 5h45m per run and starts the next run as
it ends (`workflow_dispatch` with the workflow's own token, `actions: write`);
one concurrency group keeps a single listener, and a 15-minute schedule only
restarts the chain if it stops. Network errors are retried with backoff, and
Telegram keeps the offset: an update is confirmed only after it was handled.
It takes audio
files only from the ids in `TELEGRAM_ALLOWED_IDS`, adds them with
`scripts/catalog/add_song.py --host repo` (caption lines `title:`, `artist:`,
`album:`, `genre:`, `section:`), commits `catalog/` and answers in the chat.
Setup: create a bot with @BotFather (`/newbot`), get your numeric user id
from @userinfobot, add the repository secrets `TELEGRAM_BOT_TOKEN` and
`TELEGRAM_ALLOWED_IDS` (comma separated), then message the bot once and send
a song. Files over 20 MB (the Bot API limit) are refused with a message.
Without the secrets the workflow skips. Only publish songs you have the right
to distribute.

**Works in Iran without a VPN**: the catalog, covers and songs are read from
every mirror at once, in this order: an Iranian mirror when the app was built
with one (`NAVA_MIRROR_BASE`, below), jsDelivr through each of its front doors
(cdn, fastly, gcore, testingcf, quantil.jsdelivr.net), then
raw.githubusercontent.com and github.com. For the catalog the newest copy
answering within a moment wins (a CDN can keep an old copy for hours; the
`serial` in catalog.json decides). Each song is pinned to the commit that
added its files (`rev`), so every mirror serves it even while a CDN still has
an older `main`. Songs stream from the mirror that answers first and stay in
a 256 MB cache (one copy per song whichever mirror it came from), or are
downloaded for offline use; the last catalog is kept and shown at once.
jsDelivr serves files up to 20 MB from GitHub, which is also the Telegram bot
limit. Cover lookups for phone songs try the owner's catalog, the cover index
and Iranian music sites before Spotify, MusicBrainz, iTunes and Deezer, each
with a short timeout, and never hold the screen.

Not testable from CI: whether each host opens from a given Iranian network.

**Iranian mirror (optional)**: make a public-read bucket on an S3-compatible
service inside Iran (for example ArvanCloud object storage) and add the
repository secrets `MIRROR_S3_ENDPOINT`, `MIRROR_S3_BUCKET`,
`MIRROR_S3_ACCESS_KEY` and `MIRROR_S3_SECRET_KEY`. The Mirror sync workflow
then copies `catalog/` there on every catalog change (songs first, the catalog
file last); without the secrets it skips. Set the repository variable
`NAVA_MIRROR_BASE` to the bucket's public https address (the folder that holds
`catalog/`), and the next release build reads that mirror first.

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

**UI** (Compose; liquid glass since 1.2.0): an Apple Music-style layout with a
liquid-glass material (AGSL edge refraction on Android 13+, gradient light below), built from scratch (no Apple assets, fonts or logos).
Floating glass tab bar (Home, New, Library) with a droplet-like selected tab, with a separate round
search button; a floating glass mini player above it that expands into the
full player with the cover as one shared element, drag-down to dismiss while
the screens behind sink back like a card. Large bold titles in the content
(no top bar). Accent red-pink `#FA2D48`, true-black dark mode and a clean
light mode. Full player: slowly moving mesh of the cover's colors over the
blurred cover, cover that grows while playing and shrinks when paused, thin
glass seek bar that swells under the finger with a cover-tinted glowing fill and haptic ticks, big transport glyphs, lyrics /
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

Code: proprietary, all rights reserved (`LICENSE`). The code is visible here
only because the catalog and the release downloads are served from this
repo; it is not open source. Third-party parts keep their own licenses:
Estedad font: SIL OFL 1.1 (`licenses/Estedad-OFL.txt`,
also in the APK under `assets/licenses/`). Material Symbols (Apache 2.0),
Haze, AndroidX / Compose / Media3 / Room (Apache 2.0). See `licenses/README.md`.
