"""Git for the bot: one change is one or more commits on main that carry the
trailer "Nava-Change: <id>", so the last change can be undone as a whole."""
import json
import os
import secrets
import subprocess
import time

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
SERIAL_FILES = ("catalog/catalog.json", "catalog/app-config.json")


class GitError(RuntimeError):
    pass


def _scrub(s):
    for k in ("TELEGRAM_BOT_TOKEN", "GITHUB_TOKEN"):
        v = os.environ.get(k)
        if v:
            s = s.replace(v, "***")
    return s


def git(*args, check=True, root=None):
    r = subprocess.run(["git", "-c", "user.name=Nava Music", "-c", "user.email=dev@navamusic.local", *args],
                       cwd=root or ROOT, capture_output=True, text=True)
    if check and r.returncode != 0:
        raise GitError(_scrub(f"git {args[0]}: {(r.stderr or r.stdout).strip()[-400:]}"))
    return r


def new_change_id():
    return time.strftime("%y%m%d%H%M%S") + secrets.token_hex(2)


def head():
    return git("rev-parse", "HEAD").stdout.strip()


def reset_to_main():
    git("rebase", "--abort", check=False)
    git("fetch", "--quiet", "origin", "main", check=False)
    git("reset", "--hard", "origin/main", check=False)
    git("clean", "-fdq", "catalog", "bot", check=False)


def commit(paths, message, change, push=True):
    """Commits paths with the change trailer and pushes to main. Returns the
    commit sha, or None when nothing changed. With change None the commit
    has no trailer, so /undo passes over it (bot state such as drafts)."""
    git("add", "-A", "--", *paths)
    if git("diff", "--cached", "--quiet", check=False).returncode == 0:
        return None
    if change:
        git("commit", "-q", "-m", message, "-m", f"Nava-Change: {change}")
    else:
        git("commit", "-q", "-m", message)
    if push:
        push_main()
    return head()


def push_main():
    last = None
    for attempt in range(4):
        try:
            git("pull", "-q", "--rebase", "--autostash", "origin", "main")
            git("push", "-q", "origin", "HEAD:main")
            return
        except GitError as e:
            last = e
            git("rebase", "--abort", check=False)
            time.sleep(3 + attempt * 3)
    reset_to_main()
    raise last


def _log(n=200):
    """[(sha, subject, trailers dict, parent)] newest first on HEAD."""
    out = []
    r = git("log", f"-{n}", "--format=%H%x1f%P%x1f%s%x1f%(trailers:only,unfold)%x1e", check=False)
    for rec in r.stdout.split("\x1e"):
        rec = rec.strip("\n")
        if not rec:
            continue
        parts = rec.split("\x1f")
        if len(parts) < 4:
            continue
        sha, parents, subj, trailers = parts
        tr = {}
        for line in trailers.splitlines():
            if ":" in line:
                k, v = line.split(":", 1)
                tr.setdefault(k.strip(), []).append(v.strip())
        out.append((sha, subj, tr, parents.split()[0] if parents else ""))
    return out


def last_change():
    """(change id, [commits newest first], subject of its first commit) of the
    newest change not yet undone, or None."""
    log = _log()
    if len(log) >= 190:
        git("fetch", "-q", "--deepen=300", "origin", "main", check=False)
        log = _log(400)
    undone = {v for _, _, tr, _ in log for v in tr.get("Nava-Undone", [])}
    target = None
    for sha, subj, tr, _ in log:
        for cid in tr.get("Nava-Change", []):
            if cid not in undone:
                target = cid
                break
        if target:
            break
    if not target:
        return None
    commits = [(sha, subj, parent) for sha, subj, tr, parent in log if target in tr.get("Nava-Change", [])]
    return target, commits, commits[-1][1]


def _strip(data):
    try:
        d = json.loads(data)
    except Exception:
        return data
    if isinstance(d, dict):
        d.pop("serial", None)
        d.pop("updated", None)
        if isinstance(d.get("items"), list):
            for i in d["items"]:
                if isinstance(i, dict):
                    i.pop("rev", None)
    return json.dumps(d, sort_keys=True)


def _show(ref, path):
    """The file at ref as text (bytes for a binary file such as a cover), or None."""
    r = subprocess.run(["git", "show", f"{ref}:{path}"], cwd=ROOT, capture_output=True)
    if r.returncode != 0:
        return None
    try:
        return r.stdout.decode("utf-8")
    except UnicodeDecodeError:
        return r.stdout


def plan_undo():
    """(change id, subject, files, base) when the last change can be undone
    cleanly: every file it touched is still as the change left it (serial
    and pins aside). Raises ValueError with the reason otherwise."""
    lc = last_change()
    if not lc:
        raise ValueError("هیچ تغییری برای بازگردانی نیست.")
    cid, commits, subject = lc
    newest, oldest = commits[0][0], commits[-1]
    base = oldest[2]
    if not base:
        raise ValueError("ابتدای تاریخچه است.")
    files = set()
    for sha, _, _ in commits:
        r = git("diff", "--name-only", f"{sha}^", sha, check=False)
        files.update(x for x in r.stdout.split("\n") if x)
    for f in sorted(files):
        a, b = _show(newest, f), _show("HEAD", f)
        if f.endswith(".json") and isinstance(a, str) and isinstance(b, str):
            same = (a is None and b is None) or (a is not None and b is not None and _strip(a) == _strip(b))
        else:
            same = a == b
        if not same:
            raise ValueError(f"بعد از این تغییر، {f} دوباره عوض شده؛ بازگردانی خودکار ممکن نیست.")
    return cid, subject, sorted(files), base


def apply_undo(cid, subject, files, base):
    """Puts the files back as they were before the change, with higher serials."""
    serials = {}
    for f in SERIAL_FILES:
        try:
            with open(os.path.join(ROOT, f), encoding="utf-8") as h:
                serials[f] = int(json.load(h).get("serial", 0))
        except Exception:
            pass
    for f in files:
        if _show(base, f) is None:
            git("rm", "-q", "--ignore-unmatch", "--", f)
        else:
            git("checkout", base, "--", f)
    for f, s in serials.items():
        p = os.path.join(ROOT, f)
        if os.path.exists(p):
            with open(p, encoding="utf-8") as h:
                d = json.load(h)
            d["serial"] = max(s, int(d.get("serial", 0))) + 1
            with open(p, "w", encoding="utf-8") as h:
                json.dump(d, h, ensure_ascii=False, indent=2)
                h.write("\n")
    # Files the change added are already removed from the index by git rm.
    git("add", "-A", "--", *[f for f in [*files, *SERIAL_FILES] if os.path.exists(os.path.join(ROOT, f))])
    git("commit", "-q", "-m", f"admin: undo \"{subject}\"", "-m", f"Nava-Undone: {cid}")
    push_main()
    return head()
