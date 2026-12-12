"""Song details from a public Spotify link, without a Spotify account.

Three public sources are read and merged, each one optional, so a change on
one page does not stop the import:

  1. the track page open.spotify.com/track/<id>: meta tags (og:*, music:*)
     and the page's embedded JSON (script#initialState, base64);
  2. the embed page open.spotify.com/embed/track/<id>: its __NEXT_DATA__ JSON;
  3. the oEmbed endpoint open.spotify.com/oembed (title and cover only).

The embed page also carries an anonymous session value; it is never kept,
logged or stored. ISRC is not on any public Spotify page; when asked, it is
taken from Deezer's public API, only for the exact same recording (same
title, a shared artist, same album and duration within 2 seconds).

Audio is never downloaded from Spotify. Only the cover picture is fetched.
"""
import base64
import html
import json
import re
import urllib.error
import urllib.parse
import urllib.request

UA = "NavaMusic/1.0 (+https://github.com/hadidevelop/nava-music)"
TIMEOUT = 12
ID = r"([A-Za-z0-9]{22})"
LINK_RE = re.compile(r"(?:https?://)?open\.spotify\.com/(?:intl-[A-Za-z-]+/)?(?:embed/)?(track|album)/" + ID)
URI_RE = re.compile(r"spotify:(track|album):" + ID)
SHORT_RE = re.compile(r"(?:https?://)?(?:spotify\.link|spotify\.app\.link)/[A-Za-z0-9_-]+")
IMAGE_RE = re.compile(r"/image/ab67616d[0-9a-f]{8}([0-9a-f]{24})")
FULL_IMAGE = "https://i.scdn.co/image/ab67616d000082c1"   # the largest size Spotify keeps (often 2000 px)
LARGE_IMAGE = "https://i.scdn.co/image/ab67616d0000b273"  # 640 px

# Field names in the order they are shown, with their Persian labels.
FIELDS = {
    "title": "عنوان", "artists": "خواننده‌ها", "album": "آلبوم", "release_date": "تاریخ انتشار",
    "track_number": "شمارهٔ آهنگ در آلبوم", "duration_ms": "مدت", "explicit": "بزرگسال",
    "isrc": "ISRC", "cover_url": "کاور",
}


def _http(url, headers=None):
    """(status, final url, body bytes); status 0 when the request failed."""
    h = {"User-Agent": UA, "Accept-Language": "en"}
    h.update(headers or {})
    req = urllib.request.Request(url, headers=h)
    try:
        with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
            return r.status, r.geturl(), r.read(4 * 1024 * 1024)
    except urllib.error.HTTPError as e:
        return e.code, url, b""
    except Exception as e:
        print(f"spotify fetch {urllib.parse.urlsplit(url).netloc}: {type(e).__name__}")
        return 0, url, b""


HTTP = _http  # replaced in tests


def find_link(text):
    """("track"|"album", id), ("short", url) or None for the first Spotify
    link in the text."""
    text = text or ""
    for rx in (LINK_RE, URI_RE):
        m = rx.search(text)
        if m:
            return m.group(1), m.group(2)
    m = SHORT_RE.search(text)
    if m:
        url = m.group(0)
        return "short", url if url.startswith("http") else "https://" + url
    return None


def resolve(link):
    """A link from find_link as ("track"|"album", id), following a short
    link to the open.spotify.com page it points at. None when unknown."""
    if not link:
        return None
    kind, val = link
    if kind != "short":
        return kind, val
    status, final, body = HTTP(val)
    found = find_link(final) if final else None
    if found and found[0] != "short":
        return found
    found = find_link(body.decode("utf-8", "replace")) if body else None
    if found and found[0] != "short":
        return found
    return None


def track_url(tid):
    return f"https://open.spotify.com/track/{tid}"


def full_cover(url):
    """The largest picture for a Spotify album image url (any size)."""
    m = IMAGE_RE.search(url or "")
    return FULL_IMAGE + m.group(1) if m else (url or None)


