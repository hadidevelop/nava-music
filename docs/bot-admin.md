# Telegram bot admin panel (Aviko Beat)

The app is called «اویکو بیت» / Aviko Beat in everything the bot says.
The repository, package and internal names stay as they are.

The bot (`scripts/catalog/telegram_bot.py`, run by `.github/workflows/telegram.yml`)
adds songs sent to it and has an admin panel made for people with no
technical knowledge. Everything it changes is a commit on `main` (catalog/
and bot/ only), validated first, shown as a summary with a "save" button
before it is written, listed in the pinned issue "Bot audit log" and
undoable from "پشتیبان و بازگردانی" (or `/undo`).

## Who may use it

- Owners: the Telegram ids in the `TELEGRAM_ALLOWED_IDS` secret, plus owners
  added from Advanced > دسترسی‌ها.
- Editors: songs, home page, messages to users and stats.
- Everyone else is ignored. `bot/roles.json` keeps only keyed hashes of ids.

To add or remove someone: Advanced > دسترسی‌ها, pick what to do, then
forward one of their messages or share their contact. If their privacy
settings hide them in forwards, the bot asks for the contact instead.
Nobody types an id (`/addeditor id` still works as a shortcut).

## Using it

`/start` (first time) shows a four-step tour to owners. `/admin` or `/menu`
opens the main menu (inline buttons on the message; typing "منو" or a section
name works too). There is no keyboard at the bottom of the chat any more: the
bot sends `remove_keyboard` once per chat so the one older versions left
there goes away.

`/search <name>` (or just the name as a message) asks the Spotify Web API
(`SPOTIFY_CLIENT_ID` / `SPOTIFY_CLIENT_SECRET`) for the top five tracks and
shows them as inline buttons; tapping one shows its details with Confirm /
Cancel, and Confirm makes the same draft as a Spotify link (details and cover
only; the bot then waits for the audio file). No audio is ever fetched from
Spotify or any other site.

| Button | What it does |
|---|---|
| افزودن آهنگ | How to add a song: send the audio, optionally a Spotify link first |
| آهنگ‌های من | Songs, newest first, with search; a song's card edits it |
| صفحهٔ اول برنامه | Shelves, playlists, song and artist of the day, order and on/off of home sections, artist pages |
| پیام به کاربران | Banners, announcements and one-time popups |
| به‌روزرسانی برنامه | Offer the latest release, make it required or not, turn the offer off, what's new text (owners) |
| آمار | Public jsDelivr and GitHub counts (the app sends nothing) |
| پشتیبان و بازگردانی | Backup zip in the chat; undo the last change (owners) |
| پیشرفته | Feature on/off, maintenance mode, roles, status, mirrors, cover sources, default settings, build and release, emergency stop (owners) |

Rules every screen follows:

- One question at a time, with "بازگشت" (back one step) and "لغو" (back to
  the menu, dropping what was being asked) at the bottom.
- To answer a question, just send the text, photo or file; a reply to the
  question works too (also after the listener restarted).
- Before anything is saved, a short summary and "بله، ذخیره کن". Moving
  items up or down and ticking songs in a list save at once (each is
  undoable).
- No formats to type. Times are chosen with buttons in Tehran time:
  "همین حالا", "یک ساعت دیگر", "امشب ساعت ۲۱" (until 21:00), "فردا" then
  the hour, or "انتخاب روز": the next 30 days with Persian (Jalali) dates,
  then the hour and the minute in 15-minute steps. A message's length is
  one day, three days, one week or until turned off. The year of a song is
  a button (or four digits; a Jalali year such as 1397 becomes 2018).
  Feature flags are Persian on/off buttons; default settings are picked
  from their values; versions for "what's new" are picked from a list.
- Errors are short Persian sentences saying what to do next.

A song's card has a button for each field: name, artist, album, genre,
year, mixes (hashtags), cover (send a photo, find it online, remove), lyrics (paste the text
or send a .lrc/.txt file; timed lines become synced lyrics), import from
Spotify, publish time, hide/show, explicit mark, pin on the home page,
song of the day, shelves and playlists, delete (owners).

Uploads: send audio files (up to 20 MB each). The caption may still hold
`عنوان:`, `خواننده:`, `آلبوم:`, `سبک:`, `سال:`, `زمان:` (publish time, Tehran),
`بزرگسال: بله`, `پنهان: بله`. Files sent together share the first caption.

Mixes: a hashtag anywhere in the caption puts the song in the app's mix of
that name, one mix per tag, newest song first: `#شاد`, `#میکس_رانندگی` (an
underscore is a space; Persian and Latin letters and digits; no spaces
inside a tag). Saved as the song's `tags`; never part of the title or the
artist. A tag with the name of a built-in mix (`#شاد`, `#غمگین`,
`#عاشقانه`, `#آرام`, `#پرانرژی`, or `#میکس_روزانه`) fills that mix instead
of making a new one. Edited captions are not read; for a song already
published use its card, "میکس‌ها", and send the hashtags (or "-" / "خالی
کردن" to clear).

Commands are shortcuts only: /admin, /songs [text], /album [name], /curate,
/messages, /config, /status, /mirrors, /stats, /ci, /release, /backup,
/undo, /roles, /addeditor, /addowner, /removerole, /flag, /whoami, /help.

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

Advanced > "ساخت و انتشار نسخه" (or `/release`), then "انتشار نسخه از main", checks: the version in
`app/build.gradle.kts` has no tag yet, CI is green on that exact commit, and
`docs/release-notes/v<version>.md` exists. The final button works for five
minutes and only while main is still that commit. It then creates the tag and
starts `release.yml` on it, which refuses to publish without the release key
(no debug key).
