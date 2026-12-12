# 1.5.2 handoff

Repo hadidevelop/nava-music. App Aviko Beat (اویکو بیت). applicationId com.navamusic.app and the release
key (cert SHA-256 53018395...ef36) are unchanged on purpose; signing happens only in release.yml from
NAVA_KEYSTORE_*. Work branch: `wip-1.5.2`, from main cedf992 (v1.5.1 a35eee7 plus bot commits). The bot
commits to main all the time: merge main into the branch again before fast-forwarding main.

## Done in 1.5.2 (branch wip-1.5.2)
- ffcd12b Seek line (user report, Galaxy A04, «Baz Mano Kashti», lyrics open: flat white line, 4:50 and
  -0:00, not moving). Cause: GlassSeekBar's glide is a LaunchedEffect(Unit) collecting
  snapshotFlow { target }, and target was a derivedStateOf remembered with durationMs as key. A new
  length made a new derived state, but the running glide still read the first one (Kotlin delegated
  local captured by the lambda). Opened while a stream had no length (0) the line stayed empty; opened
  on a shorter song (e.g. 2:44) it went full early on the next song (4:51) and stayed white, and the
  labels (which used the current length) read 4:50 / -0:00. Fix: the length is read through
  rememberUpdatedState; SeekMath (duration falls back to the item's metadata length while the player
  reports C.TIME_UNSET, fraction never NaN, elapsed clamped, no "-0:00" while the length is unknown);
  PlayToggle (at STATE_ENDED playWhenReady stays true, so play went back to the start and paused again:
  now seek + play). The line exposes ProgressBarRangeInfo. GlassSeekBarTest fails on the 1.5.1 code
  (checked by reverting the fix locally), SeekMathTest, PlayToggleTest.
- dd65473 Spotify 403 ("Active premium subscription required for the owner of the app") with the new
  SPOTIFY_CLIENT_ID/SECRET secrets: Spotify.Backoff pauses the Web API search (403 and refused token
  12 h, 429 Retry-After or 1 h, 5xx 10 min), kept in SharedPreferences "spotify" (only a time stamp,
  never the secrets); while paused search() makes no request and CoverFinder.available() leaves the
  "spotify" source out of the race (it neither delays nor fails a lookup). spotify-link (oEmbed) and
  the other sources unchanged. Nothing user-visible, nothing logged. SpotifyBackoffTest.
- f4666a0 Song categories off (owner: "for now remove the song categorization"). One flag:
  catalog/Categorization.kt, DEFAULT = false; remote override "flags": {"categories": true} in
  catalog/app-config.json brings it back without an update. Off: CatalogMixes.tagMixes / moodMixes /
  daily return nothing (Home hashtag and mood shelves, Library mood shelf, Home "mix" section via
  RemoteConfig.visibleHome), automatic genre shelves (catalogSections) and the genre label on featured
  cards, mood entry in the catalog song menu. Bot tag/mood parsing and catalog data untouched.
  CatalogMixesTest runs with the flag on and checks the default; RemoteConfigTest expects no "mix".
- a240130 Like for catalog songs (user report: heart broken). Causes: favorites keyed by MediaStore id
  (Long) only, and NowItem.song is null for a catalog song, so the heart did nothing; the cover double
  tap sat in pointerInput(Unit) and kept the first NowItem (liked the wrong song after a skip); the heart
  waited for Room. Fix: table catalog_likes (id + title/artist/album/cover/audio/duration, so a liked
  song that leaves the catalog still shows and plays); library/Likes.kt keys song:<id> / cat:<id>;
  MainViewModel.liked = saved keys + pending taps (heart fills on the tap, overrides dropped when Room
  agrees); toggleLike(now) for the player heart and double tap (rememberUpdatedState); catalog song menu
  and player menu rows; Library > Liked songs lists catalog likes (CatalogRow, play/shuffle) above phone
  songs, count includes them. Room version 3, migration 2->3 only CREATE TABLE catalog_likes and
  catalog_lyrics. LikesTest, LikesAndLyricsDbTest (opens a hand-made 1.5.1 v2 database, migrates, keeps
  favorites and lyrics, catalog like and lyrics survive close/reopen).
