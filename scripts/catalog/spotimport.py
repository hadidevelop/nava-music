"""Spotify link import for the bot: previews, drafts and catalog changes.

A link sent alone makes a draft: the song's details wait (at most 24 hours)
for the audio file from the same person. Drafts live in bot/spotify-drafts.json
on main, so the next listener still knows them; the sender is stored only as
the same keyed hash roles.py uses. Nothing secret is written there.
"""
import copy
import json
import os
import secrets
import time

import catalogops as co
import lyrics as ly
import navacat as nc
import repo
import spotify as sp

TTL = 24 * 3600
PATH = os.path.join(repo.ROOT, "bot", "spotify-drafts.json")

# Parts of an import someone can pick ("Choose fields"); bit order is fixed
# because buttons carry the mask.
PARTS = [("title", "عنوان"), ("artist", "خواننده"), ("album", "آلبوم"), ("year", "سال"),
         ("explicit", "علامت بزرگسال"), ("cover", "کاور"), ("lyrics", "متن آهنگ"),
         ("info", "لینک اسپاتیفای، ISRC و شمارهٔ آهنگ")]
ALL = (1 << len(PARTS)) - 1


def has(mask, part):
    return bool(mask >> [p for p, _ in PARTS].index(part) & 1)


def mask_hex(mask):
    return f"{mask:02x}"


# ---- drafts ----

def load_drafts(now=None, path=None):
    now = now or time.time()
    try:
        with open(path or PATH, encoding="utf-8") as f:
            d = json.load(f)
    except (FileNotFoundError, ValueError):
        d = {}
    drafts = {k: v for k, v in (d.get("drafts") or {}).items() if now - float(v.get("created", 0)) < TTL}
    return {"version": 1, "drafts": drafts}


def save_drafts(d, path=None):
    path = path or PATH
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(d, f, ensure_ascii=False, indent=1, sort_keys=True)
        f.write("\n")


def _clean(info):
    return {k: v for k, v in info.items() if k not in ("sources", "failed")}


def add_draft(d, user_key, kind, info, now=None):
    did = secrets.token_hex(4)
    d = copy.deepcopy(d)
    d["drafts"][did] = {"user": user_key, "kind": kind, "created": int(now or time.time()), "info": _clean(info), "used": []}
    return d, did


def latest_draft(d, user_key):
    mine = [(v["created"], k) for k, v in d["drafts"].items() if v.get("user") == user_key]
    return max(mine)[1] if mine else None


def commit_drafts(message):
    """Commits the drafts file to main (not a change for /undo)."""
    sha = repo.commit(["bot/spotify-drafts.json"], message, None)
    return sha


# ---- reading a link ----

def read(text):
    """(kind, data, lyrics) for the Spotify link in text:
    ("track", info, lyr), ("album", album, None), or (None, Persian reason, None)."""
    link = sp.find_link(text)
    if not link:
        return None, "لینک اسپاتیفای در پیام نبود.", None
    got = sp.resolve(link)
    if not got:
        return None, "این لینک کوتاه اسپاتیفای باز نشد. لینک کامل آهنگ را از دکمهٔ Share > Copy link بفرست.", None
    kind, sid = got
    if kind == "album":
        a = sp.album(sid)
        if not a.get("tracks"):
            return None, "اطلاعات این آلبوم از اسپاتیفای خوانده نشد. چند دقیقهٔ دیگر دوباره بفرست.", None
        return "album", a, None
    info = sp.track(sid)
    if not info.get("title"):
        return None, "اطلاعات این آهنگ از اسپاتیفای خوانده نشد. چند دقیقهٔ دیگر دوباره بفرست.", None
    return "track", info, ly.find(info)


def lyrics_label(lyr):
    k = (lyr or {}).get("kind")
    return {"synced": "همگام با آهنگ", "plain": "ساده (بدون زمان)"}.get(k, "پیدا نشد")