def _meta(page):
    out = {}
    for m in re.finditer(r'<meta\s+(?:name|property)="([^"]+)"\s+content="([^"]*)"', page):
        out.setdefault(m.group(1), []).append(html.unescape(m.group(2)))
    return out


def _script(page, sid):
    m = re.search(r'<script[^>]*id="' + re.escape(sid) + r'"[^>]*>(.*?)</script>', page, re.S)
    return m.group(1).strip() if m else None


def _date(d):
    if not isinstance(d, dict) or not d.get("year"):
        return None
    y, mo, da = d.get("year"), d.get("month"), d.get("day")
    if mo and da:
        return f"{int(y):04d}-{int(mo):02d}-{int(da):02d}"
    return f"{int(y):04d}"


def _explicit(rating):
    if not isinstance(rating, dict):
        return False if rating is None else None
    return "EXPLICIT" in (rating.get("labels") or [])


def _best_image(sources):
    best = None
    for s in sources or []:
        if isinstance(s, dict) and s.get("url"):
            if best is None or (s.get("width") or s.get("maxWidth") or 0) > (best.get("width") or best.get("maxWidth") or 0):
                best = s
    return best["url"] if best else None


def parse_track_page(page):
    """Fields from the public track page (meta tags and embedded JSON)."""
    out = {}
    meta = _meta(page)
    st = _script(page, "initialState")
    if st:
        try:
            data = json.loads(base64.b64decode(st))
        except Exception:
            try:
                data = json.loads(st)
            except Exception:
                data = None
        items = ((data or {}).get("entities") or {}).get("items") or {}
        e = next((v for k, v in items.items() if k.startswith("spotify:track:")), None)
        if isinstance(e, dict):
            names = [a.get("profile", {}).get("name") for a in (e.get("firstArtist") or {}).get("items", [])]
            names += [a.get("profile", {}).get("name") for a in (e.get("otherArtists") or {}).get("items", [])]
            al = e.get("albumOfTrack") or {}
            dur = (e.get("duration") or {}).get("totalMilliseconds")
            out.update({k: v for k, v in {
                "title": e.get("name"),
                "artists": [n for n in names if n] or None,
                "album": al.get("name"),
                "release_date": _date(al.get("date")),
                "track_number": e.get("trackNumber"),
                "duration_ms": int(dur) if dur else None,
                "explicit": _explicit(e.get("contentRatingV2")),
                "cover_url": _best_image((al.get("coverArt") or {}).get("sources")),
            }.items() if v not in (None, "", [])})
    title = (meta.get("og:title") or [None])[0]
    if title and "title" not in out:
        out["title"] = title
    musicians = meta.get("music:musician_description")
    if musicians and "artists" not in out:
        names = []
        for m in musicians:
            names += [x.strip() for x in m.split(",") if x.strip()]
        out["artists"] = names
    desc = (meta.get("og:description") or [""])[0].split(" · ")
    if len(desc) >= 4 and desc[-2].strip().lower() == "song" and "album" not in out:
        out["album"] = " · ".join(desc[1:-2]).strip()
    if "release_date" not in out and meta.get("music:release_date"):
        out["release_date"] = meta["music:release_date"][0]
    if "duration_ms" not in out and meta.get("music:duration"):
        try:
            out["duration_ms"] = int(meta["music:duration"][0]) * 1000
        except ValueError:
            pass
    if "track_number" not in out and meta.get("music:album:track"):
        try:
            out["track_number"] = int(meta["music:album:track"][0])
        except ValueError:
            pass
    if "cover_url" not in out and meta.get("og:image"):
        out["cover_url"] = meta["og:image"][0]
    album_link = (meta.get("music:album") or [None])[0]
    if album_link:
        out["album_url"] = album_link
    return out


