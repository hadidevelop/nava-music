# 1.3.0 handoff

Branch: `wip-1.3.0` (repo hadidevelop/nava-music). Main is still 1.2.0 (e6b4eb1).

## Done
- 76aa1e5-ish (first wip commit, see `git log`): library cache on disk (shown at once, MediaStore diff after), grouping on Dispatchers.Default, collation keys and search keys cached (sorting no longer runs regex/NFD per comparison), covers: no hardware-bitmap copy for list sizes, pre-Android-10 album art from MediaStore before opening the file, songs without embedded art remembered across starts, online search delayed 350 ms so fast scrolling asks nothing, prefetch API (`Artwork.prefetch`), player sheet always settles (UNDISPATCHED drag moves, `dragging` flag, safety settle), opaque sheet base, small glass top bar removed everywhere (back button kept), CI workflow `.github/workflows/ci.yml` (unit tests, lint, debug build, emulator smoke `scripts/ci/smoke.py`).

## Remaining
- A) sheet: tab bar fade while sheet moves; verify cover follows drag; UI test for drag-release settling (`PlayerSheetState.settleTarget` + compose test).
- B) remove play-from-link (LinkSaver, LinkDialog, intent filters VIEW/SEND, strings, settings, recentLinks).
- C) New tab: Nava catalog songs only.
- D) Settings redesign: grouped sections, icons, short descriptions, glass look, small screens.
- E) Telegram bot workflow (scheduled getUpdates, TELEGRAM_BOT_TOKEN, TELEGRAM_ALLOWED_IDS, 20 MB limit, mutagen, scripts/catalog/add_song.py, commit catalog.json, reply; skip cleanly without secrets) + README setup.
- Speed: prefetch wired into song lists; cover finder race (return as soon as the best finished source matches); catalog mirrors raced in parallel with short timeouts.
- Smooth glass: softer AGSL (less bend/chroma), low-end detection (32-bit only ABI / low RAM) without lens and with cheaper blur, tab capsule as two-spring droplet without its own blur pass, gentler press spring.
- Iran without VPN: source order (catalog/index/Iranian sites first, Spotify later), jsDelivr alternates (fastly/gcore), optional Iranian mirror base from build env.
- Exact covers: keep strict CoverMatch; add tests rejecting remix/live/other artist/album-only.
- Tests, version bump 1.3.0 (code 4), release notes docs/release-notes/v1.3.0.md, merge to main after CI passes on the same commit, tag v1.3.0 (release.yml signs with NAVA_KEYSTORE_*; never debug key; do not tag if secrets missing).

## Known bugs
- none confirmed yet beyond the user reports above; CI not yet green on this branch.

## Prompt for another tool
Continue the 1.3.0 work on branch `wip-1.3.0` of github.com/hadidevelop/nava-music, an Android music player (Kotlin, Jetpack Compose, package com.navamusic.app, minSdk 24, targetSdk 37, Persian RTL). Read HANDOFF.md "Remaining" and do each item as a small buildable commit, pushing after each. Build, lint, unit tests and the emulator smoke test run only in GitHub Actions (`.github/workflows/ci.yml`); pin action SHAs. Commit as `Nava Music <dev@navamusic.local>`. No AI-sounding comments, no emoji, and the names Hadi, Arman, Hark must not appear in app-visible text. The app must work in Iran without a VPN: Iran-reachable sources first, short per-source timeouts, parallel races, never block the UI on a host, everything usable offline from cache. Covers must be the exact song's own cover (strict artist+title match, never remix/live/other song/generic picture; placeholder when unsure). Target device: Samsung A04 (720x1600, 32-bit armeabi-v7a, Android 13/14), 60 fps. Release: bump to 1.3.0, merge to main only after CI passes on that same commit, tag v1.3.0 so `.github/workflows/release.yml` builds signed APKs (universal, armeabi-v7a, arm64-v8a) + SHA256SUMS with the NAVA_KEYSTORE_* secrets; never sign with a debug key; if the secrets are missing, do not tag and report it.
