# 1.5.0 handoff

Repo hadidevelop/nava-music (the repo keeps its name). App name: Aviko Beat (اویکو بیت); earlier
Nava, then Beato Music. applicationId com.navamusic.app and the release key (cert SHA-256
53018395...ef36) are unchanged on purpose, so every version installs over the last.
Work branch: `wip-1.5.0` (from main 19266bf); `wip-1.3.0` was fast-forwarded to the same commit.
v1.3.0 and v1.4.0 are released. The Telegram bot commits to main all the time ("admin: ...",
"catalog: ..."), so merge main into the branch before fast-forwarding main for a release.

## Done before 1.5.0 (see git log and docs/release-notes)
- Now-playing swipe right = next, left = previous in any layout direction, cover follows the finger,
  mini bar the same (85d1c9d, CoverSwipeTest).
- Phone-song covers: embedded and MediaStore art first, disk cache, cache hits without delay, the list
  debounce only for online lookups, raced sources with short timeouts, prefetch of the next rows,
  strict exact matching (09caab9, da815a2, b67ba81).
- Emulator smoke on API 30 google_apis x86_64, 21ca34a reverted (46e6d27). Green again on 2a22ba7.
- release.yml signs only with NAVA_KEYSTORE_*, fails on a debug or other certificate (c1bffa9).
- Spotify links in the bot: metadata and cover only, the draft waits for the owner's audio file
  (spotify-import, dc4aa11).

## Done in 1.5.0 (branch wip-1.5.0)
- 46fbf26 Aviko Beat name everywhere user-visible (strings fa/en, launcher label, About, bot replies,
  README, LICENSE, docs, release asset names Aviko-Beat-<v>-<abi>-release.apk, release title). Bot
  commit author Aviko Beat <dev@avikobeat.local>. Telegram listener: one run long-polls getUpdates
  (50 s) for about 5h45m (TELEGRAM_LISTEN_SECONDS 20700, timeout-minutes 355), backoff up to 60 s on
  network errors, button presses can not end the loop, the next run is dispatched at the end
  (gh workflow run with GITHUB_TOKEN, actions: write), one concurrency group, 15-minute cron as a
  watchdog. Telegram keeps the offset (confirmed only after an update was handled). No reply keyboard
  any more; remove_keyboard once per chat per run (/start always).
- b6ddc93 Settings: Licenses (مجوزها) row, sheet and strings removed; license texts stay in
  assets/licenses in the APK. Runtime permission requests (READ_MEDIA_AUDIO / READ_EXTERNAL_STORAGE,
  POST_NOTIFICATIONS) unchanged.
- cd0a3e0 Library: Downloads replaces Folders. filesDir/offline/<id>.audio + <id>.json (details,
  downloadedAt, mood) + <id>.cover. Older downloads get their .json from the catalog. Folder UI,
  strings, FolderScreen, Screen.FolderDetail, LibraryGrouping.folders, ic_folder removed. DownloadIndexTest.
- 6893201 version 1.5.0 (code 6), docs/release-notes/v1.5.0.md.
- 2a22ba7 Settings footer: Iran outline (res/drawable/iran_map.xml, traced with OpenCV contours from the
  user's PNG, even-odd ring, see-through inside and out) tinted with colorScheme.onBackground, text
  «ساخته شده با عشق برای مردم ایران زمین» in onBackground, FitText 15 sp, 2 lines, placed in the widest
  open part (absolute offsets, not mirrored in RTL).
- 9a7836a Bot /search <name> (or a plain song name): Spotify Web API search with client credentials
  (SPOTIFY_CLIENT_ID / SECRET now passed to the bot step), top 5 as inline buttons (ssp:<id>), confirm
  (ssy:<id>) / cancel (ssn), confirm makes the usual Spotify draft. scripts/catalog/spsearch.py,
  tests/test_spsearch.py.
- 71a2062 Mood mixes (heuristic, no model): app/.../mood/ (Mood.kt scoring + keywords, AudioAnalysis.kt
  tempo / loudness / brightness / Krumhansl major-minor, PcmDecoder.kt MediaCodec 30 s excerpt at
  11025 Hz, Moods.kt cache per file+mtime+size in filesDir/mood, corrections, MoodJob on JobScheduler
  while charging, battery not low, 300 songs per run). UI: MoodShelf on Home and Library, MoodScreen,
  "حال‌وهوا" in both song menus (corrections win; "خودکار" resets). Catalog `mood` field; bot caption
  `mood:` / `حال:`. Tests: MoodScoringTest, AudioAnalysisTest, scripts/catalog/tests/test_mood.py.
- a24b48d CI smoke also screenshots the end of Settings (11-settings-end).

## Remaining
- Release 1.5.0: when CI (build, release-size, emulator; macrobenchmark is continue-on-error) is green
  on one commit after merging main, fast-forward main and push tag v1.5.0.
- Mood: thresholds are untested on real music; check the mixes on a real library and tune
  MoodScoring.fromAudio. A small TFLite model (under 3 MB, armeabi-v7a) was not added. Catalog songs
  are classified only by tag and words (their audio is not measured). Measuring needs the phone to
  charge; until then phone songs use words only. The bot admin panel has no mood button yet (caption only).
- Real-device checks on a Galaxy A04 (never done): 60 fps, cover speed on Iran networks without VPN,
  Downloads after restart, offline covers of downloads, footer fit at 720 px, MoodJob cost.
- Older release notes (v1.2.0 to v1.4.0) keep the names of their time on purpose.

## Known issues
- A download made before 1.5.0 whose song has left the catalog has no details and is not listed.
- Mood screen plays phone songs and catalog songs as separate queues (catalog first).

## Continuation prompt
Continue work on github.com/hadidevelop/nava-music (Android music player "Aviko Beat" / اویکو بیت,
Kotlin, Jetpack Compose, package and applicationId com.navamusic.app (never change it or the signing
key), minSdk 24, targetSdk 37, Persian RTL first). Use the GitHub connector (provider github) with the
github-cli skill; fetch first and read HANDOFF.md. Branch wip-1.5.0 holds 1.5.0 (rebrand, Telegram
long-poll listener, no bot reply keyboard, Spotify /search, Settings without Licenses, Library Downloads
instead of Folders, Iran map footer, heuristic mood mixes); earlier work (swipe direction, own-song
covers, Spotify link drafts, smoke CI on API 30) is already on main. Next: (1) merge origin/main into
wip-1.5.0, wait until every CI job is green on that commit (ci.yml build, release-size, emulator; bot-tests),
then fast-forward main and push tag v1.5.0 so release.yml publishes signed APKs (universal,
armeabi-v7a, arm64-v8a, myket) and SHA256SUMS with NAVA_KEYSTORE_*; never sign with a debug key; if CI
is red, do not tag. (2) Tune mood thresholds, add a mood button to the bot admin panel, optionally a
small on-device model under 3 MB. Rules: commit as `Aviko Beat <dev@avikobeat.local>`, small buildable
commits pushed after each, pin action SHAs, no emoji, plain comments, never the names Hadi, Arman or
Hark in app-visible text; never download audio from Spotify, YouTube or elsewhere; the app must work in
Iran without VPN (Iran-reachable sources first, short timeouts, offline cache); target Samsung A04
(720x1600, armeabi-v7a, Android 13/14) at 60 fps. Stop and report if the same failure repeats more
than twice. Keep HANDOFF.md updated (done items with SHAs, remaining work, known bugs, this prompt).
