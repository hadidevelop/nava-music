"""Telegram Bot API calls. The token is read from the environment and
replaced by *** in every error and log line."""
import json
import os
import shutil
import urllib.error
import urllib.parse
import urllib.request
import uuid

TOKEN = os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()


def clean(text):
    s = str(text)
    for v in (TOKEN, os.environ.get("GITHUB_TOKEN", "")):
        if v:
            s = s.replace(v, "***")
    return s


def _open(req, http_timeout):
    try:
        with urllib.request.urlopen(req, timeout=http_timeout) as r:
            out = json.loads(r.read())
    except urllib.error.HTTPError as e:
        try:
            desc = json.loads(e.read()).get("description")
        except Exception:
            desc = str(e)
        raise RuntimeError(clean(f"{desc}")) from None
    except Exception as e:
        raise RuntimeError(clean(f"failed: {e}")) from None
    if not out.get("ok"):
        raise RuntimeError(clean(f"{out.get('description')}"))
    return out["result"]


def call(method, http_timeout=60, **params):
    body = {}
    for k, v in params.items():
        if v is None:
            continue
        body[k] = json.dumps(v, ensure_ascii=False) if isinstance(v, (dict, list)) else v
    req = urllib.request.Request(f"https://api.telegram.org/bot{TOKEN}/{method}", data=urllib.parse.urlencode(body).encode())
    try:
        return _open(req, http_timeout)
    except RuntimeError as e:
        raise RuntimeError(f"{method}: {e}") from None


def kb(rows):
    """Inline keyboard from rows of (text, callback data) or (text, url=...)."""
    out = []
    for row in rows:
        r = []
        for b in row:
            if b is None:
                continue
            text, data = b[0], b[1]
            if isinstance(data, str) and data.startswith("https://"):
                r.append({"text": text, "url": data})
            else:
                assert len(data.encode()) <= 64, data
                r.append({"text": text, "callback_data": data})
        if r:
            out.append(r)
    return {"inline_keyboard": out}


# Chats whose old bottom keyboard (from earlier versions of the bot) was
# already removed in this run.
CLEARED = set()
REMOVE_KEYBOARD = {"remove_keyboard": True}


def clear_markup(chat):
    """remove_keyboard the first time a message without buttons goes to a chat."""
    if chat in CLEARED:
        return None
    CLEARED.add(chat)
    return REMOVE_KEYBOARD


def send(chat, text, keyboard=None, reply_to=None, force_reply=False, placeholder=None):
    markup = keyboard
    if keyboard is REMOVE_KEYBOARD:
        CLEARED.add(chat)
    elif markup is None and not force_reply:
        markup = clear_markup(chat)
    if force_reply:
        markup = {"force_reply": True, "selective": True}
        if placeholder:
            markup["input_field_placeholder"] = placeholder[:64]
    try:
        return call("sendMessage", chat_id=chat, text=text[:4096], reply_markup=markup,
                    reply_to_message_id=reply_to, allow_sending_without_reply="true" if reply_to else None,
                    disable_web_page_preview="true")
    except Exception as e:
        print(clean(e))
        return None


def send_photo(chat, url, caption=""):
    """Sends a picture by its https url (Telegram fetches it)."""
    try:
        return call("sendPhoto", chat_id=chat, photo=url, caption=caption[:1000] or None)
    except Exception as e:
        print(clean(e))
        return None


def edit(chat, msg_id, text, keyboard=None):
    try:
        return call("editMessageText", chat_id=chat, message_id=msg_id, text=text[:4096], reply_markup=keyboard,
                    disable_web_page_preview="true")
    except Exception as e:
        if "not modified" not in str(e):
            print(clean(e))
            return send(chat, text, keyboard)
        return None


def answer(cb_id, text=None, alert=False):
    try:
        call("answerCallbackQuery", callback_query_id=cb_id, text=(text or "")[:200] or None, show_alert="true" if alert else None)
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
    return dest


def send_document(chat, path, caption=""):
    """Uploads a file to the chat (multipart)."""
    boundary = uuid.uuid4().hex
    name = os.path.basename(path)
    parts = []
    for k, v in (("chat_id", str(chat)), ("caption", caption[:1000])):
        parts.append(f"--{boundary}\r\nContent-Disposition: form-data; name=\"{k}\"\r\n\r\n{v}\r\n".encode())
    with open(path, "rb") as f:
        data = f.read()
    parts.append(f"--{boundary}\r\nContent-Disposition: form-data; name=\"document\"; filename=\"{name}\"\r\nContent-Type: application/octet-stream\r\n\r\n".encode() + data + b"\r\n")
    parts.append(f"--{boundary}--\r\n".encode())
    req = urllib.request.Request(f"https://api.telegram.org/bot{TOKEN}/sendDocument", data=b"".join(parts),
                                 headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
    return _open(req, 300)


def set_commands(commands, scope=None):
    try:
        call("setMyCommands", commands=[{"command": c, "description": d} for c, d in commands], scope=scope)
    except Exception as e:
        print(clean(e))
