#!/usr/bin/env python3
"""Adds songs sent to the owner's Telegram bot to the Nava catalog.

Run by .github/workflows/telegram.yml. Each run listens to the bot for a
few minutes (long polling), so a song sent while it runs is handled at once.
Audio files (or audio sent as a document) are taken only from the Telegram
user ids in TELEGRAM_ALLOWED_IDS. For each one the bot answers in the chat:
first that it got the file, then that it was published (title and artist)
or why it was not. A song is published by add_song.py, then committed and
pushed to main; the "published" answer is sent only after the push worked.

The caption may set fields, one per line:

    title: ...      (or  عنوان: ...)
    artist: ...     (or  خواننده: ...)
    album: ...      (or  آلبوم: ...)
    genre: ...      (or  سبک: ...)
    section: new    (or  بخش: new)
    year: 2024      (or  سال: 2024)
    schedule: 2026-12-20 18:30   (or  زمان: ...; Tehran time, published then)
    explicit: yes   (or  بزرگسال: بله)
    hidden: yes     (or  پنهان: بله)

Files sent together (a Telegram album) share the caption of the first one.
Commands, buttons and answers to the bot's questions go to admin.py (the
admin panel). Owners are the ids in TELEGRAM_ALLOWED_IDS; more owners and
editors are listed in bot/roles.json (see roles.py).

Environment: TELEGRAM_BOT_TOKEN, TELEGRAM_ALLOWED_IDS (comma separated
numeric ids), optional TELEGRAM_HOST (repo or release, default repo),
TELEGRAM_LISTEN_SECONDS (default 540) and GITHUB_TOKEN (for --host release).
The token is never printed. Only publish songs you have the right to
distribute.
"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request

# No .pyc files in the checkout: they would leave the tree dirty for git pull.
sys.dont_write_bytecode = True
os.environ["PYTHONDONTWRITEBYTECODE"] = "1"

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import navacat as nc  # noqa: E402
import tg  # noqa: E402
import admin  # noqa: E402
import catalogops as co  # noqa: E402
import repo  # noqa: E402
import roles  # noqa: E402
ROOT = os.path.dirname(os.path.dirname(HERE))
REPO = os.environ.get("NAVA_REPO", "hadidevelop/nava-music")
LIMIT = 20 * 1024 * 1024  # Bot API download limit
TOKEN = os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()
ALLOWED = {int(x) for x in os.environ.get("TELEGRAM_ALLOWED_IDS", "").replace(" ", "").split(",") if x.strip().lstrip("-").isdigit()}
HOST = os.environ.get("TELEGRAM_HOST", "repo").strip() or "repo"
LISTEN = int(os.environ.get("TELEGRAM_LISTEN_SECONDS", "540") or 540)
AUDIO_EXT = {".mp3", ".m4a", ".aac", ".flac", ".ogg", ".oga", ".opus", ".wav"}

KEYS = {
    "title": "title", "عنوان": "title", "اسم": "title", "نام": "title",
    "artist": "artist", "خواننده": "artist",
    "album": "album", "آلبوم": "album",
    "genre": "genre", "سبک": "genre",
    "section": "section", "بخش": "section",
    "year": "year", "سال": "year",
    "schedule": "schedule", "زمان": "schedule", "زمان انتشار": "schedule",
    "explicit": "explicit", "بزرگسال": "explicit",
    "hidden": "hidden", "پنهان": "hidden",
}
YES = {"yes", "y", "true", "1", "بله", "آره", "اره"}
GROUP_CAPTIONS = {}


def clean(text):
    return str(text).replace(TOKEN, "***") if TOKEN else str(text)


def call(method, http_timeout=60, **params):
    data = urllib.parse.urlencode(params).encode()
    req = urllib.request.Request(f"https://api.telegram.org/bot{TOKEN}/{method}", data=data)
    try:
        with urllib.request.urlopen(req, timeout=http_timeout) as r:
            out = json.loads(r.read())
    except urllib.error.HTTPError as e:
        try:
            desc = json.loads(e.read()).get("description")
        except Exception:
            desc = str(e)
        raise RuntimeError(clean(f"{method}: {desc}")) from None
    except Exception as e:
        raise RuntimeError(clean(f"{method} failed: {e}")) from None
    if not out.get("ok"):
        raise RuntimeError(clean(f"{method}: {out.get('description')}"))
    return out["result"]


def reply(chat, msg_id, text):
    try:
        call("sendMessage", chat_id=chat, text=text, reply_to_message_id=msg_id, allow_sending_without_reply="true")
    except Exception as e:
        print(clean(e))


def download(file_id, dest):
    info = call("getFile", file_id=file_id)
    url = f"https://api.telegram.org/file/bot{TOKEN}/{info['file_path']}"
    try:
        with urllib.request.urlopen(url, timeout=300) as r, open(dest, "wb") as f:
            shutil.copyfileobj(r, f, 1 << 16)
    except Exception as e:
        raise RuntimeError(clean(f"download failed: {e}")) from None


def parse_caption(caption):
    fields = {}
    for line in (caption or "").splitlines():
        if ":" not in line:
            continue
        k, v = line.split(":", 1)
        key = KEYS.get(k.strip().lower())
        if key and v.strip():
            fields[key] = v.strip()
    return fields


def git(*args, check=True):
    r = subprocess.run(["git", "-c", "user.name=Nava Music", "-c", "user.email=dev@navamusic.local", *args],
                       cwd=ROOT, capture_output=True, text=True)
    if check and r.returncode != 0:
        raise RuntimeError(clean(f"git {args[0]}: {(r.stderr or r.stdout).strip()[-400:]}"))
    return r


def publish(message, change=None):
    """Commits catalog changes and pushes them to main; True when pushed.
    The commit is one change for /undo."""
    sha = repo.commit(["catalog"], message, change or repo.new_change_id())
    if sha:
        purge()
    return bool(sha)


def pin(song_id, change=None):
    """Points the song at the commit that holds its files, so every mirror
    serves it even while a CDN still has an older "main". Best effort."""
    try:
        sha = git("rev-parse", "HEAD").stdout.strip()
        cat = nc.load(nc.CATALOG)
        for i in cat["items"]:
            if i["id"] == song_id:
                i["rev"] = sha
        cat["serial"] = int(cat.get("serial", 0)) + 1
        nc.save(nc.CATALOG, cat)
        publish(f"catalog: pin {song_id}", change)
    except Exception as e:
        print(clean(e))
        undo_local()


def undo_local():
    git("reset", "--hard", "HEAD", check=False)
    git("clean", "-fdq", "catalog", check=False)


def purge():
    # jsDelivr keeps @main files for hours; ask it to fetch the new catalog now.
    for path in ("catalog/catalog.json", "catalog/covers-index.json"):
        try:
            urllib.request.urlopen(f"https://purge.jsdelivr.net/gh/{REPO}@main/{path}", timeout=15).read()
        except Exception as e:
            print(f"jsDelivr purge of {path}: {e}")


VERSION_WORDS = ["remix", "rmx", "live", "acoustic", "instrumental", "karaoke", "cover", "sped up", "slowed", "mashup",
                 "unplugged", "demo", "ریمیکس", "رمیکس", "لایو", "اجرای زنده", "بی کلام", "بیکلام", "آکوستیک", "کاور"]


def _versions(s):
    k = " " + nc.norm(s) + " "
    return {w for w in VERSION_WORDS if " " + nc.norm(w) + " " in k}


def _base(s):
    import re
    s = re.sub(r"[\[(].*?[\])]", " ", s or "")
    s = re.sub(r"(?i)\s(feat|ft)\.?\s.*", "", s)
    return nc.norm(s)


def _artists(s):
    import re
    parts = re.split(r"(?i)\s(?:feat|ft|featuring|x|and|&|و)\.?\s|[,&،/;]", s or "")
    return {nc.norm(p) for p in parts if nc.norm(p)}


def strict_match(artist, title, their_artist, their_title):
    """Exact song only: same title (brackets and feat. aside), a shared
    artist, and no remix/live/other version on either side unless both."""
    if not _base(title) or _base(title) != _base(their_title):
        return False
    if _versions(title) != _versions(their_title):
        return False
    return bool(_artists(artist) & _artists(their_artist)) or nc.norm(artist) == nc.norm(their_artist)


def online_cover(artist, title, dest):
    """The exact song's cover from iTunes or Deezer, or None when unsure."""
    q = urllib.parse.quote(f"{artist} {title}")
    tries = [
        (f"https://itunes.apple.com/search?entity=song&limit=15&term={q}",
         lambda j: [(r.get("artistName", ""), r.get("trackName", ""), (r.get("artworkUrl100") or "").replace("100x100bb", "600x600bb")) for r in j.get("results", [])]),
        (f"https://api.deezer.com/search?limit=15&q={q}",
         lambda j: [((r.get("artist") or {}).get("name", ""), r.get("title", ""), (r.get("album") or {}).get("cover_xl") or "") for r in j.get("data", [])]),
    ]
    for url, pick in tries:
        try:
            with urllib.request.urlopen(url, timeout=10) as r:
                rows = pick(json.loads(r.read()))
        except Exception as e:
            print(f"cover search: {e}")
            continue
        for a, t, art in rows:
            if art.startswith("http") and "/images/artist/" not in art and "/cover//" not in art and strict_match(artist, title, a, t):
                try:
                    with urllib.request.urlopen(art, timeout=15) as r, open(dest, "wb") as f:
                        data = r.read()
                        if len(data) < 2000:
                            continue
                        f.write(data)
                    return dest
                except Exception as e:
                    print(f"cover download: {e}")
    return None