- a32e267 Lyrics for catalog and phone songs: «افزودن متن» in the empty lyrics view, the player more menu
  and the catalog song menu (becomes «ویرایش متن ترانه» once own lyrics exist). LyricsEditorSheet: paste,
  or pick .lrc/.txt (text shown in the box first; NUL/control bytes refused, 512 KB / 64 K chars max),
  save, remove with confirm. LRC tags = synced, otherwise plain. Stored per song: phone songs in lyrics,
  catalog songs in catalog_lyrics. LyricsRepository.loadCatalog: own lyrics first, then the catalog's
  lyricsUrl (was already shown when present; still behind the remote "lyrics" flag, default on).
  Empty-state copy: separate phone / catalog hints. LyricsInputTest.
- 72a93b6 Search (catalog only): CatalogSearch.find with fold (ي/ك, ZWNJ, marks, digits, punctuation),
  per-word exact / prefix / sound (SoundSearch, both scripts) / typo (Damerau-Levenshtein 1 from 4
  letters, 2 from 8) over title, artist, album, tags; tiers EXACT > PREFIX > WORD_PREFIX > SOUND > FUZZY;
  artists grouped (max 5) above songs; highlight ranges mapped back to the original text (FitText
  AnnotatedString overload, highlighted()); index folded once per Catalog object; 150 ms debounce off the
  main thread; RecentSearches (SharedPreferences "search", 8, newest first, clear all / remove one).
  CatalogSearchTest (+9 tests, incl. 5000 songs), RecentSearchesTest.
- eec2e53 Version 1.5.2 (code 8), docs/release-notes/v1.5.2.md (Persian first, then English).
- 88a60a7 Bot /search: a 403 from Spotify now says the app owner's Spotify account needs Premium and to
  send the link meanwhile (was "Spotify did not answer"). test_spsearch ForbiddenTest.
- 856b008 Slow and unstable internet (Iran, Galaxy A04): one download gate. net/NetScheduler.kt with
  priorities AUDIO > COVER > PREFETCH: at most 2 cover jobs (catalog picture download or phone-song
  cover lookup) at a time; while the playing song buffers, covers wait (6 s each, then one at a time)
  and prefetch waits; prefetch runs only when nothing else runs or waits, one at a time; a cover whose
  row left the screen leaves the queue, and a catalog picture download is cancelled once nobody waits
  for it (CatalogCovers). playback/NetPlayback.kt: buffer 30-120 s, 8 s before playing again after a
  stall, load errors retried 8 times (1-16 s, then 20 s), a song stopped by a network error restarts by
  itself after 2, 4, 8, 16, 30, 30 s while the user wants it to play, connect timeout 5 s. After the
  playing song is fully buffered only the next queue item is read into the disk cache (CacheWriter,
  same cache keys), only on an unmetered network without Data Saver, cancelled on a song change. The
  player shows «اینترنت کند است...» after 4 s of buffering or while retrying instead of an error; the
  error with retry only when it gave up or for non-network errors. NetSchedulerTest, NetPlaybackTest.
- 7ded930 Mirror fallback: catalog/MirrorHealth.kt orders our own mirrors (Mirrors.bases): the one that
  answered last first, one that failed in the last 5 minutes last; every mirror is still asked. The
  last working mirror's name is kept in SharedPreferences "net" (lastMirror) across restarts and
  forgotten on a network change (Artwork.changed, the first callback at start does not count). Reports
  come only from the real network layer (Http.bytes, the Mirrors probe, MirrorDataSource); off in
  unit and Robolectric tests (enabled only when Build.FINGERPRINT != "robolectric"). NetResilienceTest.
