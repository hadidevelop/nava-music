# 1.3.0 handoff

Branch: `wip-1.3.0` (repo hadidevelop/nava-music). Main is still 1.2.0 (e6b4eb1).

## Done (branch wip-1.3.0)
- b9bd3d8 library cache on disk + diff, grouping on Default, cached collation/search keys; covers: no hardware copy for list sizes, MediaStore album art before file parsing (pre-Android-10), songs without art remembered, network search delayed 350 ms; sheet always settles; top bar removed (back button kept); CI workflow + emulator smoke test.
- 2c198fb softer glass (lens, springs, two-spring droplet capsule without its own blur, low-end detection, tab bar fades with sheet).
- f0cd396 Iran: source order, cover finder race (answers at first best match), mirrors raced (jsDelivr cdn/gcore/fastly, raw, github, optional NAVA_MIRROR_BASE), short timeouts; version 1.3.0 (code 4).
- 2ef1f3a play-from-link removed. 7d21d4f New tab = Nava songs only. a0cd48d + 276cf1c Settings redesign.
- c373092 Telegram bot workflow + README. e9fb4d1, 0e41bc1 tests (strict covers, cache, sheet settle). 8b786c1 cover prefetch in songs list.
-## Remaining
- Emulator smoke job: make it stable (try api-level 33 or 30, target google_apis, drop the ram-size/heap-size/disk-size lines added in 21ca34a, or keep -noaudio off; the emulator dies when audio starts). Then all CI jobs green on one commit.
- Release v1.3.0 was NOT tagged (CI not fully green). When CI is green on a commit: fast-forward main to it, tag v1.3.0 on that same commit, push the tag; release.yml publishes signed APKs + SHA256SUMS.
- Real-device checks on a Galaxy A04 (not done): 60 fps glass, sheet drag, cover speed, Iran networks without VPN.
- Telegram workflow runs only from main (schedule); test it once secrets TELEGRAM_BOT_TOKEN and TELEGRAM_ALLOWED_IDS are set.
- Optional: prefetch in album/artist grids.

## Known bugs / risks
- Emulator smoke instability (infrastructure, see above).
- Cover finder keeps unfinished lookups running in a background scope until their own socket timeouts (bounded, about 8 s).

when a song started playing.
- Signing verified: manual Release build run 48845438491 on 5ae2b2c signed all three APKs with the release key (certificate SHA-256 53018395dd0e6dec183419731277e3ddcf6304d55e82c6da7fee52d2b793ef36), so the NAVA_KEYSTORE_* secrets exist.

## Remaining
- Get CI green (unit tests, lint, emulator smoke) on the branch head; fix what it finds.
- docs/release-notes/v1.3.0.md (release.yml needs it), then merge to main (fast-forward) and tag v1.3.0 only after CI passed on that same commit; check that release.yml logs "Signing with the release key" and apksigner output.
- Pin action SHAs in release.yml.
- Nice to have: album/artist grids prefetch; disk thumbnail cache for API 29+ is MediaProvider's own.

## Prompt for another tool
Continue the 1.3.0 work on branch `wip-1.3.0` of github.com/hadidevelop/nava-music, an Android music player (Kotlin, Jetpack Compose, package com.navamusic.app, minSdk 24, targetSdk 37, Persian RTL). Read HANDOFF.md "Remaining" and do each item as a small buildable commit, pushing after each. Build, lint, unit tests and the emulator smoke test run only in GitHub Actions (`.github/workflows/ci.yml`); pin action SHAs. Commit as `Nava Music <dev@navamusic.local>`. No AI-sounding comments, no emoji, and the names Hadi, Arman, Hark must not appear in app-visible text. The app must work in Iran without a VPN: Iran-reachable sources first, short per-source timeouts, parallel races, never block the UI on a host, everything usable offline from cache. Covers must be the exact song's own cover (strict artist+title match, never remix/live/other song/generic picture; placeholder when unsure). Target device: Samsung A04 (720x1600, 32-bit armeabi-v7a, Android 13/14), 60 fps. Release: bump to 1.3.0, merge to main only after CI passes on that same commit, tag v1.3.0 so `.github/workflows/release.yml` builds signed APKs (universal, armeabi-v7a, arm64-v8a) + SHA256SUMS with the NAVA_KEYSTORE_* secrets; never sign with a debug key; if the secrets are missing, do not tag and report it.
