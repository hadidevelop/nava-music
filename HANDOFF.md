# 1.3.0 handoff

Branch: `wip-1.3.0` (repo hadidevelop/nava-music). Main is still 1.2.0 (e6b4eb1).

## Done (branch wip-1.3.0)
- Earlier: library cache, glass, Iran source order and races, settings redesign, Telegram bot, tests (see git log up to ec9e7fb).
- 46e6d27 CI: emulator smoke on API 30 google_apis x86_64, Vulkan off, default emulator memory (21ca34a reverted), Maven downloads retried (scripts/ci/gradle-retry.sh, gradle.properties), the emulator job uses the build job's APK.
- c1bffa9 release.yml: a tag build fails unless every APK verifies with the release certificate (SHA-256 53018395...ef36); there is no debug-key fallback (build.gradle.kts signs only with NAVA_KEYSTORE_FILE).
- db36b90 on main: Telegram workflow on the default branch (scheduled runs only come from there). 6279d8f: clears a webhook that blocks getUpdates, rebases before pushing.
- b67ba81 (+ce8fa1d) now-playing cover keyed by track: placeholder at once on a new track, stale loads dropped; TrackCoverTest.
- 85d1c9d now-playing swipe: right = next, left = previous, cover follows the finger, spring on or back; mini bar uses the same direction. CoverSwipeTest.
- 09caab9 covers: per-source 3.5 s, connect 2 s / read 3 s, lookups deduplicated and 3 at a time, player covers without the list delay, next/previous prefetch, generic pictures rejected, decode and save at display size, album/artist prefetch.
- 28b1bfe settings: every value choice (on/off too) opens a bottom sheet.

## Remaining
- Real-device checks on a Galaxy A04 (not done): 60 fps swipe and glass, cover speed on Iran networks without VPN.
- Telegram bot: works (green run, 0 pending updates); send it an audio file to see a song added.
