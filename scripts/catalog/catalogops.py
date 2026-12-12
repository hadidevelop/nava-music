"""Changes to catalog.json made from the bot. Pure functions on the loaded
catalog (a dict) so each one is unit tested; the bot saves and commits.

Fields older apps do not know are ignored by them, so a hidden or scheduled
song is kept outside "items" (in "hiddenItems" and "scheduled"): an installed
app never shows it. The song of the day and the pinned songs are also written
as the sections "today" and "pinned", which older apps show as shelves and
newer apps place where the remote config says.
"""
import copy
import datetime
import hashlib
import os
import re

TEHRAN = datetime.timezone(datetime.timedelta(hours=3, minutes=30))
EDITABLE = {"title": "عنوان", "artist": "خواننده", "album": "آلبوم", "genre": "سبک", "year": "سال", "tags": "میکس‌ها"}
RESERVED_SECTIONS = {"today", "pinned"}
LRC_TIME = re.compile(r"\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]")


def short(sid):
    """A short stable key for a song or list id (Telegram buttons carry 64 bytes)."""
    return hashlib.sha1(str(sid).encode("utf-8")).hexdigest()[:10]


def all_songs(cat):
    return cat.get("items", []) + cat.get("hiddenItems", []) + cat.get("scheduled", [])


# Song moods the app knows (the app's Mood keys), by their Persian, Finglish
# and English names.
MOODS = {
    "sad": "sad", "غمگین": "sad", "غم": "sad", "ghamgin": "sad",
    "happy": "happy", "شاد": "happy", "shad": "happy",
    "romantic": "romantic", "عاشقانه": "romantic", "asheghane": "romantic", "love": "romantic",
    "calm": "calm", "آرام": "calm", "ارام": "calm", "aram": "calm", "chill": "calm",
    "energetic": "energetic", "پرانرژی": "energetic", "پر انرژی": "energetic", "energy": "energetic",
}
MOOD_FA = {"sad": "غمگین", "happy": "شاد", "romantic": "عاشقانه", "calm": "آرام", "energetic": "پرانرژی"}


def mood_key(text):
    """The mood key for a caption value, or None."""
    return MOODS.get((text or "").strip().lower().replace("ي", "ی").replace("\u200c", " "))


def set_mood(cat, key, mood):
    c = copy.deepcopy(cat)
    s, _ = find(c, key)
    if s is None:
        raise ValueError("آهنگ پیدا نشد")
    m = mood_key(mood)
    if m is None:
        raise ValueError("حال‌وهوا یکی از این‌هاست: " + "، ".join(MOOD_FA.values()))
    s["mood"] = m
    return c


# Hashtags in a song's caption put it in a mix of that name in the app:
# "#شاد" or "#میکس_رانندگی" (underscores are spaces). Letters of any script,
# digits, "_" and the zero-width non-joiner make up a tag.
HASHTAG = re.compile(r"#([^\W_][\w\u200c]*|_[\w\u200c]*[^\W_][\w\u200c]*)")


def hashtags(text):
    """The mix names in a caption, in order, each once (case and Arabic
    yeh/kaf ignored when comparing)."""
    out, seen = [], set()
    for m in HASHTAG.finditer(text or ""):
        name = " ".join(m.group(1).replace("_", " ").replace("ي", "ی").replace("ك", "ک").split()).strip("\u200c ")
        key = tag_key(name)
        if name and key not in seen:
            seen.add(key)
            out.append(name)
    return out


def tag_key(name):
    return " ".join((name or "").replace("ي", "ی").replace("ك", "ک").replace("\u200c", " ").lower().split())


def strip_hashtags(text):
    """Text without its hashtags (they never belong in a title or name)."""
    return " ".join(HASHTAG.sub(" ", text or "").split())


def set_tags(cat, key, tags):
    """Sets a song's mix tags; an empty list removes the field."""
    c = copy.deepcopy(cat)
    s, _ = find(c, key)
    if s is None:
        raise ValueError("آهنگ پیدا نشد")
    clean = hashtags(" ".join("#" + t.replace(" ", "_") for t in tags))
    if clean:
        s["tags"] = clean
    else:
        s.pop("tags", None)
    return c


def find(cat, key):
    """(song, where) by id or short key; where is items, hiddenItems or scheduled."""
    for where in ("items", "hiddenItems", "scheduled"):
        for s in cat.get(where, []):
            if s.get("id") == key or short(s.get("id")) == key:
                return s, where
    return None, None


def search(cat, query, norm, limit=20):
    q = norm(query)
    out = []
    for s in all_songs(cat):
        hay = norm(" ".join(str(s.get(k, "")) for k in ("title", "artist", "album", "genre", "id")))
        if not q or all(w in hay for w in q.split()):
            out.append(s)
    return out[:limit]