- c3f0894 Resumable downloads (Library Downloads): the .part file is kept and the next try asks for the
  rest with Range; appended only on a 206 for exactly our range (ResumableDownload.plan), 200 or another
  range starts over, 416 drops the part. Every mirror in up to 4 rounds, 2/4/8 s pauses, cancel stops
  at once; the part is deleted only when every round failed. NetResilienceTest.
- Release notes v1.5.2 cover the slow-internet gate, mirror fallback, resumable downloads, search,
  categories off, lyrics add, likes, seek line and the quiet Spotify 403 handling. No OkHttp or Happy
  Eyeballs in 1.5.2 (owner: out of scope for now).

## Checked locally for 1.5.2 (sandbox, ARM, aapt2 override; work/nv152.sh, nv152c.sh)
- Every commit above compiles (main + unit test sources, built from git archive of each commit).
- JVM + Robolectric unit tests (:app:testGithubDebugUnitTest): 238 tests in 53 classes, 0 failures.
- Bot: pyflakes clean, 113 unittest tests OK, scripts/catalog/check.py valid.
- Lint (githubDebug): 0 errors, 0 fatal; warnings only (UnusedResources from older strings, UseKtx,
  ObsoleteSdkInt, VectorPath, AppBundleLocaleChanges) and AutoboxingStateCreation hints.
- R8 release builds (assembleGithubRelease, assembleMyketRelease, unsigned locally): see Released.

## Remaining / not verified
- No real device here: the seek line, heart, lyrics sheet (keyboard over a bottom sheet on A04),
  search speed with a real catalog, all only in Robolectric/JVM tests.
- Not tried on real Iranian networks (MCI, Irancell, Rightel, TCI, filtered Wi-Fi) or a throttled
  link: the download gate, playback retries, mirror order and resumed downloads are checked only in
  JVM tests; the 30-120 s buffer and the next-song read-ahead cost on a weak A04 are unmeasured.
- The Spotify Web API search stays off in practice until the Spotify app owner has Premium; covers come
  from the other sources. The bot's /search says so.
- Categories come back with "flags": {"categories": true} in app-config.json or DEFAULT = true.
- Older items from 1.5.1 remain: baseline profile not copied into app/src/main/baseline-prof.txt;
  mood-tuning branch unpushed.

# 1.5.1 handoff (history)

Repo hadidevelop/nava-music. App Aviko Beat (اویکو بیت). applicationId com.navamusic.app and the release
key (cert SHA-256 53018395...ef36) are unchanged on purpose. Signing happens only in release.yml from
the NAVA_KEYSTORE_* secrets. Work branch: `wip-1.5.1` (15 commits on v1.5.0 = 4bb96b4, then origin/main
merged in 66af149: bot-only commits a2ac521..fcb5062, catalog.json and one media file, no conflicts).
The bot commits to main all the time, so merge main into the branch again before fast-forwarding main.

## Done in 1.5.1 (branch wip-1.5.1)
- ef77d97 Playback fix: hand-written listener wrapper in SessionPlayer passes every Player.Listener
  event to the media session (SessionListenerTest).
- 26a2bf0 Network back to 1.4.0 behaviour, nothing VPN-specific (MirrorFallbackTest).
- 31095c1 Covers: a saved picture bumps only the player, mini bar and notification; list covers keep the
  1.4.0 retry rule.
