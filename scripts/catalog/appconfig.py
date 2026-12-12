"""The app's remote config: catalog/app-config.json.

The app reads it through the same mirrors as catalog.json. The bot is the
only writer; every change goes through validate() before it is saved, so a
bad value never reaches a phone. See docs/app-config.md for the schema.
"""
import copy
import datetime
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
PATH = os.path.join(ROOT, "catalog", "app-config.json")
REPO = os.environ.get("NAVA_REPO", "hadidevelop/nava-music")

SCHEMA = 1

# Features the app can turn on or off. Unknown names are kept (an older bot
# must not drop a flag a newer app knows) but must look like a flag name.
FLAGS = {
    "home.featured": "پیشنهاد روز در خانه",
    "home.pinned": "آهنگ‌های سنجاق‌شده در خانه",
    "home.mix": "میکس روزانه",
    "home.most": "پرپخش‌ترین‌ها",
    "home.added": "تازه‌ها",
    "home.shelves": "قفسه‌ها و پلی‌لیست‌ها",
    "lyrics": "متن آهنگ",
    "artistPages": "صفحهٔ خواننده",
    "downloads": "دانلود برای پخش آفلاین",
    "onlineCovers": "جست‌وجوی کاور آنلاین",
    "messages": "بنر و اطلاعیه",
    "explicit": "نمایش آهنگ‌های با محتوای بزرگسال",
}

HOME_SECTIONS = ["featured", "pinned", "mix", "most", "added", "shelves"]
HOME_TITLES = {"featured": "پیشنهاد روز", "pinned": "سنجاق‌شده", "mix": "میکس روزانه",
               "most": "پرپخش‌ترین‌ها", "added": "تازه‌ها", "shelves": "قفسه‌ها"}

# The places the app reads the repo from, in the app's default order. The
# GitHub ones can be moved but never disabled, so a phone always has a way.
MIRRORS = ["local", "cdn", "fastly", "gcore", "testingcf", "quantil", "raw", "github"]
ALWAYS_ON = {"raw", "github"}

COVER_SOURCES = ["index", "wordpress", "wsrv", "itunes", "deezer", "musicbrainz", "spotify"]

# Settings the app may take as defaults (only for people who never changed them).
DEFAULTS = {
    "theme": ("enum", ["DARK", "LIGHT", "SYSTEM"]),
    "language": ("enum", ["FA", "EN", "SYSTEM"]),
    "artColors": ("bool", None),
    "haptics": ("bool", None),
    "onlineCovers": ("bool", None),
    "reduceMotion": ("bool", None),
    "crossfadeSec": ("int", (0, 12)),
    "minDurationSec": ("int", (0, 120)),
}

MESSAGE_KINDS = ["banner", "announcement", "popup"]
APK_PREFIX = f"https://github.com/{REPO}/releases/download/"
LINK_RE = re.compile(r"^(https://[^\s]+|nava://[a-z]+(/[^\s]*)?)$")
FLAG_RE = re.compile(r"^[A-Za-z][A-Za-z0-9_.-]{0,40}$")
ID_RE = re.compile(r"^[A-Za-z0-9_-]{1,40}$")
TIME_RE = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2})?([+-]\d{2}:\d{2}|Z)$")


def default():
    return {
        "schema": SCHEMA,
        "serial": 0,
        "updated": "",
        "update": {"latestVersionCode": 0, "latestVersionName": "", "minVersionCode": 0, "apkUrl": "", "notes": ""},
        "maintenance": {"enabled": False, "message": ""},
        "killSwitch": {"enabled": False, "message": ""},
        "flags": {},
        "defaults": {},
        "home": {"order": list(HOME_SECTIONS)},
        "mirrors": {"order": [], "disabled": []},
        "coverSources": {"disabled": []},
        "messages": [],
        "changelog": [],
    }


def _time_ok(v):
    if v in (None, ""):
        return True
    if not isinstance(v, str) or not TIME_RE.match(v):
        return False
    try:
        datetime.datetime.fromisoformat(v.replace("Z", "+00:00"))
        return True
    except ValueError:
        return False


def _int(v):
    return isinstance(v, int) and not isinstance(v, bool)