def preview(info, lyr, head="از اسپاتیفای:"):
    lines = [head, f"عنوان: {info.get('title') or '-'}", f"خواننده: {sp.artist_text(info.get('artists')) or '-'}",
             f"آلبوم: {info.get('album') or '-'}", f"تاریخ انتشار: {info.get('release_date') or '-'}",
             f"شمارهٔ آهنگ در آلبوم: {info.get('track_number') or '-'}", f"مدت: {sp.duration_text(info.get('duration_ms'))}",
             f"بزرگسال: {'-' if info.get('explicit') is None else ('بله' if info.get('explicit') else 'نه')}",
             f"ISRC: {info.get('isrc') or '-'}", f"کاور: {'دارد' if info.get('cover_url') else 'ندارد'}",
             f"متن آهنگ: {lyrics_label(lyr)}"]
    if lyr and lyr.get("kind"):
        lines += ["  " + x for x in ly.first_lines(lyr.get("text"), 3)]
    elif lyr and lyr.get("why"):
        lines.append("  " + lyr["why"])
    miss = [sp.FIELDS[k] for k in info.get("missing", []) if k in sp.FIELDS]
    if miss:
        lines.append("خوانده نشد: " + "، ".join(miss))
    return "\n".join(lines)


def album_preview(a):
    lines = [f"آلبوم از اسپاتیفای: {a.get('album') or '-'}", f"خواننده: {sp.artist_text(a.get('artists')) or '-'}",
             f"تاریخ انتشار: {a.get('release_date') or '-'}", f"کاور: {'دارد' if a.get('cover_url') else 'ندارد'}",
             f"آهنگ‌ها ({len(a.get('tracks', []))}):"]
    lines += [f"{t.get('track_number') or i + 1}. {t.get('title') or '-'}" for i, t in enumerate(a.get("tracks", []))]
    return "\n".join(lines)


# ---- album drafts: which track is this audio? ----

def match_album_track(d_album, used, names, number=None):
    """The album track for an audio file: by number (caption "شماره: 3") or
    by the same title as the file's title tags/name. None when unsure."""
    tracks = [t for t in d_album.get("tracks", []) if t["id"] not in used]
    if number:
        return next((t for t in tracks if str(t.get("track_number")) == str(number)), None)
    hits = []
    for t in tracks:
        bt = nc.norm(ly.base_title(t.get("title") or ""))
        if bt and any(nc.norm(ly.base_title(n)) == bt and ly.versions(n) == ly.versions(t.get("title") or "") for n in names if n):
            hits.append(t)
    return hits[0] if len(hits) == 1 else None


# ---- catalog ----

def catalog_fields(info):
    out = {}
    if info.get("title"):
        out["title"] = info["title"]
    if info.get("artists"):
        out["artist"] = sp.artist_text(info["artists"])
    if info.get("album"):
        out["album"] = info["album"]
    if info.get("year"):
        out["year"] = str(info["year"])
    return out


def apply_info(cat, sid, info, mask=ALL, cover_rel=None, lyrics_rel=None, lyrics_kind=None):
    """The catalog with the chosen parts of a Spotify import on song sid."""
    c = copy.deepcopy(cat)
    s, _ = co.find(c, sid)
    if s is None:
        raise KeyError(sid)
    f = catalog_fields(info)
    for part in ("title", "artist", "album"):
        if has(mask, part) and f.get(part):
            s[part] = f[part]
    if has(mask, "year") and f.get("year"):
        s["year"] = int(f["year"])
    if has(mask, "explicit") and info.get("explicit") is not None:
        if info["explicit"]:
            s["explicit"] = True
        else:
            s.pop("explicit", None)
    if has(mask, "cover") and cover_rel:
        s["coverUrl"] = cover_rel
    if has(mask, "lyrics") and lyrics_rel:
        s["lyricsUrl"] = lyrics_rel
        if lyrics_kind == "synced":
            s["lyricsSynced"] = True
        else:
            s.pop("lyricsSynced", None)
    if has(mask, "info"):
        if info.get("spotify_url"):
            s["spotifyUrl"] = info["spotify_url"]
        for k, ck in (("isrc", "isrc"), ("track_number", "trackNumber"), ("release_date", "releaseDate")):
            if info.get(k):
                s[ck] = info[k]
    return co.bump(c)