- c661391 Version 1.5.1 (code 7).
- 8e11c63 Glass: one flat dark translucent tint, no rims, gloss or grain (kept cheap for 60 fps on A04).
- a848eb6 Search: catalog songs only (CatalogSearchTest).
- e4099ef Home most played capped at 5 (NavaHome.MOST_PLAYED_MAX).
- c4605dc Bot: caption hashtags become catalog `tags`; song card «میکس‌ها» button (112 bot tests).
- bf2fce3 Mixes: catalog songs only, one mix per hashtag, mood hashtags fill mood mixes (CatalogMixesTest).
- 649fff1 CI release-size job removed (owner's decision).
- efb6f6a Catalog/app-config freshness: the copy with the highest serial wins, 4 s race
  (CatalogFreshnessTest).
- 886226f Phone-song «حال‌وهوا» menu entry removed.
- 2621a20, 8b71e99, 969d9c7 Settings dedication iterations (card, then WIP footer).
- e5c3a3b Settings footer final: at the very end of Settings, no card, centered and muted. iran_map.xml
  is now a stroked outline of the border (viewport 938x853, stroke 38 units = about 1 dp at 24 dp),
  drawn at 24x22 dp; «ساخته شده با ❤️ برای مردم ایران زمین» 12 sp, maxLines 1, no wrap, no ellipsis,
  autoSize steps down to 8 sp only when a large system font would not fit; «نسخه ۱.۵.۱» from
  BuildConfig.VERSION_NAME (footer_version + footerVersion: Persian digits, dots kept) at 11 sp.
  The heart stays the only emoji (EmojiTest). SettingsFooterTest (720 px = 360 dp xhdpi, font scale
  1 and 1.3, records build/shots/settings-footer.png with -Proborazzi.test.record=true),
  FooterVersionTest.
- Release notes: docs/release-notes/v1.5.1.md (Persian first, then English).

## Checked locally for 1.5.1 (sandbox, ARM, aapt2 override)
- JVM + Robolectric unit tests (:app:testGithubDebugUnitTest): 204 tests in 45 classes, 0 failures.
- Bot: pyflakes clean, 112 unittest tests OK, scripts/catalog/check.py valid.
- Lint (githubDebug): 0 fatal, 1 error (SuspiciousIndentation in Catalog.kt, fixed in 9a3ef13), 34 warnings.
- R8 release builds of both stores (assembleGithubRelease, assembleMyketRelease, unsigned locally): OK.

## Released
- v1.5.1 tag on 04d1633 (main fast-forwarded to it). CI run 48994283841 green on 04d1633 (build,
  emulator; macrobenchmark failed once in the harness, scrollAllSongs "no renderthread slices in
  trace", green on re-run attempt 2). Bot tests 48994283505 green. Release build 48997621907 green.
- https://github.com/hadidevelop/nava-music/releases/tag/v1.5.1 (Latest): Aviko-Beat-1.5.1-arm64-v8a-release.apk,
  -armeabi-v7a-release.apk, -universal-release.apk, Aviko-Beat-1.5.1-myket.apk, SHA256SUMS. All four
  verified with apksigner (v2+v3, cert SHA-256 53018395...ef36), com.navamusic.app versionCode 7.
- The CI smoke screenshot 11-settings-end shows the player sheet still open, not Settings (smoke.py
  step order); the footer was checked in Robolectric (SettingsFooterTest, ShowcaseTest 14-settings-end).

## Remaining
- Real-device checks on a Galaxy A04 were not possible here: 60 fps with the flat glass, playback
  notification and controls, covers on Iran networks with and without VPN, footer look at 720 px
  (checked only in Robolectric).
- The generated baseline profile is still not copied into app/src/main/baseline-prof.txt.
- Mood thresholds are untested on real music; branch `mood-tuning` is still unpushed work from 1.5.0.

# 1.5.0 handoff (history)

Repo hadidevelop/nava-music (the repo keeps its name). App name: Aviko Beat (اویکو بیت); earlier
Nava, then Beato Music. applicationId com.navamusic.app and the release key (cert SHA-256
53018395...ef36) are unchanged on purpose, so every version installs over the last.
Work branch: `wip-1.5.0` (from main 19266bf); `wip-1.3.0` was fast-forwarded to the same commit.
Second branch `mood-tuning` (from the last wip-1.5.0 commit): mood thresholds and the bot mood button,
to be pushed only after v1.5.0 is released.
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
- b8cc56c Sort of the phone songs list kept in DataStore (plain datastore-core 1.3.0 with a small
  key=value text file, filesDir/datastore/list_sorts.txt, not Preferences DataStore: that one brings a
  shaded protobuf library and the release-size job wants the armeabi-v7a APK smaller than 1.3.0).
  Read on IO from Nava.init; the songs list is not drawn until the read finished (state null), so no
  flash of the default order; Robolectric reads it synchronously. The Library songs list is the only
  list with a sort menu today; new ones add a key in ListSorts. ListSortsTest (restart = second store
  on the same file).
- cb7b2fb "Wrong cover" (کاور اشتباه است): never on catalog songs (song menu, player menu, catalog
  menu); on phone songs only when Artwork.songCoverOrigin says ONLINE (no manual cover, the file has
  no picture of its own or it was blocked, an online cover is saved). Rule in art/CoverReport.kt,
  CoverReportRuleTest. Artwork.reportWrongCover(item/url) are no longer called from the UI.
- e7edce4 Covers with a VPN (user report: VPN exit abroad, no covers). Findings from reading the code
  (not reproduced on a device): (1) no "in Iran" detection exists, all sources were already raced,
  but a picture found for a song was downloaded one way after another (host, mirrors, wsrv proxy),
  2.5 s connect + 5 s read each, so an Iranian image host that hangs from abroad (or a Western CDN
  filtered in Iran) held every picture back and kept one of the three lookup slots busy; (2) an
  Iranian WordPress site that answers 200 with an HTML block page, and the Spotify search in builds
  without credentials (returns nothing without asking), counted as "answered, not found", which could
  turn a network failure into a "not found" miss kept 6 h to 7 days and never retried on a network
  change; (3) Android marks VPNs as metered by default, so CoverFillJob (NETWORK_TYPE_UNMETERED)
  never ran while a VPN was on; (4) goodHost (the mirror that answered last) survived network
  changes. Fix: picture downloads raced (Mirrors.raceBest, 9 s cap); WordPress answers must be a JSON
  array (CoverSearchJson.wordpressAnswer); Spotify search not a source without credentials
  (CoverFinder.activeSources); a VPN going on or off (routeChangedAt) retries not-found misses older
  than 2 min and schedules a one-off fill (CoverFillJob.scheduleSoon); the fill job asks for any
  network and checks Wi-Fi itself, a VPN over Wi-Fi allowed (FillNetwork); goodHost reset on network
  change; a miss that changes kind restarts its backoff. Strict matching unchanged. CoverNetworkTest.
- 95c479d Player cover of catalog songs (user report: "Nakhla" has a cover on Home, none in the
  player). Cause found: the player read a catalog song only from MediaItems.catalogItems, an in-memory
  map filled when this run queued it; for any other item (a queue the session kept, an item built
  before the catalog loaded) it fell back to ArtModel.OfName("", title), and a name lookup without an
  artist never finds a cover. Now MediaItems.catalogItem looks in the catalog, then the downloads,
  then rebuilds the item from its queued metadata (artworkUri = coverUrl), which gives the same cover
  key as Home (id + repo path, any mirror). Artwork.arrived / retryTick bump (debounced 600 ms) when a
  picture is saved, so covers still on the placeholder (player, mini bar) load it. CatalogFallbackTest.
- a537895 Notification / Now Bar (user report from a Galaxy A04: only Previous and Play, no cover).
  The session now wraps the player in SessionPlayer: COMMAND_SEEK_TO_NEXT(_MEDIA_ITEM) always
  available; Next at the end of the queue adds the rest of the song's list (catalog order, or the
  library in its saved sort, QueueLogic.continuation, at most 20, already-queued skipped) or starts the
  queue over. Cover: PlaybackService.fillArtwork puts the current item's cover into artworkData (JPEG,
  at most 512 px, NotificationArt) from Artwork (same source as Home), on every track change and when
  a cover arrives later (Artwork.arrived), via replaceMediaItem (same uri, no re-prepare; the extra
  PLAYLIST_CHANGED transition is ignored for play counting); the bytes are dropped from an item when
  playback leaves it. SessionNextTest; SessionCommandsTest (Robolectric).