def parse_embed(page):
    """Fields from the embed page's __NEXT_DATA__. The session part of that
    JSON is dropped without being read."""
    st = _script(page, "__NEXT_DATA__")
    if not st:
        return {}
    try:
        data = json.loads(st)
        state = data["props"]["pageProps"]["state"]
        e = state["data"]["entity"]
    except Exception:
        return {}
    state.pop("settings", None)
    out = {}
    rd = ((e.get("releaseDate") or {}).get("isoString") or "")[:10]
    names = [a.get("name") for a in e.get("artists") or [] if a.get("name")]
    explicit = e.get("isExplicit")
    if explicit is None and isinstance(e.get("contentRatings"), dict):
        explicit = "EXPLICIT" in (e["contentRatings"].get("labels") or [])
    for k, v in {
        "title": e.get("name") or e.get("title"),
        "artists": names or None,
        "release_date": rd if re.fullmatch(r"\d{4}-\d{2}-\d{2}", rd) else None,
        "duration_ms": int(e["duration"]) if isinstance(e.get("duration"), (int, float)) else None,
        "explicit": bool(explicit) if explicit is not None else None,
        "cover_url": _best_image((e.get("visualIdentity") or {}).get("image")),
    }.items():
        if v not in (None, "", []):
            out[k] = v
    return out


def parse_oembed(body):
    try:
        d = json.loads(body)
    except Exception:
        return {}
    out = {}
    if d.get("title"):
        out["title"] = d["title"]
    if d.get("thumbnail_url"):
        out["cover_url"] = d["thumbnail_url"]
    return out


def _text(body):
    return body.decode("utf-8", "replace") if body else ""


def track(tid, want_isrc=True):
    """Details of a Spotify track. Returns a dict with the fields found (see
    FIELDS), "sources" (which public pages answered), "failed" (which did
    not) and "missing" (fields no source had)."""
    info = {"id": tid, "spotify_url": track_url(tid)}
    parts, sources, failed = [], [], []
    status, _, body = HTTP(track_url(tid))
    got = parse_track_page(_text(body)) if status == 200 else {}
    (sources if got else failed).append("صفحهٔ آهنگ")
    parts.append(got)
    status, _, body = HTTP(f"https://open.spotify.com/embed/track/{tid}")
    got = parse_embed(_text(body)) if status == 200 else {}
    (sources if got else failed).append("صفحهٔ embed")
    parts.append(got)
    if not all(k in info or any(k in p for p in parts) for k in ("title", "cover_url")):
        q = urllib.parse.quote(track_url(tid), safe="")
        status, _, body = HTTP(f"https://open.spotify.com/oembed?url={q}")
        got = parse_oembed(_text(body)) if status == 200 else {}
        (sources if got else failed).append("oEmbed")
        parts.append(got)
    for p in parts:
        for k, v in p.items():
            info.setdefault(k, v)
    if info.get("release_date"):
        info["year"] = int(info["release_date"][:4])
    if info.get("cover_url"):
        info["cover_full_url"] = full_cover(info["cover_url"])
    if want_isrc and info.get("title") and info.get("artists"):
        isrc = deezer_isrc(info)
        if isrc:
            info["isrc"] = isrc
            sources.append("Deezer (ISRC)")
    info["sources"], info["failed"] = sources, failed
    info["missing"] = [k for k in FIELDS if info.get(k) in (None, "", [])]
    return info


