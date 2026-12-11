"""GitHub and mirror lookups for the bot's ops commands. Only public stats
are read (jsDelivr hit counts, release download counts); the app sends
nothing anywhere. The token comes from the environment and is never
printed or put in a message."""
import datetime
import json
import os
import re
import time
import urllib.error
import urllib.parse
import urllib.request

REPO = os.environ.get("NAVA_REPO", "hadidevelop/nava-music")
API = "https://api.github.com"
JSD_HOSTS = ["cdn", "fastly", "gcore", "testingcf", "quantil"]


def _token():
    return os.environ.get("GITHUB_TOKEN", "")


def scrub(text):
    t = _token()
    s = str(text)
    for secret in (t, os.environ.get("TELEGRAM_BOT_TOKEN", "")):
        if secret:
            s = s.replace(secret, "***")
    return s


def api(method, path, body=None, accept="application/vnd.github+json", raw=False, tries=3):
    url = path if path.startswith("http") else API + path
    data = json.dumps(body).encode() if body is not None else None
    last = None
    for i in range(tries):
        req = urllib.request.Request(url, data=data, method=method, headers={
            "Authorization": f"Bearer {_token()}", "Accept": accept, "User-Agent": "nava-bot",
            "X-GitHub-Api-Version": "2022-11-28",
        })
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                txt = r.read()
                if raw:
                    return txt
                return json.loads(txt) if txt else None
        except urllib.error.HTTPError as e:
            if e.code < 500 and e.code != 429:
                try:
                    msg = json.loads(e.read()).get("message", "")
                except Exception:
                    msg = ""
                raise RuntimeError(scrub(f"GitHub {e.code}: {msg}")) from None
            last = e
        except Exception as e:
            last = e
        time.sleep(2 + 3 * i)
    raise RuntimeError(scrub(f"GitHub: {last}"))


