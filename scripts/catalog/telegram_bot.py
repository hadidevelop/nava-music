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
}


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


def publish(message):
    """Commits catalog changes and pushes them to main; True when pushed."""
    git("add", "catalog")
    if git("diff", "--cached", "--quiet", check=False).returncode == 0:
        return False
    git("commit", "-m", message)
    last = None
    for attempt in range(4):
        try:
            git("pull", "--rebase", "--autostash", "origin", "main")
            git("push", "origin", "HEAD:main")
            purge()
            return True
        except RuntimeError as e:
            last = e
            time.sleep(3 + attempt * 3)
    # Leave the tree as main has it, so the next song starts clean.
    git("rebase", "--abort", check=False)
    git("reset", "--hard", "origin/main", check=False)
    raise last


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


def handle(msg):
    chat = msg["chat"]["id"]
    mid = msg["message_id"]
    sender = (msg.get("from") or {}).get("id")
    if sender not in ALLOWED:
        print(f"ignored a message from a user who is not allowed ({sender})")
        return False
    media = audio_of(msg)
    if media is None:
        if msg.get("document") or msg.get("voice") or msg.get("video") or msg.get("video_note"):
            reply(chat, mid, "فقط فایل صوتی (MP3، M4A، FLAC یا OGG) پذیرفته می‌شود.")
        elif msg.get("text", "").strip():
            reply(chat, mid, "یک فایل صوتی بفرست تا به آهنگ‌های نوا اضافه شود. در توضیح می‌توانی بنویسی:\nعنوان: ...\nخواننده: ...")
        return False
    size = media.get("file_size") or 0
    if size > LIMIT:
        reply(chat, mid, f"این فایل {size / 1048576:.1f} مگابایت است. ربات تلگرام فقط تا ۲۰ مگابایت را می‌تواند بگیرد؛ فایل کوچک‌تری بفرست.")
        return False
    name = media.get("file_name") or "song.mp3"
    ext = os.path.splitext(name)[1].lower() or ".mp3"
    fields = parse_caption(msg.get("caption"))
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
    cmd = [sys.executable, os.path.join(HERE, "add_song.py"), path, "--host", HOST]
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
    try:
        pushed = publish(f"catalog: {artist} - {title} (Telegram)")
    except Exception as e:
        print(clean(e))
        undo_local()
        reply(chat, mid, "هنوز منتشر نشد (ذخیره در مخزن ممکن نشد)؛ چند دقیقهٔ دیگر خودکار دوباره امتحان می‌شود و نیازی به فرستادن دوباره نیست.")
        raise Retry() from None
    if not pushed:
        reply(chat, mid, f"این آهنگ از قبل در نوا بود: {title} - {artist}")
        return False
    reply(chat, mid, f"منتشر شد: {title} - {artist}\nچند دقیقهٔ دیگر در برنامه دیده می‌شود.")
    return True


def main():
    if not TOKEN or not ALLOWED:
        print("TELEGRAM_BOT_TOKEN or TELEGRAM_ALLOWED_IDS is not set; nothing to do.")
        return
    me = call("getMe")
    print(f"bot: @{me.get('username')}")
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
            updates = call("getUpdates", http_timeout=wait + 15, offset=offset, timeout=wait, allowed_updates=json.dumps(["message"]))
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
            if msg:
                try:
                    added += 1 if handle(msg) else 0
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