- 9e34673 Merge of origin/main (0da74be: bot Spotify draft add and remove, catalog Jang Setiz and its
  pin). No conflicts: main only touched catalog/catalog.json and bot/spotify-drafts.json (net no
  change). versionName 1.5.0, versionCode 6 (v1.4.0 was 5).
- Release notes v1.5.0 (fa and en) list the four fixes above.
- 9d5cce4 (pushed by the owner) merge of origin/main 403b4ae into wip-1.5.0.
- Size fix. CI run https://github.com/hadidevelop/nava-music/actions/runs/48973357043 on 9d5cce4:
  build and bot tests green, release-size red: armeabi-v7a signed with the check key 3,005,032 bytes
  against 1.3.0 re-signed 2,978,929 (+26,103). The dex grew about 45 KB since 1.4.0 (mood mixes,
  DataStore, cover work); the other entries were the same as in 1.4.0. DataStore stays (plain
  datastore-core, its only dependencies are coroutines, stdlib, tracing and annotation; no okio, no
  serialization, no protobuf). Three changes, nothing removed from the app:
  - 811d78b Estedad cut further (scripts/fonts/subset_estedad.py, can run again on its own output):
    Basic Latin + Latin-1, Persian letters and the Arabic letters and marks seen in Persian text, both
    digit sets, separators, ZWNJ/ZWJ/LRM/RLM and direction controls, the strings' punctuation; only
    the OpenType features shaping turns on by itself (ccmp locl rlig liga clig calt rclt init medi
    fina isol curs kern mark mkmk dist); dropped: small caps, old-style/tabular figures, fractions,
    stylistic sets, aalt (the app sets no font features). 1084 -> about 400 glyphs per weight, files
    78.9 KB -> 36.7 KB, packed (deflate 9) 45.2 KB -> 22.1 KB each, about 92,400 bytes for the four.
    Checked with HarfBuzz: every string resource and every catalog text shapes to the same glyphs and
    positions as before in all four weights. Estedad has no Reserved Font Name, so the name stays; the
    copyright and license name records are kept. FontCoverageTest (JVM) reads each font's cmap and
    fails if a character of any strings.xml (all locales), the Persian alphabet, both digit sets or
    ASCII is missing. Other characters (other scripts, Latin Extended) fall back to the system font.
  - ba6a31f packaging excludes /META-INF/androidx/**/LICENSE.txt (the same Apache 2.0 text once per
    AndroidX library, 3,746 bytes each in the APK; 7 in 1.4.0, 8 with datastore-core, about 30,000
    bytes). assets/licenses/Apache-2.0.txt still ships.
  - f6b0f5f launcher bitmaps (mipmap-*/ic_launcher*, drawable-xxxhdpi/ic_launcher_foreground and
    _monochrome) as lossless WebP, pixel for pixel equal (fully transparent pixels aside),
    58,999 -> 26,296 bytes (stored, so 32,703 bytes less in the APK).
  Estimate together about 155,000 bytes less: about 2,850,000 bytes, roughly 129 KB under 1.3.0
  (estimated by packing the files, not measured: no Gradle here). R8 rules have no -keep of their
  own, so the dex was left alone.
