"""Shared helpers for the catalog tools (no third-party packages needed
except `mutagen` for reading audio tags)."""
import json, os, re, sys, unicodedata, urllib.request, urllib.parse, mimetypes

REPO = os.environ.get("NAVA_REPO", "hadidevelop/nava-music")
ROOT = os.environ.get("NAVA_ROOT") or os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
CATALOG = os.path.join(ROOT, "catalog", "catalog.json")
COVERS = os.path.join(ROOT, "catalog", "covers-index.json")
JSD = f"https://cdn.jsdelivr.net/gh/{REPO}@main/"

_MAP = {"ي": "ی", "ى": "ی", "ئ": "ی", "ك": "ک", "ة": "ه", "ۀ": "ه", "أ": "ا", "إ": "ا", "آ": "ا", "ٱ": "ا", "ؤ": "و"}
_MAP.update({c: str(i) for i, c in enumerate("۰۱۲۳۴۵۶۷۸۹")})
_MAP.update({c: str(i) for i, c in enumerate("٠١٢٣٤٥٦٧٨٩")})


def norm(s: str) -> str:
    """Same folding as the app (TextNorm.searchKey)."""
    out = []
    for c in unicodedata.normalize("NFD", s or ""):
        if unicodedata.category(c) == "Mn" or c == "\u0640":
            continue
        if c in "\u200c\u200d\u200e\u200f":
            out.append(" ")
            continue
        out.append(_MAP.get(c, c.lower()))
    return re.sub(r"[^\w]+|_", " ", "".join(out)).strip()


def key(artist: str, title: str) -> str:
    return norm(artist) + "|" + norm(title)


def slug(s: str) -> str:
    s = re.sub(r"[^A-Za-z0-9]+", "-", unicodedata.normalize("NFKD", s)).strip("-").lower()
    return s or "x"


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def save(path, data):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")


def token():
    t = os.environ.get("GITHUB_TOKEN")
    if not t:
        sys.exit("GITHUB_TOKEN is not set (a token with contents:write on the repo).")
    return t


def api(method, url, body=None, headers=None, raw=None):
    h = {"Authorization": f"Bearer {token()}", "Accept": "application/vnd.github+json", "User-Agent": "nava-catalog"}
    h.update(headers or {})
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(url, data=data, method=method, headers=h)
    with urllib.request.urlopen(req) as r:
        txt = r.read()
        return json.loads(txt) if txt else None


def catalog_release():
    """The release tagged "catalog" that holds the media files (made if missing)."""
    try:
        return api("GET", f"https://api.github.com/repos/{REPO}/releases/tags/catalog")
    except urllib.error.HTTPError as e:
        if e.code != 404:
            raise
    return api("POST", f"https://api.github.com/repos/{REPO}/releases", {
        "tag_name": "catalog", "name": "catalog", "prerelease": False,
        "body": "Media files (audio and covers) for the Nava songs catalog. Not an app release.",
    })


def upload_asset(path, name):
    rel = catalog_release()
    for a in rel.get("assets", []):
        if a["name"] == name:
            api("DELETE", a["url"])
    ctype = mimetypes.guess_type(name)[0] or "application/octet-stream"
    up = rel["upload_url"].split("{")[0] + "?name=" + urllib.parse.quote(name)
    with open(path, "rb") as f:
        a = api("POST", up, raw=f.read(), headers={"Content-Type": ctype})
    return a["browser_download_url"]