def album(aid):
    """A Spotify album: name, artists, release date, cover and its tracks
    (title, artists, track number, duration, explicit)."""
    status, _, body = HTTP(f"https://open.spotify.com/album/{aid}")
    page = _text(body) if status == 200 else ""
    out = {"id": aid, "spotify_url": f"https://open.spotify.com/album/{aid}", "tracks": []}
    st = _script(page, "initialState")
    data = None
    if st:
        try:
            data = json.loads(base64.b64decode(st))
        except Exception:
            data = None
    items = ((data or {}).get("entities") or {}).get("items") or {}
    a = next((v for k, v in items.items() if k.startswith("spotify:album:")), None)
    meta = _meta(page)
    if isinstance(a, dict):
        out["album"] = a.get("name")
        out["artists"] = [x.get("profile", {}).get("name") for x in (a.get("artists") or {}).get("items", []) if x.get("profile", {}).get("name")]
        out["release_date"] = _date(a.get("date"))
        out["cover_url"] = _best_image((a.get("coverArt") or {}).get("sources"))
        for it in (a.get("tracksV2") or {}).get("items", []):
            t = it.get("track") or {}
            if not t.get("id"):
                continue
            dur = (t.get("duration") or {}).get("totalMilliseconds")
            out["tracks"].append({
                "id": t["id"], "title": t.get("name"),
                "artists": [x.get("profile", {}).get("name") for x in (t.get("artists") or {}).get("items", []) if x.get("profile", {}).get("name")],
                "track_number": t.get("trackNumber"), "duration_ms": int(dur) if dur else None,
                "explicit": _explicit(t.get("contentRatingV2")),
            })
    if not out.get("album") and meta.get("og:title"):
        m = re.match(r"(?:Listen to )?(.+?) - Album by (.+?) \| Spotify$", meta["og:title"][0])
        if m:
            out["album"], out["artists"] = m.group(1), [m.group(2)]
    if not out.get("release_date") and meta.get("music:release_date"):
        out["release_date"] = meta["music:release_date"][0]
    if not out.get("cover_url") and meta.get("og:image"):
        out["cover_url"] = meta["og:image"][0]
    if not out["tracks"]:
        for i, u in enumerate(meta.get("music:song", [])):
            m = LINK_RE.search(u)
            if m:
                out["tracks"].append({"id": m.group(2), "track_number": i + 1})
    if out.get("release_date"):
        out["year"] = int(out["release_date"][:4])
    if out.get("cover_url"):
        out["cover_full_url"] = full_cover(out["cover_url"])
    return out


def deezer_isrc(info):
    """ISRC of the exact same recording on Deezer, or None."""
    import lyrics as ly
    title, artists = info.get("title", ""), info.get("artists") or []
    q = urllib.parse.quote(f'artist:"{artists[0]}" track:"{ly.base_title(title)}"')
    status, _, body = HTTP(f"https://api.deezer.com/search?limit=10&q={q}")
    if status != 200:
        return None
    try:
        rows = json.loads(body).get("data") or []
    except Exception:
        return None
    for r in rows:
        cand = {"trackName": r.get("title", ""), "artistName": (r.get("artist") or {}).get("name", ""),
                "albumName": (r.get("album") or {}).get("title", ""), "duration": r.get("duration")}
        if not ly.same_song(info, cand, need_album=True):
            continue
        status, _, body = HTTP(f"https://api.deezer.com/track/{int(r['id'])}")
        try:
            isrc = json.loads(body).get("isrc") if status == 200 else None
        except Exception:
            isrc = None
        if isrc and re.fullmatch(r"[A-Z]{2}[A-Z0-9]{3}\d{7}", isrc):
            return isrc
    return None


def download_cover(info, dest):
    """Saves the largest cover to dest; returns dest or None."""
    for url in (info.get("cover_full_url"), info.get("cover_url")):
        if not url:
            continue
        status, _, body = HTTP(url)
        if status == 200 and len(body) > 2000 and body[:3] == b"\xff\xd8\xff":
            with open(dest, "wb") as f:
                f.write(body)
            return dest
    return None


def artist_text(artists):
    """All artists as one catalog artist string: "A", "A & B", "A, B & C"."""
    a = [x for x in artists or [] if x]
    if len(a) <= 1:
        return a[0] if a else ""
    return ", ".join(a[:-1]) + " & " + a[-1]


def duration_text(ms):
    if not ms:
        return "-"
    s = int(round(ms / 1000))
    return f"{s // 60}:{s % 60:02d}"