def validate(cfg):
    """A list of problems (empty when the config is fine)."""
    errs = []
    if not isinstance(cfg, dict):
        return ["config is not an object"]
    if cfg.get("schema") != SCHEMA:
        errs.append(f"schema must be {SCHEMA}")
    if not _int(cfg.get("serial")) or cfg["serial"] < 0:
        errs.append("serial must be a whole number >= 0")
    up = cfg.get("update", {})
    if not isinstance(up, dict):
        errs.append("update must be an object")
    else:
        for k in ("latestVersionCode", "minVersionCode"):
            if not _int(up.get(k, 0)) or up.get(k, 0) < 0:
                errs.append(f"update.{k} must be a whole number >= 0")
        if _int(up.get("minVersionCode", 0)) and _int(up.get("latestVersionCode", 0)) and up.get("minVersionCode", 0) > up.get("latestVersionCode", 0):
            errs.append("update.minVersionCode is above latestVersionCode")
        url = up.get("apkUrl", "")
        if url and not (isinstance(url, str) and url.startswith(APK_PREFIX) and url.endswith(".apk")):
            errs.append("update.apkUrl must be an APK of a GitHub release of this repo")
        if (up.get("minVersionCode", 0) or up.get("latestVersionCode", 0)) and not url:
            errs.append("update needs apkUrl when a version is set")
    for k in ("maintenance", "killSwitch"):
        v = cfg.get(k, {})
        if not isinstance(v, dict) or not isinstance(v.get("enabled", False), bool) or not isinstance(v.get("message", ""), str):
            errs.append(f"{k} must have enabled (true/false) and message (text)")
        elif not _time_ok(v.get("until")):
            errs.append(f"{k}.until is not a time")
    flags = cfg.get("flags", {})
    if not isinstance(flags, dict):
        errs.append("flags must be an object")
    else:
        for k, v in flags.items():
            if not FLAG_RE.match(str(k)) or not isinstance(v, bool):
                errs.append(f"flag {k}: name or value is not valid")
    dfl = cfg.get("defaults", {})
    if not isinstance(dfl, dict):
        errs.append("defaults must be an object")
    else:
        for k, v in dfl.items():
            if k not in DEFAULTS:
                errs.append(f"defaults.{k} is not a known setting")
                continue
            kind, arg = DEFAULTS[k]
            if kind == "bool" and not isinstance(v, bool):
                errs.append(f"defaults.{k} must be true or false")
            elif kind == "enum" and v not in arg:
                errs.append(f"defaults.{k} must be one of {', '.join(arg)}")
            elif kind == "int" and (not _int(v) or not arg[0] <= v <= arg[1]):
                errs.append(f"defaults.{k} must be {arg[0]}..{arg[1]}")
    order = (cfg.get("home") or {}).get("order", [])
    if not isinstance(order, list) or any(x not in HOME_SECTIONS for x in order) or len(set(order)) != len(order):
        errs.append("home.order must list home sections without repeats")
    mir = cfg.get("mirrors", {})
    if not isinstance(mir, dict):
        errs.append("mirrors must be an object")
    else:
        mo, md = mir.get("order", []), mir.get("disabled", [])
        if not isinstance(mo, list) or any(x not in MIRRORS for x in mo) or len(set(mo)) != len(mo):
            errs.append("mirrors.order must list known mirrors without repeats")
        if not isinstance(md, list) or any(x not in MIRRORS for x in md):
            errs.append("mirrors.disabled must list known mirrors")
        elif ALWAYS_ON & set(md):
            errs.append("the GitHub mirrors cannot be disabled")
    cs = (cfg.get("coverSources") or {}).get("disabled", [])
    if not isinstance(cs, list) or any(x not in COVER_SOURCES for x in cs):
        errs.append("coverSources.disabled must list known cover sources")
    msgs = cfg.get("messages", [])
    if not isinstance(msgs, list):
        errs.append("messages must be a list")
    else:
        ids = set()
        for m in msgs:
            if not isinstance(m, dict):
                errs.append("a message is not an object")
                continue
            mid = m.get("id", "")
            if not isinstance(mid, str) or not ID_RE.match(mid) or mid in ids:
                errs.append(f"message id {mid!r} is missing, not valid or repeated")
            ids.add(mid)
            if m.get("kind") not in MESSAGE_KINDS:
                errs.append(f"message {mid}: kind must be one of {', '.join(MESSAGE_KINDS)}")
            if not str(m.get("title", "")).strip() and not str(m.get("body", "")).strip():
                errs.append(f"message {mid}: title or body is needed")
            if len(str(m.get("body", ""))) > 2000 or len(str(m.get("title", ""))) > 200:
                errs.append(f"message {mid}: too long")
            if m.get("link") and not LINK_RE.match(str(m["link"])):
                errs.append(f"message {mid}: link must be https:// or nava://")
            for t in ("start", "end"):
                if not _time_ok(m.get(t)):
                    errs.append(f"message {mid}: {t} is not a time")
            for t in ("minVersionCode", "maxVersionCode"):
                if t in m and (not _int(m[t]) or m[t] < 0):
                    errs.append(f"message {mid}: {t} must be a whole number")
    cl = cfg.get("changelog", [])
    if not isinstance(cl, list) or any(not isinstance(c, dict) or not str(c.get("version", "")).strip() or not isinstance(c.get("notes", []), list) for c in cl):
        errs.append("changelog entries need version and notes")
    return errs