def telegram_thumb(media, dest):
    """The largest thumbnail Telegram has for the audio, saved to dest."""
    thumbs = [t for t in (media.get("thumbnail"), media.get("thumb")) if t]
    if not thumbs:
        return None
    best = max(thumbs, key=lambda t: (t.get("width") or 0) * (t.get("height") or 0))
    try:
        download(best["file_id"], dest)
        return dest
    except Exception as e:
        print(clean(e))
        return None


def audio_of(msg):
    media = msg.get("audio")
    if media is not None:
        return media
    doc = msg.get("document")
    if doc:
        name = str(doc.get("file_name") or "").lower()
        if str(doc.get("mime_type", "")).startswith("audio/") or os.path.splitext(name)[1] in AUDIO_EXT:
            return doc
    return None


class Retry(Exception):
    """Publishing failed on our side; the message is read again next time."""


def role_of(user):
    return roles.role_of(user, TOKEN, ALLOWED)


def handle(msg, bot_id=None):
    chat = msg["chat"]["id"]
    mid = msg["message_id"]
    sender = (msg.get("from") or {}).get("id")
    role = role_of(sender)
    if role is None:
        print("ignored a message from a user who is not allowed")
        return False
    if admin.handle_update_message(msg, role, bot_id):
        return False
    media = audio_of(msg)
    if media is None:
        if msg.get("document") or msg.get("voice") or msg.get("video") or msg.get("video_note"):
            reply(chat, mid, "فقط فایل صوتی (MP3، M4A، FLAC یا OGG) پذیرفته می‌شود.")
        elif msg.get("text", "").strip():
            reply(chat, mid, "یک فایل صوتی بفرست تا به آهنگ‌های نوا اضافه شود. در توضیح می‌توانی بنویسی:\nعنوان: ...\nخواننده: ...\nپنل مدیریت: /admin")
        return False
    size = media.get("file_size") or 0
    if size > LIMIT:
        reply(chat, mid, f"این فایل {size / 1048576:.1f} مگابایت است. ربات تلگرام فقط تا ۲۰ مگابایت را می‌تواند بگیرد؛ فایل کوچک‌تری بفرست.")
        return False
    name = media.get("file_name") or "song.mp3"
    ext = os.path.splitext(name)[1].lower() or ".mp3"
    fields = parse_caption(msg.get("caption"))
    group = msg.get("media_group_id")
    if group:
        # Files sent together share the first caption; a title is per file.
        if fields:
            GROUP_CAPTIONS[group] = {k: v for k, v in fields.items() if k != "title"}
        for k, v in GROUP_CAPTIONS.get(group, {}).items():
            fields.setdefault(k, v)
    when = None
    if fields.get("schedule"):
        try:
            when = co.parse_time(fields["schedule"])
        except ValueError as e:
            reply(chat, mid, "منتشر نشد: " + str(e))
            return False
    if "title" not in fields and media.get("title"):
        fields["title"] = media["title"]
    if "artist" not in fields and media.get("performer"):
        fields["artist"] = media["performer"]
    reply(chat, mid, "فایل رسید؛ در حال انتشار در نوا…")
    tmp = tempfile.mkdtemp()
    path = os.path.join(tmp, "upload" + ext)
    try:
        download(media["file_id"], path)
    except Exception as e:
        print(clean(e))
        reply(chat, mid, "منتشر نشد: دانلود فایل از تلگرام ممکن نشد. دوباره بفرست.")
        return False
    # The cover: the one inside the file, else Telegram's picture of the
    # audio, else the exact song's cover online; none when unsure.
    cover_from = None
    cover_path = None
    try:
        import add_song
        tags, _, embedded = add_song.read_tags(path)
    except BaseException as e:
        tags, embedded = {}, None
        print(f"tags: {e}")
    if embedded:
        cover_from = "file"
    else:
        cover_path = telegram_thumb(media, os.path.join(tmp, "thumb.jpg"))
        if cover_path:
            cover_from = "telegram"
        else:
            a = fields.get("artist") or tags.get("artist") or ""
            t = fields.get("title") or tags.get("title") or ""
            if a and t:
                cover_path = online_cover(a, t, os.path.join(tmp, "online.jpg"))
                if cover_path:
                    cover_from = "online"
    print(f"cover: {cover_from or 'none'}")
    cmd = [sys.executable, os.path.join(HERE, "add_song.py"), path, "--host", HOST]
    if cover_path:
        cmd += ["--cover", cover_path]
    for k in ("title", "artist", "album", "genre", "section"):
        if k in fields:
            cmd += ["--" + k, fields[k]]
    r = subprocess.run(cmd, capture_output=True, text=True, cwd=ROOT)
    out = clean((r.stdout or "") + (r.stderr or "")).strip()
    print(out[-2000:])
    if r.returncode != 0:
        undo_local()
        why = out.splitlines()[-1] if out else "خطای نامعلوم"
        if "no artist" in why:
            why = "نام خواننده در فایل نیست. دوباره بفرست و در توضیح بنویس:  خواننده: نام خواننده"
        elif "not an audio file" in why:
            why = "این فایل صوتی خوانا نیست."
        reply(chat, mid, "منتشر نشد: " + why)
        return False
    item = {}
    for line in out.splitlines():
        if line.startswith("{"):
            try:
                import ast
                item = ast.literal_eval(line)
            except Exception:
                pass
    title = item.get("title") or fields.get("title") or ""
    artist = item.get("artist") or fields.get("artist") or ""
    extra = []
    if item.get("id"):
        try:
            cat = nc.load(nc.CATALOG)
            if fields.get("year"):
                cat = co.edit_field(cat, item["id"], "year", fields["year"])
            if fields.get("explicit", "").strip().lower() in YES:
                cat = co.set_flag(cat, item["id"], "explicit", True)
                extra.append("محتوای بزرگسال")
            if when is not None:
                cat = co.schedule(cat, item["id"], when)
                extra.append("زمان انتشار: " + when.strftime("%Y-%m-%d %H:%M") + " تهران")
            elif fields.get("hidden", "").strip().lower() in YES:
                cat = co.hide(cat, item["id"], True)
                extra.append("پنهان (با /songs آشکار می‌شود)")
            nc.save(nc.CATALOG, cat)
        except ValueError as e:
            undo_local()
            reply(chat, mid, "منتشر نشد: " + str(e))
            return False
    change = repo.new_change_id()
    try:
        pushed = publish(f"catalog: {artist} - {title} (Telegram)", change)
    except Exception as e:
        print(clean(e))
        undo_local()
        reply(chat, mid, "هنوز منتشر نشد (ذخیره در مخزن ممکن نشد)؛ چند دقیقهٔ دیگر خودکار دوباره امتحان می‌شود و نیازی به فرستادن دوباره نیست.")
        raise Retry() from None
    if not pushed:
        reply(chat, mid, f"این آهنگ از قبل در نوا بود: {title} - {artist}")
        return False
    if item.get("id"):
        pin(item["id"], change)
    cover_note = {
        "file": "کاور: از خود فایل",
        "telegram": "کاور: تصویر تلگرامِ همین فایل",
        "online": "کاور: کاور همین آهنگ از اینترنت",
    }.get(cover_from if item.get("coverUrl") else None, "بدون کاور (کاور مطمئنی پیدا نشد)")
    head = "ذخیره شد" if extra else "منتشر شد"
    tail = "\n".join(extra) if extra else "چند دقیقهٔ دیگر در برنامه دیده می‌شود."
    reply(chat, mid, f"{head}: {title} - {artist}\n{cover_note}\n{tail}")
    return True