def bump(cat):
    cat["serial"] = int(cat.get("serial", 0)) + 1
    cat["updated"] = datetime.date.today().isoformat()
    return cat


def edit_field(cat, sid, field, value):
    c = copy.deepcopy(cat)
    s, _ = find(c, sid)
    if s is None:
        raise KeyError(sid)
    if field not in EDITABLE:
        raise ValueError("field")
    value = str(value).strip()
    if field == "year":
        value = to_ascii(value)
        if value and not re.fullmatch(r"(1[89]|20)\d\d", value):
            raise ValueError("سال باید چهار رقم باشد، مثل ۱۴۰۳ نه؛ مثل 2024")
        if value:
            s["year"] = int(value)
        else:
            s.pop("year", None)
    elif field == "tags":
        # "#شاد #میکس_رانندگی", or names one per line or between commas.
        names = hashtags(value) if "#" in value else [x.strip() for x in re.split(r"[,،\n]", value) if x.strip()]
        c = set_tags(c, sid, names)
        return bump(c)
    elif field in ("title", "artist") and not value:
        raise ValueError("خالی نمی‌شود")
    elif field == "genre" and not value:
        s.pop("genre", None)
    else:
        s[field] = value
    return bump(c)


def to_ascii(s):
    return str(s).translate(str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩", "01234567890123456789"))


def set_flag(cat, sid, field, on):
    c = copy.deepcopy(cat)
    s, _ = find(c, sid)
    if s is None:
        raise KeyError(sid)
    if on:
        s[field] = True
    else:
        s.pop(field, None)
    return bump(c)


def hide(cat, sid, hidden):
    c = copy.deepcopy(cat)
    s, where = find(c, sid)
    if s is None:
        raise KeyError(sid)
    if hidden and where == "items":
        c["items"] = [x for x in c["items"] if x is not s]
        c.setdefault("hiddenItems", []).append(s)
    elif not hidden and where in ("hiddenItems", "scheduled"):
        c[where] = [x for x in c[where] if x is not s]
        s.pop("publishAt", None)
        c.setdefault("items", []).append(s)
    return bump(c)


def schedule(cat, sid, when):
    """Takes the song out of the app until `when` (aware datetime)."""
    c = copy.deepcopy(cat)
    s, where = find(c, sid)
    if s is None:
        raise KeyError(sid)
    c[where] = [x for x in c[where] if x is not s]
    s["publishAt"] = when.astimezone(TEHRAN).isoformat(timespec="minutes")
    c.setdefault("scheduled", []).append(s)
    return bump(c)


def due(cat, now):
    """Ids of scheduled songs whose time has come."""
    out = []
    for s in cat.get("scheduled", []):
        try:
            t = datetime.datetime.fromisoformat(s["publishAt"])
        except (KeyError, ValueError):
            t = now
        if t <= now:
            out.append(s["id"])
    return out


def publish_due(cat, now):
    ids = due(cat, now)
    c = cat
    for sid in ids:
        c = hide(c, sid, False)
    return c, ids


def parse_time(text, now=None):
    """A Tehran time from "1405-..."-free text: "2026-12-20 18:30", "18:30"
    (today, or tomorrow when past) or "+2h" / "+30m" / "+1d"."""
    now = now or datetime.datetime.now(TEHRAN)
    t = to_ascii(text).strip()
    m = re.fullmatch(r"\+(\d+)\s*([mhd])", t)
    if m:
        n = int(m.group(1))
        return now + {"m": datetime.timedelta(minutes=n), "h": datetime.timedelta(hours=n), "d": datetime.timedelta(days=n)}[m.group(2)]
    m = re.fullmatch(r"(\d{4})[-/](\d{1,2})[-/](\d{1,2})(?:[ T](\d{1,2}):(\d{2}))?", t)
    if m:
        y, mo, d = int(m.group(1)), int(m.group(2)), int(m.group(3))
        if y < 1900:
            raise ValueError("تاریخ میلادی بنویس، مثل 2026-12-20 18:30")
        return datetime.datetime(y, mo, d, int(m.group(4) or 0), int(m.group(5) or 0), tzinfo=TEHRAN)
    m = re.fullmatch(r"(\d{1,2}):(\d{2})", t)
    if m:
        x = now.astimezone(TEHRAN).replace(hour=int(m.group(1)), minute=int(m.group(2)), second=0, microsecond=0)
        return x if x > now else x + datetime.timedelta(days=1)
    raise ValueError("زمان را این‌طور بنویس: 2026-12-20 18:30 یا 18:30 یا +2h")


def remove(cat, sid):
    """(new catalog, repo paths of the song's own files to delete)."""
    c = copy.deepcopy(cat)
    s, where = find(c, sid)
    if s is None:
        raise KeyError(sid)
    c[where] = [x for x in c[where] if x is not s]
    sid = s["id"]
    for sec in c.get("sections", []):
        sec["items"] = [x for x in sec.get("items", []) if x != sid]
    c["sections"] = [x for x in c.get("sections", []) if x.get("items") or x.get("playlists")]
    for p in c.get("playlists", []):
        p["items"] = [x for x in p.get("items", []) if x != sid]
    c["pinned"] = [x for x in c.get("pinned", []) if x != sid]
    if not c["pinned"]:
        c.pop("pinned")
    if (c.get("featured") or {}).get("songId") == sid:
        c["featured"].pop("songId", None)
        if not c["featured"].get("artist"):
            c.pop("featured")
    c = _sync_reserved(c)
    files = [f"catalog/{s[k]}" for k in ("audioUrl", "coverUrl", "lyricsUrl") if str(s.get(k, "")).startswith("media/")]
    return bump(c), files


def set_album(cat, sids, album):
    c = copy.deepcopy(cat)
    for sid in sids:
        s, _ = find(c, sid)
        if s is None:
            raise KeyError(sid)
        s["album"] = album.strip()
    return bump(c)


def set_media(cat, sid, field, rel):
    """Points coverUrl/lyricsUrl at a file in catalog/ (rel like media/x.jpg) or removes it."""
    c = copy.deepcopy(cat)
    s, _ = find(c, sid)
    if s is None:
        raise KeyError(sid)
    if rel:
        s[field] = rel
    else:
        s.pop(field, None)
    return bump(c)


def pin_rev(cat, sid, sha):
    c = copy.deepcopy(cat)
    s, _ = find(c, sid)
    if s is not None:
        s["rev"] = sha
    return bump(c)


def lrc_kind(text):
    """"synced" for LRC with time tags, "plain" for other text, None when empty."""
    lines = [x for x in str(text).splitlines() if x.strip()]
    if not lines:
        return None
    timed = sum(1 for x in lines if LRC_TIME.match(x.strip()))
    return "synced" if timed >= max(1, len(lines) // 3) else "plain"


# ---- curation: sections (shelves), playlists, pinned, featured, artists ----

def slug_id(title, taken):
    base = re.sub(r"[^a-z0-9]+", "-", str(title).lower()).strip("-")[:24] or "x"
    if base == "x" or base in taken:
        base = "l-" + hashlib.sha1(str(title).encode()).hexdigest()[:6]
    i, out = 2, base
    while out in taken:
        out = f"{base}-{i}"
        i += 1
    return out


def add_section(cat, title, kind="row"):
    if kind not in ("row", "featured", "list"):
        raise ValueError("kind")
    c = copy.deepcopy(cat)
    secs = c.setdefault("sections", [])
    sid = slug_id(title, {s["id"] for s in secs} | RESERVED_SECTIONS)
    secs.append({"id": sid, "title": title.strip(), "kind": kind, "items": [], "playlists": []})
    return bump(c), sid


def add_playlist(cat, title, description=""):
    c = copy.deepcopy(cat)
    pls = c.setdefault("playlists", [])
    pid = slug_id(title, {p["id"] for p in pls})
    pls.append({"id": pid, "title": title.strip(), "description": description.strip(), "items": []})
    return bump(c), pid


def find_list(cat, kind, key):
    for x in cat.get(kind, []):
        if x.get("id") == key or short(x.get("id")) == key:
            return x
    return None


def edit_list(cat, kind, key, field, value):
    c = copy.deepcopy(cat)
    x = find_list(c, kind, key)
    if x is None:
        raise KeyError(key)
    if field not in ("title", "description", "kind"):
        raise ValueError("field")
    if field == "kind" and value not in ("row", "featured", "list"):
        raise ValueError("kind")
    x[field] = value.strip()
    return bump(c)


def delete_list(cat, kind, key):
    c = copy.deepcopy(cat)
    x = find_list(c, kind, key)
    if x is None:
        raise KeyError(key)
    c[kind] = [y for y in c[kind] if y is not x]
    if kind == "playlists":
        for s in c.get("sections", []):
            s["playlists"] = [p for p in s.get("playlists", []) if p != x["id"]]
    return bump(c)


def move_list(cat, kind, key, delta):
    c = copy.deepcopy(cat)
    x = find_list(c, kind, key)
    if x is None:
        raise KeyError(key)
    lst = c[kind]
    i = lst.index(x)
    j = max(0, min(len(lst) - 1, i + delta))
    lst.insert(j, lst.pop(i))
    return bump(c)


def toggle_member(cat, kind, key, member, field="items"):
    """Adds or removes a song (or a playlist, field=playlists) in a section or playlist."""
    c = copy.deepcopy(cat)
    x = find_list(c, kind, key)
    if x is None:
        raise KeyError(key)
    lst = x.setdefault(field, [])
    if member in lst:
        lst.remove(member)
    else:
        lst.append(member)
    return bump(c)


def move_member(cat, kind, key, member, delta, field="items"):
    c = copy.deepcopy(cat)
    x = find_list(c, kind, key)
    if x is None or member not in x.get(field, []):
        raise KeyError(key)
    lst = x[field]
    i = lst.index(member)
    j = max(0, min(len(lst) - 1, i + delta))
    lst.insert(j, lst.pop(i))
    return bump(c)


def _sync_reserved(c):
    """Writes "today" and "pinned" as sections (for apps before remote config)."""
    secs = [s for s in c.get("sections", []) if s.get("id") not in RESERVED_SECTIONS]
    head = []
    f = (c.get("featured") or {}).get("songId")
    if f:
        head.append({"id": "today", "title": "پیشنهاد امروز", "titleEn": "Today's pick", "kind": "featured", "items": [f]})
    if c.get("pinned"):
        head.append({"id": "pinned", "title": "پیشنهاد اویکو بیت", "titleEn": "Aviko Beat picks", "kind": "row", "items": list(c["pinned"])})
    c["sections"] = head + secs
    return c


def toggle_pin(cat, sid):
    c = copy.deepcopy(cat)
    s, _ = find(c, sid)
    if s is None:
        raise KeyError(sid)
    p = c.setdefault("pinned", [])
    if s["id"] in p:
        p.remove(s["id"])
    else:
        p.insert(0, s["id"])
    if not p:
        c.pop("pinned")
    return bump(_sync_reserved(c))


def set_featured(cat, song=None, artist=None, today=None):
    c = copy.deepcopy(cat)
    f = dict(c.get("featured") or {})
    if song is not None:
        s, _ = find(c, song)
        if s is None and song:
            raise KeyError(song)
        if s:
            f["songId"] = s["id"]
        else:
            f.pop("songId", None)
    if artist is not None:
        if artist:
            f["artist"] = artist.strip()
        else:
            f.pop("artist", None)
    f["date"] = (today or datetime.datetime.now(TEHRAN).date()).isoformat()
    c["featured"] = f
    if not f.get("songId") and not f.get("artist"):
        c.pop("featured")
    return bump(_sync_reserved(c))


def artists(cat):
    names = []
    for s in cat.get("items", []):
        a = str(s.get("artist", "")).strip()
        if a and a not in names:
            names.append(a)
    return names


def set_artist(cat, name, field, value):
    if field not in ("bio", "photoUrl"):
        raise ValueError("field")
    c = copy.deepcopy(cat)
    arts = c.setdefault("artists", [])
    a = next((x for x in arts if x.get("name") == name), None)
    if a is None:
        a = {"name": name}
        arts.append(a)
    if value:
        a[field] = value.strip()
    else:
        a.pop(field, None)
    c["artists"] = [x for x in arts if len(x) > 1]
    if not c["artists"]:
        c.pop("artists")
    return bump(c)


def validate(cat):
    """Problems that would break the app or the tools."""
    errs = []
    ids = set()
    for where in ("items", "hiddenItems", "scheduled"):
        for s in cat.get(where, []):
            sid = s.get("id")
            if not sid or sid in ids:
                errs.append(f"{where}: missing or repeated id {sid!r}")
            ids.add(sid)
            if not str(s.get("title", "")).strip() or not str(s.get("audioUrl", "")).strip():
                errs.append(f"{sid}: title and audioUrl are needed")
            if where == "scheduled" and "publishAt" not in s:
                errs.append(f"{sid}: scheduled without publishAt")
    pl = {p.get("id") for p in cat.get("playlists", [])}
    for sec in cat.get("sections", []):
        for x in sec.get("playlists", []):
            if x not in pl:
                errs.append(f"section {sec.get('id')}: unknown playlist {x}")
    if not isinstance(cat.get("serial", 0), int):
        errs.append("serial is not a number")
    return errs


def media_name(sid, ext, rev_hint=""):
    """A new file name for a replaced cover or lyrics (a CDN keeps old files by name)."""
    stamp = datetime.datetime.now(datetime.timezone.utc).strftime("%y%m%d%H%M%S")
    return f"media/{sid}-{stamp}{ext}"


def media_path(root, rel):
    return os.path.join(root, "catalog", rel)