def load(path=None):
    import json
    path = path or PATH
    try:
        with open(path, encoding="utf-8") as f:
            cfg = json.load(f)
    except FileNotFoundError:
        return default()
    out = default()
    for k, v in cfg.items():
        out[k] = v
    return out


def save(cfg, path=None):
    """Validates, raises the serial and writes the file. Raises ValueError."""
    import json
    path = path or PATH
    nxt = copy.deepcopy(cfg)
    nxt["serial"] = int(nxt.get("serial", 0)) + 1
    nxt["updated"] = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    errs = validate(nxt)
    if errs:
        raise ValueError("; ".join(errs))
    with open(path, "w", encoding="utf-8") as f:
        json.dump(nxt, f, ensure_ascii=False, indent=2)
        f.write("\n")
    return nxt


# ---- changes the bot makes (each returns a new config) ----

def set_flag(cfg, name, on):
    if not FLAG_RE.match(name):
        raise ValueError("bad flag name")
    c = copy.deepcopy(cfg)
    c.setdefault("flags", {})[name] = bool(on)
    return c


def flag(cfg, name):
    return cfg.get("flags", {}).get(name, True)


def set_default(cfg, name, value):
    c = copy.deepcopy(cfg)
    if value is None:
        c.setdefault("defaults", {}).pop(name, None)
    else:
        c.setdefault("defaults", {})[name] = value
    return c


def parse_default(name, text):
    """A setting's value from the owner's text, or ValueError."""
    if name not in DEFAULTS:
        raise ValueError("unknown setting")
    kind, arg = DEFAULTS[name]
    t = str(text).strip()
    if kind == "bool":
        if t.lower() in ("true", "on", "1", "روشن", "بله"):
            return True
        if t.lower() in ("false", "off", "0", "خاموش", "نه"):
            return False
        raise ValueError("روشن یا خاموش")
    if kind == "enum":
        if t.upper() in arg:
            return t.upper()
        raise ValueError(" / ".join(arg))
    n = int(to_ascii_digits(t))
    if not arg[0] <= n <= arg[1]:
        raise ValueError(f"{arg[0]} تا {arg[1]}")
    return n


def to_ascii_digits(s):
    return str(s).translate(str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩", "01234567890123456789"))


def move(lst, item, delta):
    """The list with item moved by delta places (clamped)."""
    lst = list(lst)
    if item not in lst:
        return lst
    i = lst.index(item)
    j = max(0, min(len(lst) - 1, i + delta))
    lst.insert(j, lst.pop(i))
    return lst


def mirror_order(cfg):
    o = [m for m in cfg.get("mirrors", {}).get("order", []) if m in MIRRORS]
    return o + [m for m in MIRRORS if m not in o]


def home_order(cfg):
    o = [m for m in cfg.get("home", {}).get("order", []) if m in HOME_SECTIONS]
    return o + [m for m in HOME_SECTIONS if m not in o]


def toggle_in(cfg, section, key, item, allowed=None):
    c = copy.deepcopy(cfg)
    lst = c.setdefault(section, {}).setdefault(key, [])
    if item in lst:
        lst.remove(item)
    else:
        if allowed is not None and item not in allowed:
            raise ValueError("not allowed")
        lst.append(item)
    return c


def upsert_message(cfg, msg):
    c = copy.deepcopy(cfg)
    msgs = [m for m in c.get("messages", []) if m.get("id") != msg["id"]]
    msgs.append(msg)
    c["messages"] = msgs
    return c


def remove_message(cfg, mid):
    c = copy.deepcopy(cfg)
    c["messages"] = [m for m in c.get("messages", []) if m.get("id") != mid]
    return c


def active_messages(cfg, now, version_code):
    """Messages a phone at version_code shows at time now (aware datetime)."""
    out = []
    for m in cfg.get("messages", []):
        s, e = m.get("start"), m.get("end")
        if s and datetime.datetime.fromisoformat(s.replace("Z", "+00:00")) > now:
            continue
        if e and datetime.datetime.fromisoformat(e.replace("Z", "+00:00")) <= now:
            continue
        if version_code < m.get("minVersionCode", 0):
            continue
        if m.get("maxVersionCode") is not None and version_code > m["maxVersionCode"]:
            continue
        out.append(m)
    return out


def update_state(cfg, version_code):
    """"forced", "soft" or "none" for a phone at version_code."""
    up = cfg.get("update", {})
    if not up.get("apkUrl"):
        return "none"
    if version_code < up.get("minVersionCode", 0):
        return "forced"
    if version_code < up.get("latestVersionCode", 0):
        return "soft"
    return "none"