def get_public(url, timeout=12):
    req = urllib.request.Request(url, headers={"User-Agent": "nava-bot"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()


def mirror_bases(ref="main"):
    out = []
    local = os.environ.get("NAVA_MIRROR_BASE", "").strip()
    if local.startswith("https://"):
        out.append(("local", local if local.endswith("/") else local + "/"))
    out += [(h, f"https://{h}.jsdelivr.net/gh/{REPO}@{ref}/") for h in JSD_HOSTS]
    out += [("raw", f"https://raw.githubusercontent.com/{REPO}/{ref}/"), ("github", f"https://github.com/{REPO}/raw/{ref}/")]
    return out


def mirror_serials(path="catalog/catalog.json"):
    """[(mirror, serial or None, error)] for every mirror, read in parallel."""
    import concurrent.futures as cf

    def one(name_base):
        name, base = name_base
        try:
            d = json.loads(get_public(base + path + f"?t={int(time.time())}" if name in ("raw", "github") else base + path))
            return name, int(d.get("serial", 0)), ""
        except Exception as e:
            return name, None, type(e).__name__
    with cf.ThreadPoolExecutor(8) as ex:
        return list(ex.map(one, mirror_bases()))


def purge(paths):
    for p in paths:
        try:
            get_public(f"https://purge.jsdelivr.net/gh/{REPO}@main/{p}", 15)
        except Exception as e:
            print(f"purge {p}: {type(e).__name__}")


def runs(workflow, branch=None, per_page=5, head_sha=None):
    q = {"per_page": per_page}
    if branch:
        q["branch"] = branch
    if head_sha:
        q["head_sha"] = head_sha
    try:
        r = api("GET", f"/repos/{REPO}/actions/workflows/{workflow}/runs?" + urllib.parse.urlencode(q))
    except RuntimeError as e:
        if "404" in str(e):
            return []
        raise
    return r.get("workflow_runs", [])


def ci_green(sha):
    """True when ci.yml finished green on exactly this commit."""
    return any(r.get("head_sha") == sha and r.get("conclusion") == "success" for r in runs("ci.yml", head_sha=sha, per_page=20))


def dispatch(workflow, ref="main", inputs=None):
    api("POST", f"/repos/{REPO}/actions/workflows/{workflow}/dispatches", {"ref": ref, "inputs": inputs or {}})


def releases(per_page=20):
    return api("GET", f"/repos/{REPO}/releases?per_page={per_page}") or []


def latest_release():
    try:
        return api("GET", f"/repos/{REPO}/releases/latest")
    except RuntimeError:
        return None


def release_downloads():
    """[(release tag, asset name, downloads)] for app releases."""
    out = []
    for r in releases(30):
        if r.get("tag_name") == "catalog":
            continue
        for a in r.get("assets", []):
            out.append((r.get("tag_name"), a.get("name"), int(a.get("download_count", 0))))
    return out


def catalog_asset_downloads():
    """{asset name: downloads} of the "catalog" release (songs hosted there)."""
    try:
        r = api("GET", f"/repos/{REPO}/releases/tags/catalog")
    except RuntimeError:
        return {}
    return {a["name"]: int(a.get("download_count", 0)) for a in r.get("assets", [])}


def jsdelivr_file_hits(period="month", max_versions=30):
    """{repo path: hits} summed over the versions (commits and main) jsDelivr served."""
    base = f"https://data.jsdelivr.com/v1/stats/packages/gh/{REPO}"
    hits = {}
    try:
        versions = json.loads(get_public(f"{base}/versions?period={period}&limit={max_versions}", 20))
    except Exception as e:
        print(f"jsdelivr versions: {type(e).__name__}")
        versions = []
    names = [v.get("version") for v in versions if isinstance(v, dict) and v.get("version")] or ["main"]
    for v in names[:max_versions]:
        try:
            files = json.loads(get_public(f"{base}@{urllib.parse.quote(v)}/files?period={period}", 20))
        except Exception:
            continue
        for f in files if isinstance(files, list) else []:
            n = str(f.get("name", "")).lstrip("/")
            hits[n] = hits.get(n, 0) + int((f.get("hits") or {}).get("total", 0))
    return hits


def top_songs(cat, hits, asset_dl, n=10):
    """[(song, count)] by audio file hits (jsDelivr) plus release downloads."""
    rows = []
    for s in cat.get("items", []):
        u = str(s.get("audioUrl", ""))
        c = 0
        if u.startswith("media/"):
            c = hits.get("catalog/" + u, 0)
        elif "/releases/download/" in u:
            c = asset_dl.get(urllib.parse.unquote(u.rsplit("/", 1)[-1]), 0)
        rows.append((s, c))
    rows.sort(key=lambda x: -x[1])
    return rows[:n]


def app_version_at(sha):
    """(versionName, versionCode) from app/build.gradle.kts at a commit."""
    txt = api("GET", f"/repos/{REPO}/contents/app/build.gradle.kts?ref={sha}", accept="application/vnd.github.raw", raw=True).decode()
    name = re.search(r'val appVersionName = "([^"]+)"', txt)
    code = re.search(r"val appVersionCode = (\d+)", txt)
    return (name.group(1) if name else None), (int(code.group(1)) if code else None)


def file_exists(path, ref):
    try:
        api("GET", f"/repos/{REPO}/contents/{urllib.parse.quote(path)}?ref={ref}")
        return True
    except RuntimeError:
        return False


def tag_exists(tag):
    try:
        api("GET", f"/repos/{REPO}/git/ref/tags/{urllib.parse.quote(tag)}")
        return True
    except RuntimeError:
        return False


def branch_sha(branch="main"):
    return api("GET", f"/repos/{REPO}/commits/{branch}")["sha"]


def create_tag(tag, sha):
    api("POST", f"/repos/{REPO}/git/refs", {"ref": f"refs/tags/{tag}", "sha": sha})


# ---- audit log: comments on one pinned issue ----

AUDIT_TITLE = "Bot audit log"


def audit_issue():
    r = api("GET", "/search/issues?q=" + urllib.parse.quote(f'repo:{REPO} is:issue in:title "{AUDIT_TITLE}"'))
    for it in r.get("items", []):
        if it.get("title") == AUDIT_TITLE:
            return it["number"], it.get("node_id")
    it = api("POST", f"/repos/{REPO}/issues", {"title": AUDIT_TITLE, "body": "Changes made from the Telegram bot, one comment each. Kept by the bot; do not close."})
    try:
        api("POST", "/graphql", {"query": "mutation($id:ID!){pinIssue(input:{issueId:$id}){issue{number}}}", "variables": {"id": it["node_id"]}})
    except RuntimeError as e:
        print(f"pin audit issue: {e}")
    return it["number"], it.get("node_id")


_audit_no = None


def audit(line):
    """Adds one line to the audit issue. Best effort; never raises."""
    global _audit_no
    try:
        if _audit_no is None:
            _audit_no = audit_issue()[0]
        stamp = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
        api("POST", f"/repos/{REPO}/issues/{_audit_no}/comments", {"body": scrub(f"{stamp} {line}")})
    except Exception as e:
        print(scrub(f"audit: {e}"))