- Macrobenchmark job (CI run https://github.com/hadidevelop/nava-music/actions/runs/48976219083 on
  427271a: build, release-size (-122,038 bytes), emulator green; macrobenchmark red, which is
  continue-on-error so the run shows success). It was red the same way before 1.5.0: run #58
  (https://github.com/hadidevelop/nava-music/actions/runs/48956163029, main 8c70131, the v1.4.0 merge,
  an ancestor of origin/main 403b4ae) also failed the macrobenchmark step with the same "did not produce
  a profile" warning; run #68 on 9d5cce4 too. The logs need a GitHub sign-in, so the exact stack of the
  older runs was not read. Two causes, both in the harness, none in the app:
  - b8b46d4 scrollHome: StaleObjectException in switchTabs (Journeys.kt). By.text("خانه") and
    By.text("کتابخانه") are not unique: each is also the large title (LargeTitle, heading) of its own
    page, and the page is earlier in the node tree than the tab bar, so findObject returns the title.
    After a tab click, waitForIdle can return before the switch has drawn; the next find then picks the
    title of the page that is leaving (AnimatedContent keeps it during its exit), it is removed a frame
    later and click() throws. Slower frames on the software-rendered x86 emulator widen the race, which
    fits it showing up more with the heavier 1.5.0 pages, but the race was there in 1.4.0. Fix: tabs
    are picked as the lowest match on screen (the tab bar is at the bottom), every tap finds its node
    right before the click and finds it again after a StaleObjectException (5 s, short pauses with
    waitForIdle), and each switch waits (3 s, not fatal) until the old page's title is gone.
    openAllSongs and the intro skip use the same tap. The tab node itself is not recreated by the
    app: Tab() has no key, list or DataStore input, the sort DataStore is read only in the songs page
    and the PlaybackService queue continuation, so nothing app-side was changed.
    Compiled with kotlinc against benchmark-macro 1.5.0 and uiautomator 2.4.0 (the version Gradle
    resolves: benchmark-macro 1.5.0 depends on 2.4.0 and MacrobenchmarkScope extends its
    UiAutomatorTestScope, the build file's 2.3.0 is overridden).
  - e437753 no profile: the generator worked ("ok in 333 s"), but collect(includeInStartupProfile =
    true) names its file BaselineProfileGenerator_generate-startup-prof.txt (benchmark-macro 1.5.0
    BaselineProfiles.reportResults), and bench.py only looked for *-baseline-prof*.txt. It also pulled
    the device folder once at the end, after the generator's run had emptied it (Outputs clears its
    folder when a new instrumentation process starts), so the StartupBenchmark JSON and traces were
    lost. Now each run is pulled into bench-out/<Class>/ right after it, and both names are looked
    for. The missing profile only ever warned; the job failed because of the test failure alone.

