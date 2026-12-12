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

## Import from Spotify

The bot reads a public Spotify link (open.spotify.com/track/..., a
`spotify:track:` URI or a spotify.link short link) without any Spotify
account or key: title, all artists, album, release date and year, track
number, duration, explicit mark and the largest cover. Three public pages
are read and merged (the track page's meta tags and embedded JSON, the
embed page's JSON, oEmbed), so when one fails the others still count; the
answer lists any field none of them had. ISRC is not on Spotify's public
pages; it is taken from Deezer's public API only for the exact same
recording. Audio is never taken from Spotify.

Lyrics come from LRCLIB (lrclib.net) for the same song only: same title,
same version (never a remix, live or other version), a shared artist and
a duration within 2 seconds. Synced LRC is preferred, plain text is the
fallback, and when nothing matches for sure the bot says so.

- Link alone: a draft is saved (bot/spotify-drafts.json, sender stored as a
  keyed hash, gone after 24 hours) and the bot asks for the audio. The next
  audio from the same person, or one sent as a reply to the draft message,
  is published with the Spotify details, cover and lyrics (they win over
  the file's tags; the caption wins over both).
- Audio with the link in its caption: both at once.
- A published song: send the link as a reply to the bot's "published"
  message, or press "از اسپاتیفای" on the song's card. A preview shows the
  fields, cover and first lyric lines with Apply, Choose fields and Cancel.
- Album link: a draft of the whole album; each audio sent next is matched
  to its track by title (or `شماره: 3` in the caption).

The Spotify cover is used before the one inside the file. Every import is
in the audit log and can be undone with /undo. The app shows synced lyrics
from 1.4.0; 1.3.0 shows the details and covers.

## Release

`/release` then "انتشار نسخه از main" checks: the version in
`app/build.gradle.kts` has no tag yet, CI is green on that exact commit, and
`docs/release-notes/v<version>.md` exists. The final button works for five
minutes and only while main is still that commit. It then creates the tag and
starts `release.yml` on it, which refuses to publish without the release key
(no debug key).
