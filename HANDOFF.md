# 1.5.0 handoff

Repo hadidevelop/nava-music. App name: Aviko Beat (اویکو بیت); earlier Nava, then
Beato Music. applicationId com.navamusic.app and the release key (cert SHA-256
53018395...ef36) are unchanged on purpose, so every version installs over the last.
Work branch: `wip-1.5.0` (from main 19266bf). Releases v1.3.0 and v1.4.0 are out.
The Telegram bot commits to main all the time ("admin: ...", "catalog: ..."), so
merge main into the branch before fast-forwarding main.

## Done in 1.3.0 / 1.4.0 (see git log and docs/release-notes)
- Now-playing swipe right = next, left = previous, any layout direction (85d1c9d, CoverSwipeTest).
- Covers: embedded and MediaStore first, disk cache, cache hits without delay, debounce only online,
  raced sources with short timeouts, prefetch of the next rows, strict matching (09caab9, da815a2).
- Emulator smoke on API 30 google_apis, 21ca34a reverted (46e6d27).
- release.yml: signed with NAVA_KEYSTORE_* only, fails on a debug or other certificate (c1bffa9).
- Spotify links in the bot: metadata only (Web API, oEmbed fallback), never audio; draft waits for
  the owner's audio file (spotify-import, dc4aa11).

## Done in 1.5.0 (branch wip-1.5.0)
- 46fbf26 Aviko Beat name everywhere user-visible (strings fa/en, launcher label, About, bot replies,
  README, LICENSE, docs, release asset names Aviko-Beat-<v>-<abi>-release.apk, release title).
  Bot commit author Aviko Beat <dev@avikobeat.local>. Telegram listener: one run long-polls ~5h45m
  (TELEGRAM_LISTEN_SECONDS 20700, timeout-minutes 355), backoff up to 60 s on network errors, button
  presses can not end the loop, next run dispatched at the end, 15-minute cron as a watchdog.
  Bot sends no reply keyboard any more; remove_keyboard once per chat per run (/start always).
- b6ddc93 Settings: Licenses (مجوزها) row, sheet and strings removed. License texts remain in
  assets/licenses inside the APK. Runtime permission requests (READ_MEDIA_AUDIO / READ_EXTERNAL_STORAGE,
  POST_NOTIFICATIONS) are unchanged in MainActivity / Library.
- cd0a3e0 Library: Downloads replaces Folders. filesDir/offline/<id>.audio + <id>.json (details,
  downloadedAt) + <id>.cover (picture). Older downloads without .json are named from the catalog and
  get their .json written. FolderScreen, Screen.FolderDetail, LibraryGrouping.folders, Folder,
  ic_folder, lib_folders and lib_downloaded removed. DownloadIndexTest.
- 6893201 version 1.5.0 (code 6), docs/release-notes/v1.5.0.md.

## Remaining
- Real-device checks on a Galaxy A04 (never done): 60 fps, cover speed on Iran networks without VPN,
  Downloads list after restart, offline covers of downloads.
- Older release notes (v1.2.0 to v1.4.0) keep the names of their time on purpose.

## Known issues
- A download made before 1.5.0 whose song has since left the catalog has no details and is not listed
  (the file stays; it still plays from a queue that already holds it).

## Continuation prompt
Continue work on github.com/hadidevelop/nava-music (Android music player "Aviko Beat", Kotlin, Jetpack
Compose, package com.navamusic.app, minSdk 24, targetSdk 37, Persian RTL first). Use the GitHub connector
with the github-cli skill. Fetch first; read HANDOFF.md. Keep applicationId and the release key. Commit as
`Aviko Beat <dev@avikobeat.local>`, small buildable commits, pin action SHAs, no emoji, plain comments.
The app must work in Iran without VPN (Iran-reachable sources first, short timeouts, offline cache).
Target Samsung A04 (720x1600, armeabi-v7a, Android 13/14), 60 fps. Merge main (the bot commits there)
before releasing; release only when every CI job is green on one commit: fast-forward main and push the
`v<appVersionName>` tag so release.yml publishes signed APKs and SHA256SUMS. Keep HANDOFF.md updated.