## Remaining
- Push b8b46d4 and e437753 (and this HANDOFF) and check the macrobenchmark job; if scrollHome or
  scrollAllSongs still fail in the harness, read the uploaded bench-out (instrument output per class).
  The generated profile (startup-prof.txt) is not copied into app/src/main/baseline-prof.txt yet.
- Release 1.5.0: push wip-1.5.0, wait until every CI job is green on its last commit (ci.yml build,
  release-size, emulator, macrobenchmark (continue-on-error); bot-tests.yml), then fast-forward main
  to it (merge main again first if the bot committed meanwhile, and wait for CI again) and push tag
  v1.5.0; release.yml publishes the signed APKs (universal, armeabi-v7a, arm64-v8a, myket) and
  SHA256SUMS with NAVA_KEYSTORE_*. Never with a debug key; if CI is red, do not tag.
- Then push branch `mood-tuning` (mood thresholds, bot mood button; see its own HANDOFF section).
- Not verified here (no Gradle/AGP in the sandbox): the Gradle build itself (the new datastore-core
  dependency resolving, R8 with it), lint, Robolectric tests (SmokeTest, screenshots,
  SessionCommandsTest), the emulator smoke test, the release-size check after the size fix (estimate
  above; the real number comes from the next CI run), and anything on a real phone.
- Real-device checks on a Galaxy A04 (never done): 60 fps, covers on Iran networks without VPN and
  with a VPN abroad, the Now Bar Next button and cover, the sort surviving a kill, Downloads after
  restart, footer fit at 720 px, MoodJob cost.
- Mood: thresholds still untested on real music (tuned on the mood-tuning branch from reasoning and
  synthetic tests only). A small TFLite model (under 3 MB, armeabi-v7a) was not added. Catalog songs
  are classified only by tag and words.
- Older release notes (v1.2.0 to v1.4.0) keep the names of their time on purpose.

