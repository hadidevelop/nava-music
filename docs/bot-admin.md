# Telegram bot admin panel

The bot (`scripts/catalog/telegram_bot.py`, run by `.github/workflows/telegram.yml`)
adds songs sent to it and has an admin panel behind `/admin`. Everything it
changes is a commit on `main` (catalog/ and bot/ only), validated first, listed
in the pinned issue "Bot audit log" and undoable with `/undo`.

## Who may use it

- Owners: the Telegram ids in the `TELEGRAM_ALLOWED_IDS` secret, plus owners
  added with `/addowner`.
- Editors (`/addeditor`): songs, curation and in-app messages. Not app control,
  release, CI, backup, undo or roles.
- Everyone else is ignored. `bot/roles.json` keeps only keyed hashes of ids.

## Commands

| Command | What it does |
|---|---|
| /admin | Main menu |
| /songs [text] | List songs, or search title/artist/album |
| /album [name] | Pick songs and give them one album |
| /curate | Shelves, playlists, song and artist of the day, Home order, artist pages |
| /messages | Banners, announcements, one-time popups, what's new |
| /config | Update prompt, maintenance, feature flags, default settings, mirrors, cover sources, kill switch |
| /status | Catalog serial on each mirror, last CI run on main, latest release, bot uptime |
| /mirrors | Which mirrors have the latest catalog and app config; purge jsDelivr |
| /stats | jsDelivr hits and GitHub download counts (public numbers; the app sends nothing) |
| /ci | Run CI on main |
| /release | Release info; publish the version on main after two confirmations |
| /backup | Catalog as a zip in the chat (json, covers, lyrics; audio stays in the repo) |
| /undo | Undo the last change |
| /roles, /addeditor id, /addowner id, /removerole id | Access |
| /flag name on\|off | Any feature flag |
| /whoami | Your id and role |

From a song's card: edit title, artist, album, genre, year; new cover (send a
photo), cover lookup online (exact song only), remove cover; lyrics (plain text,
LRC with time tags, or an .lrc file); hide/show; publish time; explicit mark;
pin on Home; song of the day; add to shelves and playlists; delete (owners).

Uploads: send audio files (up to 20 MB each). The caption may hold
`عنوان:`, `خواننده:`, `آلبوم:`, `سبک:`, `سال:`, `زمان:` (publish time, Tehran),
`بزرگسال: بله`, `پنهان: بله`. Files sent together share the first caption.

## Release

`/release` then "انتشار نسخه از main" checks: the version in
`app/build.gradle.kts` has no tag yet, CI is green on that exact commit, and
`docs/release-notes/v<version>.md` exists. The final button works for five
minutes and only while main is still that commit. It then creates the tag and
starts `release.yml` on it, which refuses to publish without the release key
(no debug key).