def main():
    if not TOKEN or not ALLOWED:
        print("TELEGRAM_BOT_TOKEN or TELEGRAM_ALLOWED_IDS is not set; nothing to do.")
        return
    me = call("getMe")
    print(f"bot: @{me.get('username')}")
    bot_id = me.get("id")
    admin.SECRET = TOKEN
    admin.ALLOWED = set(ALLOWED)
    tg.set_commands(admin.COMMANDS)
    # getUpdates is refused while a webhook is set on the bot.
    hook = call("getWebhookInfo")
    if hook.get("url"):
        call("deleteWebhook", drop_pending_updates="false")
        print("removed the bot's webhook so getUpdates can read messages")
    pending = hook.get("pending_update_count")
    print(f"pending updates: {pending}")
    # Telegram forgets an update once getUpdates is called with a higher
    # offset; the offset only moves past a message after it was handled.
    offset = 0
    seen = added = 0
    end = time.time() + LISTEN
    while True:
        wait = int(max(0, min(50, end - time.time())))
        try:
            admin.run_schedule(sorted(ALLOWED))
        except Exception as e:
            print(clean(e))
        try:
            updates = call("getUpdates", http_timeout=wait + 15, offset=offset, timeout=wait, allowed_updates=json.dumps(["message", "callback_query"]))
        except RuntimeError as e:
            print(e)
            if time.time() >= end:
                break
            time.sleep(5)
            continue
        retry = False
        for u in updates:
            seen += 1
            msg = u.get("message")
            cq = u.get("callback_query")
            if cq:
                role = role_of((cq.get("from") or {}).get("id"))
                if role is None:
                    tg.answer(cq["id"])
                else:
                    admin.handle_callback_query(cq, role)
            if msg:
                try:
                    added += 1 if handle(msg, bot_id) else 0
                except Retry:
                    # Not past this message: the next run reads it again.
                    retry = True
                    break
                except Exception as e:
                    print(clean(e))
                    try:
                        reply(msg["chat"]["id"], msg["message_id"], "منتشر نشد: خطای نامعلوم. دوباره بفرست.")
                    except Exception:
                        pass
            offset = max(offset, u["update_id"] + 1)
        if retry or (time.time() >= end and not updates):
            break
    if offset:
        # Confirms the last handled update to Telegram.
        try:
            call("getUpdates", offset=offset, timeout=0, limit=1)
        except Exception as e:
            print(clean(e))
    print(f"{seen} updates, {added} songs published")


if __name__ == "__main__":
    main()
