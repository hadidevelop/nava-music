# Moving the catalog to its own public repo

The app reads its catalog (songs, covers, lyrics, `app-config.json`) through
jsDelivr and GitHub raw from a public repo, and the GitHub build offers
updates from that repo's releases. Both repos are set at build time:

| Build variable | Default | Used for |
|---|---|---|
| `NAVA_CATALOG_REPO` | `hadidevelop/nava-music` | `catalog/` on every mirror (jsDelivr hosts, raw.githubusercontent.com, github.com/raw), the cover index, `app-config.json` |
| `NAVA_RELEASE_REPO` | `hadidevelop/nava-music` | the only host an update APK link (`update.apkUrl`) may point at |
| `NAVA_MIRROR_BASE` | empty | optional https mirror inside Iran, tried first |

Anything that is not `owner/name` falls back to the default
(`Mirrors.repoOr`). Set them as repository variables and pass them to the
Gradle step in `release.yml`, like `NAVA_MIRROR_BASE`.

## What a split would take

1. Create a public repo for the catalog (for example `<owner>/beato-catalog`)
   and copy `catalog/` into it with its history if song commits are pinned
   (songs are pinned to a commit with `rev`; a pinned file must exist at that
   commit in the new repo, so either keep the history with
   `git filter-repo --path catalog/` or re-pin every song to the new repo's
   first commit).
2. Move the workflows that write the catalog (Telegram bot, mirror sync,
   admin) to the new repo, with their secrets (`TELEGRAM_BOT_TOKEN`,
   `TELEGRAM_ALLOWED_IDS`, mirror keys). The bot code would need its repo name
   changed (it lives in `scripts/catalog/` and writes `catalog/`).
3. Build the next app version with `NAVA_CATALOG_REPO=<owner>/beato-catalog`
   (and `NAVA_RELEASE_REPO` if releases move too). Installed versions keep
   reading the old repo, so keep `catalog/` in the old repo updated (or
   frozen with a final `app-config.json` that prompts for the update) until
   few people use the old versions.
4. After that the app's code repo can be made private. Releases must stay in
   a public repo (or another public host), because the GitHub build and its
   update prompt download the APK from there.

Nothing in the app needs to change for the split beyond the two build
variables.