## Known issues
- A download made before 1.5.0 whose song has left the catalog has no details and is not listed.
- Mood screen plays phone songs and catalog songs as separate queues (catalog first).
- The VPN cover causes above come from reading the code; the user's exact case was not reproduced.
- Next at the end of a queue adds up to 20 songs to the queue (visible in the queue pane).
- A cover arriving bumps every placeholder cover on screen to load again (debounced); on a long list
  with many lookups this is some extra disk reads.
- Media3 may still show a phone song's embedded picture from the file before fillArtwork replaces it
  with the same picture at 512 px; harmless.
- Fonts: text in scripts the subset does not have (Latin Extended beyond Latin-1, Urdu or Arabic
  letters outside Persian use, Cyrillic, emoji) is drawn in the system font. If a new string needs a
  new character, add it in scripts/fonts/subset_estedad.py and run it on the original Estedad files
  (the current ones no longer hold the dropped glyphs); FontCoverageTest tells when that is needed.

## Brief (the user's full prompt for this round)
"""
Continue work on github.com/hadidevelop/nava-music, an Android music player named "Aviko Beat" (Persian: اویکو بیت). Kotlin, Jetpack Compose, package and applicationId com.navamusic.app (never change it or the signing key), minSdk 24, targetSdk 37, Persian RTL first. Fetch first and read HANDOFF.md.

State: branch wip-1.5.0 (6a0de97) holds 1.5.0: rebrand, Telegram long-poll listener that re-dispatches itself, no bot reply keyboard, Spotify /search with confirm, Settings without the Licenses section, Library Downloads instead of Folders, Iran map footer at the end of Settings, heuristic on-device mood mixes. main (ffef0fa) has newer bot commits. v1.3.0 and v1.4.0 are already released.

Do, as small buildable commits pushed after each:
1. Persist the "sort by" choice for the user's phone songs (and every list with a sort menu) in DataStore so it survives leaving or killing the app; restore it before the first list render. Add a test.
2. The "wrong cover" action must not appear on Aviko Beat catalog songs (published by the owner via the bot); show it only for phone songs whose cover came from an online lookup.
3. Merge origin/main into wip-1.5.0. Wait until every CI job is green on that same commit (ci.yml build, release-size, emulator, macrobenchmark; bot tests). Then fast-forward main and push tag v1.5.0 so release.yml publishes signed APKs (universal, armeabi-v7a, arm64-v8a, myket) and SHA256SUMS using the NAVA_KEYSTORE_* secrets. Never sign with a debug key. If CI is red, do not tag; fix or report.
4. Tune mood thresholds, add a mood button to the bot admin flow; optionally a small on-device model under 3 MB that runs on armeabi-v7a.

Rules: commit as Aviko Beat <dev@avikobeat.local>; pin action SHAs; no emoji; plain comments; never the names Hadi, Arman or Hark in app-visible text. Never download audio from Spotify, YouTube or anywhere else; Spotify is metadata and covers only. The app must work in Iran without a VPN: Iran-reachable sources first, short timeouts, parallel races, offline cache. Covers must be the exact song's own cover (strict matching, placeholder when unsure). Target Samsung A04 (720x1600, armeabi-v7a, Android 13/14) at 60 fps. Stop and report if the same failure repeats more than twice. Keep HANDOFF.md updated (done items with SHAs, remaining work, known bugs, this prompt). Report the release link, APK links and sizes, CI run URLs, and anything untested.
"""

Added during the round (user reports, done above): release-size red on 9d5cce4, fixed by
811d78b, ba6a31f, f6b0f5f (fonts, AndroidX license copies, launcher WebP;
DataStore kept); covers must load with a VPN too (e7edce4); the player must show the same cover as Home for catalog songs such as "Nakhla" (95c479d); the
notification must always have Next and a cover (a537895).
Macrobenchmark red on 427271a (StaleObjectException in switchTabs, no profile found): harness causes,
fixed by b8b46d4 and e437753 (see Done in 1.5.0).
