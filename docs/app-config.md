# Remote config: catalog/app-config.json

The app reads this file the same way it reads `catalog/catalog.json`: from
every mirror at once (the optional Iranian mirror, the jsDelivr hosts, then
GitHub), keeps the copy with the highest `serial`, and saves it on the phone
so it works offline. Reading it never blocks the screen; until it arrives the
saved copy (or the built-in defaults) is used. The app sends nothing back.

Only the Telegram bot writes it, and every change is checked by
`scripts/catalog/appconfig.py` (`validate`) before it is committed. A file
that does not pass is never saved. CI runs the same check
(`scripts/catalog/check.py`).

Unknown fields are ignored by the app, so newer fields can be added without
breaking older apps. A missing field means its default.

## Fields

| Field | Type | Default | Meaning |
|---|---|---|---|
| `schema` | int | 1 | Format version. The app ignores a file with a schema it does not know. |
| `serial` | int | 0 | Raised on every change. The highest wins when mirrors disagree. |
| `updated` | string | | UTC time of the last change. |
| `update.latestVersionCode` | int | 0 | GitHub build: newest versionCode. Below it the app offers the update once per version (soft). |
| `update.latestVersionName` | string | | Shown in the update prompt. |
| `update.minVersionCode` | int | 0 | GitHub build: below it the update is forced and the app shows only the update screen. |
| `update.apkUrl` | string | | Must be an `.apk` under `https://github.com/hadidevelop/nava-music/releases/download/`. Needed when a version is set. |
| `update.notes` | string | | What is new, shown in the prompt. |
| `update.myket.latestVersionCode` | int | 0 | Myket build only: the newest versionCode Myket has published. Below it the Myket build offers the update (soft). |
| `update.myket.minVersionCode` | int | 0 | Myket build only: below it the Myket build shows only the update screen (forced). |
| `maintenance.enabled` | bool | false | Shows a maintenance screen over the Nava songs (Home and New); songs on the phone keep playing. |
| `maintenance.message` | string | | Text of that screen. |
| `killSwitch.enabled` | bool | false | The app shows only `killSwitch.message` and opens nothing else. For emergencies. |
| `flags` | object | {} | Feature name to true/false. A missing flag is on. Known flags are listed below. |
| `defaults` | object | {} | Default settings for people who never changed that setting. Known keys below. |
| `home.order` | list | featured, pinned, mix, most, added, shelves | Order of the Home sections. Missing names follow in the default order. |
| `mirrors.order` | list | local, cdn, fastly, gcore, testingcf, quantil, raw, github | Order the mirrors are tried in. Missing names follow in the default order. |
| `mirrors.disabled` | list | [] | Mirrors not to use. `raw` and `github` cannot be disabled, so a phone always has a way. |
| `coverSources.disabled` | list | [] | Online cover sources not to use: index, wordpress, wsrv, itunes, deezer, musicbrainz, spotify. |
| `messages` | list | [] | Banners, announcements and one-time popups (below). |
| `changelog` | list | [] | `{version, notes: [..]}`, newest first; shown once after an update to that version. |

### Updates for the two builds

There are two builds of the same app (same package and signing key, shared
versionCodes). The GitHub build reads `update.latestVersionCode`,
`update.minVersionCode` and `update.apkUrl` and downloads the release APK.
The Myket build never downloads an APK: it reads only `update.myket`, and
its update prompt (soft or forced) opens the app's page in Myket
(`myket://details?id=com.navamusic.app`, or https://myket.ir/app/com.navamusic.app
when Myket is not installed). Without `update.myket` the Myket build shows
no update prompt. Set it only after Myket has approved and published that
version:

```json
"update": {
  "latestVersionCode": 5, "latestVersionName": "1.4.0", "minVersionCode": 0,
  "apkUrl": "https://github.com/hadidevelop/nava-music/releases/download/v1.4.0/Beato-Music-1.4.0-universal-release.apk",
  "notes": "...",
  "myket": { "latestVersionCode": 5, "minVersionCode": 0 }
}
```

Apps before 1.4.0 (versionCode 5) ignore `update.myket`.

### Flags

`home.featured`, `home.pinned`, `home.mix`, `home.most`, `home.added`,
`home.shelves`, `lyrics`, `artistPages`, `downloads`, `onlineCovers`,
`messages`, `explicit` (when off, songs marked explicit are not shown).
Other names are allowed (letters, digits, `.`, `_`, `-`) for future features.

### Defaults

`theme` (DARK, LIGHT, SYSTEM), `language` (FA, EN, SYSTEM), `artColors`,
`haptics`, `onlineCovers`, `reduceMotion` (true/false), `crossfadeSec`
(0..12), `minDurationSec` (0..120).

### Messages

```json
{"id": "m1a2b3c4", "kind": "banner", "title": "...", "body": "...",
 "link": "https://... or nava://song/<id>", "linkText": "...",
 "start": "2026-12-20T18:00+03:30", "end": "2026-12-27T18:00+03:30",
 "minVersionCode": 5, "maxVersionCode": 9}
```

`link` is an `https://` address (opened in the browser) or a link inside
the app:

| Link | Opens |
|---|---|
| `nava://song/<id>` | Plays that catalog song |
| `nava://playlist/<id>` | That catalog playlist |
| `nava://artist/<name>` | That artist's page (when `artistPages` is on) |
| `nava://update` | The update for this build: the release APK in the GitHub build, the app's page in Myket in the Myket build |

A link to a release `.apk` in a message is treated as `nava://update` in the
Myket build, so a message never makes the Myket build download an APK. Use
`nava://update` for update messages; it works in both builds.

`kind`: `banner` (a card at the top of Home until dismissed), `announcement`
(a card in Home, stays until `end`), `popup` (a dialog shown once). `start`,
`end` and the version bounds are optional. `id` is unique; a dismissed
message stays dismissed on that phone.

## catalog.json fields the bot adds

Older apps ignore these, and the bot keeps them safe for older apps:

- `hiddenItems`, `scheduled`: songs not shown in the app (scheduled ones have
  `publishAt` and are moved into `items` by the bot when the time comes).
- Per song: `year`, `explicit`, `lyricsUrl` with `lyricsSynced` (LRC with time
  tags) and `rev` (the commit that holds the song's files).
- `pinned` (song ids) and `featured` (`songId`, `artist`, `date`). They are
  also written as the sections `today` and `pinned`, so older apps show them
  as shelves; newer apps place them by `home.order`.
- `artists`: `{name, bio, photoUrl, rev}` for artist pages.
