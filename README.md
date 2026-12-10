# نوا · Nava Music 1.0.0

A free music player for Android: the songs on the phone plus free internet
radio. Persian (RTL) first, English second. No account, no ads, no tracking.

- Package: `com.navamusic.app`, minSdk 24, targetSdk 37
- App name: `app_name` in `app/src/main/res/values/strings.xml` (Persian) and
  `values-en/strings.xml` (English). Change it there only.

## What it does

**Library** (MediaStore): songs, albums, artists, folders, playlists (Room),
liked songs, recently played, most played, search that folds Persian/Arabic
letter variants and digits. Untagged files get title/artist from the file
name (`b6a310_26Bala-Ba-Tohi-Sami-Beigi.m4a` -> "Bala Ba Tohi" / "Sami Beigi").

**Covers**: the picture inside the file first; if none, iTunes Search and then
Deezer by artist + title (only those two words are sent; switch off in
Settings), checked so a wrong song's cover is not taken, saved to disk, one
request at a time, paused while offline. Otherwise a generated cover: colors
and a pattern from the title's hash, with the title in Vazirmatn.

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

**UI** (Compose, Material 3): dark by default, light and follow-system;
Vazirmatn; mini player that grows into the full player with the cover moving
as one element; cover colors (Palette) tint an animated background over a
blurred cover; cover breathes with play/pause; play/pause morph icon; sound-bar
seek line; list items rise in; haptics; reduce-motion setting (also on when the
phone's animations are off). Text never ends in "…": it wraps or shrinks
(`FitText`). Touch targets are at least 48dp.

## Build

```
./gradlew :app:testDebugUnitTest      # unit tests
./gradlew :app:assembleDebug          # debug APKs per ABI + universal
./gradlew :app:assembleRelease        # needs NAVA_KEYSTORE_* env (see the workflow)
```

`.github/workflows/release.yml` builds signed release APKs on a `v*` tag.

## Licenses

Vazirmatn (SIL OFL 1.1, `assets/licenses/Vazirmatn-OFL.txt`), Material Symbols
(Apache 2.0), AndroidX / Media3 / Room (Apache 2.0). Radio directory by
radio-browser.info.
