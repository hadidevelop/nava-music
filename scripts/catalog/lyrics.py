"""Lyrics from LRCLIB (lrclib.net, public, no key) for a song known from
Spotify. Only the same song is taken: same title (brackets, "feat." and a
" - Remastered" style suffix aside), the same version (no remix, live,
acoustic and so on unless the song itself is one), a shared artist and a
duration within 2 seconds. Synced LRC is preferred over plain text. When
nothing matches for sure, nothing is returned.
"""
import json
import re
import urllib.parse

import navacat as nc
import spotify as sp

API = "https://lrclib.net/api"
MAX_DIFF = 2.0
VERSION_WORDS = ["remix", "rmx", "live", "acoustic", "instrumental", "karaoke", "cover", "sped up", "slowed", "mashup",
                 "unplugged", "demo", "reverb", "nightcore", "8d", "orchestral", "piano version",
                 "ریمیکس", "رمیکس", "لایو", "اجرای زنده", "بی کلام", "بیکلام", "آکوستیک", "کاور"]
LIVE_ALBUM = re.compile(r"(?i)\b(live|concert|unplugged|in concert|tour)\b|^\d{4}-\d{2}-\d{2}:|اجرای زنده|کنسرت")


def versions(s):
    k = " " + nc.norm(s) + " "
    return {w for w in VERSION_WORDS if " " + nc.norm(w) + " " in k}


def base_title(s):
    s = re.sub(r"[\[(].*?[\])]", " ", s or "")
    s = re.sub(r"\s+-\s+.*$", "", s)
    s = re.sub(r"(?i)\s(feat|ft|featuring)\.?\s.*", "", s)
    return s.strip()


def _artists(s):
    parts = re.split(r"(?i)\s(?:feat|ft|featuring|x|and|&|و)\.?\s|[,&،/;]", s or "")
    return {nc.norm(p) for p in parts if nc.norm(p)}


def same_song(info, cand, need_album=False):
    """True when an LRCLIB (or Deezer) row is the same recording as the
    Spotify track info."""
    t, ct = info.get("title", ""), cand.get("trackName") or cand.get("name") or ""
    if not nc.norm(base_title(t)) or nc.norm(base_title(t)) != nc.norm(base_title(ct)):
        return False
    if versions(t) != versions(ct):
        return False
    mine = set()
    for a in info.get("artists") or []:
        mine |= _artists(a)
    if not (mine & _artists(cand.get("artistName", ""))):
        return False
    dur = info.get("duration_ms")
    cd = cand.get("duration")
    if not dur or cd is None or abs(float(cd) - dur / 1000.0) > MAX_DIFF:
        return False
    album = cand.get("albumName") or ""
    if LIVE_ALBUM.search(album) and not LIVE_ALBUM.search(info.get("album") or ""):
        return False
    if need_album and nc.norm(base_title(album)) != nc.norm(base_title(info.get("album") or "")):
        return False
    return True


def _album_same(info, cand):
    return nc.norm(base_title(cand.get("albumName") or "")) == nc.norm(base_title(info.get("album") or ""))


def _get(url):
    status, _, body = sp.HTTP(url)
    if status != 200 or not body:
        return None
    try:
        return json.loads(body)
    except ValueError:
        return None


def find(info):
    """{"kind": "synced"|"plain", "text": ..., "id": lrclib id} or
    {"kind": None, "why": Persian reason}."""
    if not info.get("title") or not info.get("artists") or not info.get("duration_ms"):
        return {"kind": None, "why": "عنوان، خواننده یا مدت آهنگ از اسپاتیفای خوانده نشد"}
    title = base_title(info["title"])
    artist = info["artists"][0]
    cands = []
    q = {"track_name": title, "artist_name": artist, "duration": str(int(round(info["duration_ms"] / 1000)))}
    if info.get("album"):
        q["album_name"] = info["album"]
    got = _get(f"{API}/get?" + urllib.parse.urlencode(q))
    if isinstance(got, dict) and got.get("id"):
        cands.append(got)
    rows = _get(f"{API}/search?" + urllib.parse.urlencode({"track_name": title, "artist_name": artist}))
    if isinstance(rows, list):
        cands += [r for r in rows if isinstance(r, dict)]
    good = [c for c in cands if same_song(info, c) and not c.get("instrumental")
            and ((c.get("syncedLyrics") or "").strip() or (c.get("plainLyrics") or "").strip())]
    if not good:
        return {"kind": None, "why": "متن مطمئنی برای همین نسخهٔ آهنگ پیدا نشد"}
    good.sort(key=lambda c: (not (c.get("syncedLyrics") or "").strip(), not _album_same(info, c),
                             abs(float(c["duration"]) - info["duration_ms"] / 1000.0)))
    c = good[0]
    if (c.get("syncedLyrics") or "").strip():
        return {"kind": "synced", "text": c["syncedLyrics"].strip() + "\n", "id": c.get("id")}
    return {"kind": "plain", "text": c["plainLyrics"].strip() + "\n", "id": c.get("id")}


def first_lines(text, n=3):
    out = []
    for line in (text or "").splitlines():
        line = re.sub(r"^(\[\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?\]\s*)+", "", line).strip()
        if line:
            out.append(line)
        if len(out) >= n:
            break
    return out
