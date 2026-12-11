#!/usr/bin/env python3
"""Adds songs sent to the owner's Telegram bot to the Nava catalog.

Run by .github/workflows/telegram.yml on a schedule. Reads new messages
with getUpdates, takes audio files (or audio sent as documents) only from
the Telegram user ids in TELEGRAM_ALLOWED_IDS, adds each one through
add_song.py and answers in the chat. The caption may set fields, one per
line:

    title: ...      (or  عنوان: ...)
    artist: ...     (or  خواننده: ...)
    album: ...      (or  آلبوم: ...)
    genre: ...      (or  سبک: ...)
    section: new    (or  بخش: new)

Environment: TELEGRAM_BOT_TOKEN, TELEGRAM_ALLOWED_IDS (comma separated
numeric ids), optional TELEGRAM_HOST (repo or release, default repo) and
GITHUB_TOKEN (needed for --host release). The token is never printed.
Only publish songs you have the right to distribute.
"""
import json
import os
import subprocess
import sys
import tempfile
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OFFSET_FILE = os.path.join(ROOT, ".github", "telegram-offset")
LIMIT = 20 * 1024 * 1024  # Bot API download limit
TOKEN = os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()
ALLOWED = {int(x) for x in os.environ.get("TELEGRAM_ALLOWED_IDS", "").replace(" ", "").split(",") if x.strip().lstrip("-").isdigit()}
HOST = os.environ.get("TELEGRAM_HOST", "repo").strip() or "repo"

KEYS = {
    "title": "title", "عنوان": "title", "اسم": "title", "نام": "title",
    "artist": "artist", "خواننده": "artist",
    "album": "album", "آلبوم": "album",
    "genre": "genre", "سبک": "genre",
    "section": "section", "بخش": "section",
}


def clean(text):
    return str(text).replace(TOKEN, "***") if TOKEN else str(text)


def call(method, **params):
    data = urllib.parse.urlencode(params).encode()
    req = urllib.request.Request(f"https://api.telegram.org/bot{TOKEN}/{method}", data=data)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            out = json.loads(r.read())
    except Exception as e:
        raise RuntimeError(clean(f"{method} failed: {e}")) from None
    if not out.get("ok"):
        raise RuntimeError(clean(f"{method}: {out.get('description')}"))
    return out["result"]


def reply(chat, msg_id, text):
    try:
        call("sendMessage", chat_id=chat, text=text, reply_to_message_id=msg_id)
    except Exception as e:
        print(clean(e))


def download(file_id, dest):
    info = call("getFile", file_id=file_id)
    url = f"https://api.telegram.org/file/bot{TOKEN}/{info['file_path']}"
    try:
        with urllib.request.urlopen(url, timeout=300) as r, open(dest, "wb") as f:
            while True:
                b = r.read(1 << 16)
                if not b:
                    break
                f.write(b)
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


def handle(msg):
    chat = msg["chat"]["id"]
    mid = msg["message_id"]
    sender = (msg.get("from") or {}).get("id")
    if sender not in ALLOWED:
        print(f"ignored a message from a user who is not allowed ({sender})")
        return False
    media = msg.get("audio")
    if media is None and msg.get("document") and str(msg["document"].get("mime_type", "")).startswith("audio/"):
        media = msg["document"]
    if media is None:
        if msg.get("document") or msg.get("voice") or msg.get("video"):
            reply(chat, mid, "فقط فایل صوتی (MP3، M4A، FLAC یا OGG) پذیرفته می‌شود.")
        return False
    size = media.get("file_size") or 0
    if size > LIMIT:
        reply(chat, mid, f"این فایل {size / 1048576:.1f} مگابایت است. ربات تلگرام فقط تا ۲۰ مگابایت را می‌تواند بگیرد؛ فایل کوچک‌تری بفرست یا آن را با add_song.py اضافه کن.")
        return False
    name = media.get("file_name") or "song.mp3"
    ext = os.path.splitext(name)[1].lower() or ".mp3"
    fields = parse_caption(msg.get("caption"))
    if "title" not in fields and media.get("title"):
        fields.setdefault("title", media["title"])
    if "artist" not in fields and media.get("performer"):
        fields.setdefault("artist", media["performer"])
    tmp = tempfile.mkdtemp()
    path = os.path.join(tmp, "upload" + ext)
    try:
        download(media["file_id"], path)
    except Exception as e:
        reply(chat, mid, "دانلود فایل از تلگرام ممکن نشد. دوباره بفرست.")
        print(clean(e))
        return False
    cmd = [sys.executable, os.path.join(HERE, "add_song.py"), path, "--host", HOST]
    for k in ("title", "artist", "album", "genre", "section"):
        if k in fields:
            cmd += ["--" + k, fields[k]]
    r = subprocess.run(cmd, capture_output=True, text=True, cwd=ROOT)
    out = clean((r.stdout or "") + (r.stderr or "")).strip()
    print(out[-2000:])
    if r.returncode != 0:
        why = out.splitlines()[-1] if out else "unknown error"
        if "no artist" in why:
            why = "خواننده در برچسب فایل نیست. در توضیح بنویس:  خواننده: نام خواننده"
        reply(chat, mid, "اضافه نشد: " + why)
        return False
    title = fields.get("title") or ""
    reply(chat, mid, "به آهنگ‌های نوا اضافه شد" + (f": {title}" if title else "") + ". چند دقیقه بعد در برنامه دیده می‌شود.")
    return True


def main():
    if not TOKEN or not ALLOWED:
        print("TELEGRAM_BOT_TOKEN or TELEGRAM_ALLOWED_IDS is not set; nothing to do.")
        return
    offset = 0
    try:
        offset = int(open(OFFSET_FILE).read().strip() or 0)
    except Exception:
        pass
    # getUpdates is refused while a webhook is set on the bot ("Conflict").
    try:
        hook = call("getWebhookInfo")
        if hook.get("url"):
            call("deleteWebhook", drop_pending_updates="false")
            print("removed the bot's webhook so getUpdates can read messages")
    except Exception as e:
        print(clean(e))
    updates = call("getUpdates", offset=offset, timeout=0, allowed_updates=json.dumps(["message"]))
    added = 0
    for u in updates:
        offset = max(offset, u["update_id"] + 1)
        msg = u.get("message")
        if msg:
            try:
                added += 1 if handle(msg) else 0
            except Exception as e:
                print(clean(e))
    if updates:
        # The next run asks from here, which also tells Telegram these were
        # handled. If publishing fails the file is not pushed and the same
        # messages are read again.
        os.makedirs(os.path.dirname(OFFSET_FILE), exist_ok=True)
        with open(OFFSET_FILE, "w") as f:
            f.write(f"{offset}\n")
    print(f"{len(updates)} updates, {added} songs added")


if __name__ == "__main__":
    main()
