"""Who may use the bot. The ids in the TELEGRAM_ALLOWED_IDS secret are always
owners. More owners and editors live in bot/roles.json, stored only as
keyed hashes of their Telegram ids (keyed with the bot token), so the
public repo does not show who they are."""
import hashlib
import hmac
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
PATH = os.path.join(ROOT, "bot", "roles.json")
ROLES = ("owner", "editor")
ROLE_FA = {"owner": "مالک", "editor": "ویرایشگر"}


def key_of(user_id, secret):
    return hmac.new(secret.encode(), str(int(user_id)).encode(), hashlib.sha256).hexdigest()[:20]


def load(path=None):
    path = path or PATH
    try:
        with open(path, encoding="utf-8") as f:
            d = json.load(f)
    except FileNotFoundError:
        d = {}
    members = {k: v for k, v in (d.get("members") or {}).items() if v in ROLES}
    return {"version": 1, "members": members}


def save(d, path=None):
    path = path or PATH
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(d, f, indent=2, sort_keys=True)
        f.write("\n")


def role_of(user_id, secret, allowed_ids, data=None):
    if user_id is None:
        return None
    if int(user_id) in allowed_ids:
        return "owner"
    if not secret:
        return None
    data = data if data is not None else load()
    return data["members"].get(key_of(user_id, secret))


def set_role(data, user_id, role, secret):
    d = {"version": 1, "members": dict(data["members"])}
    k = key_of(user_id, secret)
    if role is None:
        d["members"].pop(k, None)
    elif role in ROLES:
        d["members"][k] = role
    else:
        raise ValueError(role)
    return d

