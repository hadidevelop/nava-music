"""Spotify search for the Telegram bot: "/search name" (or a plain message
that is not a link or a command) lists the top tracks as buttons; the one
picked, once confirmed, becomes the same draft a Spotify link makes.

Metadata only, through the Spotify Web API search with the app's client
credentials (SPOTIFY_CLIENT_ID / SPOTIFY_CLIENT_SECRET). Audio is never
downloaded from Spotify or anywhere else; the owner sends the file."""
import base64
import json
import os
import re
import time
import urllib.error
import urllib.parse
import urllib.request

import spotify as sp

TIMEOUT = 10
LIMIT = 5
MAX_QUERY = 100
_token = {"value": None, "until": 0.0}


def _request(url, data=None, headers=None):
    """(status, body bytes); status 0 when the request failed. Retried once."""
    for attempt in range(2):
        req = urllib.request.Request(url, data=data, headers={"User-Agent": sp.UA, **(headers or {})})
        try:
            with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
                return r.status, r.read(2 * 1024 * 1024)
        except urllib.error.HTTPError as e:
            if e.code < 500 and e.code != 429:
                return e.code, b""
        except Exception as e:
            print(f"spotify search: {type(e).__name__}")
        time.sleep(1 + attempt)
    return 0, b""


HTTP = _request  # replaced in tests


def configured():
    return bool(os.environ.get("SPOTIFY_CLIENT_ID", "").strip() and os.environ.get("SPOTIFY_CLIENT_SECRET", "").strip())


def token():
    if _token["value"] and time.time() < _token["until"]:
        return _token["value"]
    cid = os.environ.get("SPOTIFY_CLIENT_ID", "").strip()
    secret = os.environ.get("SPOTIFY_CLIENT_SECRET", "").strip()
    if not cid or not secret:
        return None
    auth = base64.b64encode(f"{cid}:{secret}".encode()).decode()
    status, body = HTTP("https://accounts.spotify.com/api/token", b"grant_type=client_credentials",
                        {"Authorization": "Basic " + auth, "Content-Type": "application/x-www-form-urlencoded"})
    if status != 200:
        return None
    try:
        o = json.loads(body)
    except ValueError:
        return None
    _token["value"] = o.get("access_token")
    _token["until"] = time.time() + max(60, int(o.get("expires_in", 3600)) - 120)
    return _token["value"]


def query_of(text):
    """The search words of a message, or None when it is not a search: a
    link, another command, or nothing usable."""
    t = (text or "").strip()
    m = re.match(r"^/search(?:@\w+)?(?:\s+(.*))?$", t, re.S | re.I)
    if m:
        t = (m.group(1) or "").strip()
    elif t.startswith("/"):
        return None
    if not t or sp.find_link(t) or re.search(r"https?://", t):
        return None
    t = re.sub(r"\s+", " ", t)
    return t[:MAX_QUERY]


def parse_results(body):
    """Tracks from a search answer: id, title, artists, album, year, cover."""
    try:
        items = json.loads(body).get("tracks", {}).get("items", [])
    except (ValueError, AttributeError):
        return []
    out = []
    for it in items or []:
        if not isinstance(it, dict):
            continue
        tid = it.get("id") or ""
        if not re.fullmatch(r"[A-Za-z0-9]{22}", tid) or not it.get("name"):
            continue
        album = it.get("album") or {}
        date = album.get("release_date") or ""
        images = sorted(album.get("images") or [], key=lambda i: -(i.get("width") or 0))
        out.append({
            "id": tid,
            "title": it["name"],
            "artists": [a.get("name") for a in it.get("artists") or [] if a.get("name")],
            "album": album.get("name") or "",
            "year": int(date[:4]) if re.match(r"^\d{4}", date) else None,
            "cover_url": images[0]["url"] if images and images[0].get("url") else "",
            "duration_ms": it.get("duration_ms") or 0,
        })
    return out


def search(q, limit=LIMIT):
    """(results, problem). problem is a sentence for the chat, or None."""
    if not configured():
        return [], "جستجو در اسپاتیفای راه‌اندازی نشده (کلیدهای SPOTIFY_CLIENT_ID و SPOTIFY_CLIENT_SECRET). لینک آهنگ را بفرست."
    tok = token()
    if not tok:
        return [], "اسپاتیفای جواب نداد. کمی بعد دوباره جستجو کن یا لینک آهنگ را بفرست."
    url = "https://api.spotify.com/v1/search?" + urllib.parse.urlencode({"q": q, "type": "track", "limit": limit})
    status, body = HTTP(url, None, {"Authorization": "Bearer " + tok})
    if status == 401:
        _token["value"] = None
    if status == 403:
        # Spotify: "Active premium subscription required for the owner of the app".
        return [], PREMIUM_NEEDED
    if status != 200:
        return [], "اسپاتیفای جواب نداد. کمی بعد دوباره جستجو کن یا لینک آهنگ را بفرست."
    return parse_results(body)[:limit], None


PREMIUM_NEEDED = ("اسپاتیفای جستجو را رد کرد (۴۰۳): برای جستجو، حساب صاحب برنامهٔ اسپاتیفای باید Premium باشد. "
                  "تا آن موقع لینک آهنگ را بفرست.")


def label(r, width=60):
    """One button: title - artist (year)."""
    text = r["title"] + (" - " + ", ".join(r["artists"][:2]) if r["artists"] else "")
    if r.get("year"):
        text += f" ({r['year']})"
    return text if len(text) <= width else text[:width - 1] + "…"


def results_text(q, results):
    if not results:
        return f"برای «{q}» آهنگی پیدا نشد. اسم را دقیق‌تر بنویس یا لینک اسپاتیفای آهنگ را بفرست."
    lines = [f"نتیجه‌های «{q}» در اسپاتیفای. آهنگ درست را بزن:", ""]
    for i, r in enumerate(results, 1):
        lines.append(f"{i}. {r['title']} - {', '.join(r['artists']) or '?'}")
        extra = " · ".join(x for x in (r["album"], str(r["year"]) if r.get("year") else "") if x)
        if extra:
            lines.append("   " + extra)
    return "\n".join(lines)


def results_rows(results):
    rows = [[(label(r), f"ssp:{r['id']}")] for r in results]
    rows.append([("لغو", "ssn")])
    return rows


def confirm_text(r):
    lines = ["این آهنگ؟", "", f"عنوان: {r['title']}", f"خواننده: {', '.join(r['artists']) or '-'}"]
    if r.get("album"):
        lines.append(f"آلبوم: {r['album']}")
    if r.get("year"):
        lines.append(f"سال: {r['year']}")
    if r.get("duration_ms"):
        lines.append(f"مدت: {sp.duration_text(r['duration_ms'])}")
    lines += ["", "با «تأیید»، مشخصات و کاور ذخیره می‌شود و بعد فایل صوتی آهنگ را می‌فرستی."]
    return "\n".join(lines)


def confirm_rows(tid):
    return [[("تأیید", f"ssy:{tid}"), ("لغو", "ssn")]]


def track_by_id(tid):
    """One track by its id through the Web API (for the confirmation)."""
    tok = token()
    if not tok:
        return None
    status, body = HTTP(f"https://api.spotify.com/v1/tracks/{tid}", None, {"Authorization": "Bearer " + tok})
    if status != 200:
        return None
    try:
        got = parse_results(json.dumps({"tracks": {"items": [json.loads(body)]}}))
    except ValueError:
        return None
    return got[0] if got else None
