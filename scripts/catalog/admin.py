"""The bot's admin panel: commands, inline keyboards and short dialogs.

Every dialog is stateless, because a listener lives about nine minutes: a
question is sent as a "force reply" message whose last line holds a
reference (#ref ...), and the owner's reply to it carries that message back.
Buttons carry short keys (catalogops.short) instead of long song ids.
Every change is validated, committed to main as one change (see repo.py),
written to the audit issue and can be undone with /undo.
"""
import datetime
import hashlib
import hmac
import os
import re
import tempfile
import time
import zipfile

import appconfig as ac
import catalogops as co
import ghops as gh
import navacat as nc
import repo
import lyrics as ly
import roles as rl
import spotify as sp
import spotimport as si
import tg

ROOT = repo.ROOT
STARTED = time.time()
PAGE = 8
SECRET = os.environ.get("TELEGRAM_BOT_TOKEN", "")
ALLOWED = set()

KIND_FA = {"banner": "بنر", "announcement": "اطلاعیه", "popup": "پنجرهٔ یک‌باره"}
LIST_FA = {"s": "قفسه", "p": "پلی‌لیست"}
LIST_KEY = {"s": "sections", "p": "playlists"}
SEC_KIND_FA = {"row": "ردیف کاور", "featured": "کارت بزرگ", "list": "فهرست شماره‌دار"}
MIRROR_FA = {"local": "آینهٔ ایران", "cdn": "jsDelivr cdn", "fastly": "jsDelivr fastly", "gcore": "jsDelivr gcore",
             "testingcf": "jsDelivr testingcf", "quantil": "jsDelivr quantil", "raw": "GitHub raw", "github": "GitHub"}
COVER_FA = {"index": "فهرست کاور نوا", "wordpress": "سایت‌های موسیقی ایرانی", "wsrv": "پراکسی تصویر",
            "itunes": "iTunes", "deezer": "Deezer", "musicbrainz": "MusicBrainz", "spotify": "Spotify"}

# Callback heads only an owner may press (exact match on the part before ":").
OWNER_HEADS = {"ac", "up", "upl", "upf", "upx", "upn", "mt", "mt1", "mt0", "ks", "ks1", "ksy", "ks0", "fl", "flt",
               "df", "dfs", "dfx", "mr", "mrm", "mrt", "cv", "cvt", "ci", "ciy", "rl", "rl1", "rl2", "bk", "un", "uny",
               "ro", "rox", "sd", "sdy"}
OWNER_COMMANDS = {"config", "ci", "release", "backup", "undo", "roles", "addeditor", "addowner", "removerole", "flag"}

COMMANDS = [
    ("admin", "پنل مدیریت"),
    ("songs", "فهرست و جست‌وجوی آهنگ‌ها"),
    ("album", "گروه‌کردن آهنگ‌ها در یک آلبوم"),
    ("curate", "قفسه‌ها، پلی‌لیست‌ها و پیشنهاد روز"),
    ("messages", "بنر، اطلاعیه و پنجرهٔ یک‌باره"),
    ("config", "کنترل برنامه (به‌روزرسانی، تعمیر، قابلیت‌ها)"),
    ("status", "وضعیت آینه‌ها، CI، انتشار و ربات"),
    ("mirrors", "کدام آینه آخرین فهرست را دارد"),
    ("stats", "آمار بدون ردیابی"),
    ("ci", "اجرای CI"),
    ("release", "اطلاعات و انتشار نسخه"),
    ("backup", "پشتیبان فهرست به صورت zip"),
    ("undo", "بازگرداندن آخرین تغییر"),
    ("roles", "دسترسی‌ها"),
    ("whoami", "شناسه و نقش من"),
    ("help", "راهنما"),
]


class Ctx:
    def __init__(self, chat, user, role, msg_id=None, cb_msg=None, cb_id=None):
        self.chat, self.user, self.role = chat, user, role
        self.msg_id, self.cb_msg, self.cb_id = msg_id, cb_msg, cb_id

    def show(self, text, keyboard=None):
        """Edits the message the button was on, or sends a new one (which
        the next show then edits)."""
        if self.cb_msg:
            tg.edit(self.chat, self.cb_msg, text, keyboard)
        else:
            r = tg.send(self.chat, text, keyboard)
            if r:
                self.cb_msg = r.get("message_id")

    def say(self, text, keyboard=None):
        tg.send(self.chat, text, keyboard)

    def ask(self, text, ref, placeholder=None):
        tg.send(self.chat, f"{text}\n\n#ref {ref}", force_reply=True, placeholder=placeholder)


def who(ctx):
    return f"{ctx.role} {rl.key_of(ctx.user, SECRET)[:8] if SECRET else '?'}"


# ---- loading and saving with commits ----

def load_cat():
    return nc.load(nc.CATALOG)


def save_cat(cat):
    errs = co.validate(cat)
    if errs:
        raise ValueError("; ".join(errs[:3]))
    nc.save(nc.CATALOG, cat)


def commit_change(ctx, desc, paths=("catalog",), pins=None, artist_pins=None, change=None):
    """Commits and pushes. pins: song ids whose files were just added (their
    rev is moved to the new commit in a second commit of the same change)."""
    change = change or repo.new_change_id()
    try:
        sha = repo.commit(list(paths), f"admin: {desc}", change)
        if sha and (pins or artist_pins):
            cat = load_cat()
            for sid in pins or []:
                cat = co.pin_rev(cat, sid, sha)
            for name in artist_pins or []:
                for a in cat.get("artists", []):
                    if a.get("name") == name:
                        a["rev"] = sha
            save_cat(cat)
            repo.commit(["catalog"], f"admin: pin files of {desc}", change)
    except Exception as e:
        print(tg.clean(e))
        repo.reset_to_main()
        raise
    if sha:
        gh.purge(["catalog/catalog.json", "catalog/app-config.json", "catalog/covers-index.json"])
        gh.audit(f"[{who(ctx)}] {desc}")
    return sha


def sync():
    repo.git("pull", "-q", "--rebase", "--autostash", "origin", "main", check=False)


def apply_cat(ctx, desc, fn, pins=None):
    """Loads the catalog, applies fn, saves, commits. Returns the new catalog."""
    sync()
    try:
        cat = fn(load_cat())
        save_cat(cat)
        commit_change(ctx, desc, pins=pins)
    except Exception:
        repo.reset_to_main()
        raise
    return cat


def apply_cfg(ctx, desc, fn):
    sync()
    try:
        out = ac.save(fn(ac.load()))
        commit_change(ctx, desc)
    except Exception:
        repo.reset_to_main()
        raise
    return out


def safe(ctx, fn, *a):
    try:
        return fn(*a)
    except (ValueError, KeyError) as e:
        ctx.say("انجام نشد: " + (str(e) if isinstance(e, ValueError) else "پیدا نشد."))
    except Exception as e:
        print(tg.clean(e))
        ctx.say("انجام نشد: خطا در ذخیره در مخزن. چند دقیقهٔ دیگر دوباره امتحان کن.")
    return None


# ---- menus ----

def main_menu(ctx):
    rows = [
        [("آهنگ‌ها", "sl:0"), ("چیدمان خانه", "cu")],
        [("پیام‌ها در برنامه", "ms"), ("وضعیت", "st")],
        [("آینه‌ها", "mir"), ("آمار", "sts")],
    ]
    if ctx.role == "owner":
        rows += [[("کنترل برنامه", "ac"), ("انتشار و CI", "rl")],
                 [("پشتیبان", "bk"), ("بازگردانی آخرین تغییر", "un")],
                 [("دسترسی‌ها", "ro")]]
    ctx.show("پنل مدیریت نوا\nبرای افزودن آهنگ، فایل صوتی بفرست (تا ۲۰ مگابایت؛ چند فایل با هم هم می‌شود).",
             tg.kb(rows))


def help_text(role):
    lines = ["فرمان‌ها:"] + [f"/{c} - {d}" for c, d in COMMANDS if role == "owner" or c not in OWNER_COMMANDS]
    lines += ["", "افزودن آهنگ: فایل صوتی بفرست. در توضیح فایل می‌شود نوشت:",
              "عنوان: ...", "خواننده: ...", "آلبوم: ...", "سبک: ...", "سال: 2024",
              "زمان: 2026-12-20 18:30   (انتشار زمان‌بندی‌شده، به وقت تهران)",
              "بزرگسال: بله", "پنهان: بله",
              "چند فایل که با هم فرستاده شوند (آلبوم تلگرام) توضیح اولی را می‌گیرند.",
              "", "از اسپاتیفای:",
              "- لینک آهنگ را تنها بفرست، بعد فایل صوتی را؛ مشخصات، کاور و متن آهنگ از روی لینک پر می‌شود.",
              "- یا لینک را در توضیح همان فایل صوتی بنویس.",
              "- برای آهنگی که منتشر شده: لینک را در جواب پیام «منتشر شد» بفرست، یا در کارت آهنگ «از اسپاتیفای» را بزن.",
              "- لینک آلبوم: فایل‌های آن آلبوم را بفرست؛ هر فایل با نامش به آهنگ آلبوم وصل می‌شود.",
              "فقط مشخصات و کاور از اسپاتیفای گرفته می‌شود، نه خود آهنگ. پیش‌نویس‌ها ۲۴ ساعت می‌مانند."]
    return "\n".join(lines)


# ---- songs ----

def song_state(s, where):
    if where == "hiddenItems":
        return "پنهان"
    if where == "scheduled":
        return "زمان‌بندی‌شده برای " + str(s.get("publishAt", "")).replace("T", " ")
    return "در برنامه"


def song_list(ctx, page=0, query=None):
    cat = load_cat()
    songs = co.search(cat, query, nc.norm, limit=200) if query else co.all_songs(cat)[::-1]
    total = len(songs)
    chunk = songs[page * PAGE:(page + 1) * PAGE]
    rows = []
    for s in chunk:
        _, where = co.find(cat, s["id"])
        mark = {"hiddenItems": " (پنهان)", "scheduled": " (زمان‌بندی)"}.get(where, "")
        rows.append([(f"{s.get('title')} - {s.get('artist')}{mark}"[:60], f"s:{co.short(s['id'])}")])
    nav = []
    if page > 0 and not query:
        nav.append(("قبلی", f"sl:{page - 1}"))
    if (page + 1) * PAGE < total and not query:
        nav.append(("بعدی", f"sl:{page + 1}"))
    rows.append(nav)
    rows.append([("جست‌وجو", "sq"), ("گروه‌کردن آلبوم", "alq"), ("منو", "m")])
    head = f"نتیجهٔ «{query}»: {total} آهنگ" if query else f"آهنگ‌ها ({total})، تازه‌ترین اول"
    if not chunk:
        head += "\nچیزی پیدا نشد."
    ctx.show(head, tg.kb(rows))


def song_card(ctx, key, note=""):
    cat = load_cat()
    s, where = co.find(cat, key)
    if s is None:
        ctx.show("این آهنگ دیگر در فهرست نیست.", tg.kb([[("آهنگ‌ها", "sl:0")]]))
        return
    k = co.short(s["id"])
    lyr = "ندارد"
    if s.get("lyricsUrl"):
        lyr = "همگام (LRC)" if s.get("lyricsSynced") else "ساده"
    pinned = s["id"] in cat.get("pinned", [])
    featured = (cat.get("featured") or {}).get("songId") == s["id"]
    lines = [
        (note + "\n") if note else "",
        f"عنوان: {s.get('title', '')}", f"خواننده: {s.get('artist', '')}", f"آلبوم: {s.get('album') or '-'}",
        f"سبک: {s.get('genre') or '-'}", f"سال: {s.get('year') or '-'}", f"وضعیت: {song_state(s, where)}",
        f"کاور: {'دارد' if s.get('coverUrl') else 'ندارد'}", f"متن: {lyr}",
        f"محتوای بزرگسال: {'بله' if s.get('explicit') else 'نه'}",
        f"سنجاق در خانه: {'بله' if pinned else 'نه'}" + ("، پیشنهاد امروز" if featured else ""),
        f"شناسه: {s['id']}",
    ]
    rows = [
        [("عنوان", f"se:{k}:title"), ("خواننده", f"se:{k}:artist"), ("آلبوم", f"se:{k}:album")],
        [("سبک", f"se:{k}:genre"), ("سال", f"se:{k}:year")],
        [("کاور تازه", f"scr:{k}"), ("کاور آنلاین", f"sco:{k}"), ("حذف کاور", f"scx:{k}") if s.get("coverUrl") else None],
        [("متن آهنگ", f"sly:{k}"), ("حذف متن", f"slx:{k}") if s.get("lyricsUrl") else None],
        [("از اسپاتیفای", f"spq:{k}")],
        [("آشکار کردن" if where != "items" else "پنهان کردن", f"sh:{k}"), ("زمان انتشار", f"ss:{k}")],
        [("بزرگسال: " + ("برداشتن" if s.get("explicit") else "علامت"), f"sx:{k}"),
         ("برداشتن سنجاق" if pinned else "سنجاق در خانه", f"sp:{k}")],
        [("پیشنهاد امروز", f"sf:{k}"), ("افزودن به قفسه/پلی‌لیست", f"sm:{k}")],
        [("حذف آهنگ", f"sd:{k}") if ctx.role == "owner" else None, ("آهنگ‌ها", "sl:0")],
    ]
    ctx.show("\n".join(x for x in lines if x), tg.kb(rows))


def song_edit_reply(ctx, key, field, text):
    cat = load_cat()
    s, _ = co.find(cat, key)
    if s is None:
        return ctx.say("آهنگ پیدا نشد.")
    value = "" if text.strip() in ("-", "حذف") else text
    if safe(ctx, apply_cat, ctx, f"{co.EDITABLE[field]} of {s['id']}", lambda c: co.edit_field(c, s["id"], field, value)) is not None:
        ctx.cb_msg = None
        song_card(ctx, key, "ذخیره شد.")


def save_media(ctx, key, field, src_path, ext, desc):
    """Puts a new cover or lyrics file in catalog/media and points the song at it."""
    cat = load_cat()
    s, _ = co.find(cat, key)
    if s is None:
        return ctx.say("آهنگ پیدا نشد.")
    sid = s["id"]
    rel = co.media_name(sid, ext)
    old = s.get(field, "")
    dst = co.media_path(ROOT, rel)
    os.makedirs(os.path.dirname(dst), exist_ok=True)

    def fn(c):
        import shutil
        shutil.copyfile(src_path, dst)
        if str(old).startswith("media/") and old != rel:
            others = [x for x in co.all_songs(c) if x["id"] != sid and x.get(field) == old]
            if not others and os.path.exists(co.media_path(ROOT, old)):
                os.remove(co.media_path(ROOT, old))
        c = co.set_media(c, sid, field, rel)
        if field == "lyricsUrl":
            with open(dst, encoding="utf-8") as h:
                c = co.set_flag(c, sid, "lyricsSynced", co.lrc_kind(h.read()) == "synced")
        if field == "coverUrl":
            idx = nc.load(nc.COVERS)
            idx["covers"].pop(nc.key(s.get("artist", ""), s.get("title", "")), None)
            nc.save(nc.COVERS, idx)
        return c
    if safe(ctx, apply_cat, ctx, f"{desc} of {sid}", fn, [sid]) is not None:
        song_card(ctx, key, "ذخیره شد.")


def remove_media(ctx, key, field, desc):
    cat = load_cat()
    s, _ = co.find(cat, key)
    if s is None:
        return
    old = s.get(field, "")

    def fn(c):
        if str(old).startswith("media/") and os.path.exists(co.media_path(ROOT, old)):
            os.remove(co.media_path(ROOT, old))
        c = co.set_media(c, s["id"], field, None)
        if field == "lyricsUrl":
            c = co.set_flag(c, s["id"], "lyricsSynced", False)
        return c
    if safe(ctx, apply_cat, ctx, f"{desc} of {s['id']}", fn) is not None:
        song_card(ctx, key, "حذف شد.")


def online_cover(ctx, key):
    import telegram_bot as tb
    cat = load_cat()
    s, _ = co.find(cat, key)
    if s is None:
        return
    tmp = tempfile.mkdtemp()
    p = tb.online_cover(s.get("artist", ""), s.get("title", ""), os.path.join(tmp, "online.jpg"))
    if not p:
        return ctx.say("کاور مطمئنی برای همین آهنگ در اینترنت پیدا نشد.")
    save_media(ctx, key, "coverUrl", p, ".jpg", "online cover")


# ---- Spotify import into a song that is already published ----

def spotify_preview(ctx, key, text):
    cat = load_cat()
    s, _ = co.find(cat, key)
    if s is None:
        return ctx.say("این آهنگ دیگر در فهرست نیست.")
    ctx.say("در حال خواندن از اسپاتیفای…")
    kind, data, lyr = si.read(text)
    if kind is None:
        return ctx.say(data)
    if kind == "album":
        return ctx.say("این لینک یک آلبوم است. برای این آهنگ، لینک خود آهنگ را بفرست.")
    k = co.short(s["id"])
    if data.get("cover_url"):
        tg.send_photo(ctx.chat, data["cover_url"])
    ctx.cb_msg = None
    ctx.show(si.preview(data, lyr, f"برای «{s.get('title')} - {s.get('artist')}» از اسپاتیفای:") + "\n\nهمه اعمال شود؟",
             tg.kb([[("اعمال همه", f"spy:{k}:{data['id']}:{si.mask_hex(si.ALL)}")],
                    [("انتخاب بخش‌ها", f"spf:{k}:{data['id']}:{si.mask_hex(si.ALL)}")],
                    [("لغو", f"s:{k}")]]))


def spotify_choose(ctx, k, tid, mask):
    rows = []
    for i, (part, label) in enumerate(si.PARTS):
        on = bool(mask >> i & 1)
        rows.append([(("✓ " if on else "") + label, f"spf:{k}:{tid}:{si.mask_hex(mask ^ (1 << i))}")])
    rows.append([("اعمال انتخاب‌شده‌ها", f"spy:{k}:{tid}:{si.mask_hex(mask)}")])
    rows.append([("لغو", f"s:{k}")])
    ctx.show("کدام بخش‌ها از اسپاتیفای گرفته شود؟ (زدن هر کدام انتخاب یا برداشتنش است)", tg.kb(rows))


def spotify_apply(ctx, key, tid, mask):
    cat = load_cat()
    s, _ = co.find(cat, key)
    if s is None:
        return ctx.show("این آهنگ دیگر در فهرست نیست.")
    if not mask:
        return tg.answer(ctx.cb_id, "هیچ بخشی انتخاب نشده.")
    ctx.show("در حال گرفتن اطلاعات، کاور و متن…")
    info = sp.track(tid)
    if not info.get("title"):
        return ctx.show("اطلاعات این آهنگ از اسپاتیفای خوانده نشد. چند دقیقهٔ دیگر دوباره امتحان کن.", tg.kb([[("بازگشت", f"s:{key}")]]))
    sid = s["id"]
    tmp = tempfile.mkdtemp()
    cover = sp.download_cover(info, os.path.join(tmp, "cover.jpg")) if si.has(mask, "cover") else None
    lyr = ly.find(info) if si.has(mask, "lyrics") else None
    lyr_path = None
    if lyr and lyr.get("kind"):
        lyr_path = os.path.join(tmp, "l.lrc")
        with open(lyr_path, "w", encoding="utf-8") as h:
            h.write(lyr["text"])
    files = []

    def fn(c):
        import shutil
        cur, _ = co.find(c, sid)
        rels = {}
        for field, src, ext in (("coverUrl", cover, ".jpg"), ("lyricsUrl", lyr_path, ".lrc")):
            if not src:
                continue
            rel = co.media_name(sid, ext)
            dst = co.media_path(ROOT, rel)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            shutil.copyfile(src, dst)
            old = (cur or {}).get(field, "")
            if str(old).startswith("media/") and old != rel:
                others = [x for x in co.all_songs(c) if x["id"] != sid and x.get(field) == old]
                if not others and os.path.exists(co.media_path(ROOT, old)):
                    os.remove(co.media_path(ROOT, old))
            rels[field] = rel
            files.append(rel)
        if "coverUrl" in rels:
            idx = nc.load(nc.COVERS)
            idx["covers"].pop(nc.key((cur or {}).get("artist", ""), (cur or {}).get("title", "")), None)
            nc.save(nc.COVERS, idx)
        return si.apply_info(c, sid, info, mask, rels.get("coverUrl"), rels.get("lyricsUrl"), (lyr or {}).get("kind"))
    if safe(ctx, apply_cat, ctx, f"Spotify import {tid} into {sid}", fn, [sid]) is None:
        return None
    done = []
    if si.has(mask, "cover"):
        done.append("کاور: " + ("از اسپاتیفای" if cover else "گرفته نشد"))
    if si.has(mask, "lyrics"):
        done.append("متن آهنگ: " + si.lyrics_label(lyr))
    miss = [sp.FIELDS[k] for k in info.get("missing", []) if k in sp.FIELDS]
    if miss:
        done.append("خوانده نشد: " + "، ".join(miss))
    ctx.cb_msg = None
    song_card(ctx, key, "از اسپاتیفای ذخیره شد.\n" + "\n".join(done))


def song_lists(ctx, key):
    cat = load_cat()
    s, _ = co.find(cat, key)
    if s is None:
        return
    k = co.short(s["id"])
    rows = []
    for kind in ("s", "p"):
        for x in cat.get(LIST_KEY[kind], []):
            if x.get("id") in co.RESERVED_SECTIONS:
                continue
            on = s["id"] in x.get("items", [])
            rows.append([(("✓ " if on else "") + f"{LIST_FA[kind]}: {x.get('title')}"[:50], f"smt:{kind}:{co.short(x['id'])}:{k}")])
    rows.append([("قفسهٔ تازه", "ln:s"), ("پلی‌لیست تازه", "ln:p"), ("بازگشت", f"s:{k}")])
    ctx.show(f"«{s.get('title')}» در کدام قفسه یا پلی‌لیست باشد؟", tg.kb(rows))


def spotify_draft_cancel(ctx, did):
    sync()
    d = si.load_drafts()
    if did not in d["drafts"] or d["drafts"][did].get("user") != rl.key_of(ctx.user, SECRET):
        return ctx.show("این پیش‌نویس دیگر نیست.")
    d["drafts"].pop(did)
    si.save_drafts(d)
    try:
        si.commit_drafts("bot: Spotify draft cancelled")
    except Exception as e:
        print(tg.clean(e))
        repo.reset_to_main()
        return ctx.show("لغو ذخیره نشد. دوباره بزن.")
    ctx.show("پیش‌نویس لغو شد.")


# ---- album grouping (a checklist kept in the message itself) ----

def album_picker(ctx, name, checked=(), page=0):
    cat = load_cat()
    songs = cat.get("items", [])[::-1]
    chunk = songs[page * 10:(page + 1) * 10]
    rows = [[(("✓ " if co.short(s["id"]) in checked else "") + f"{s.get('title')} - {s.get('artist')}"[:55], f"alt:{co.short(s['id'])}:{page}")] for s in chunk]
    nav = []
    if page > 0:
        nav.append(("قبلی", f"alp:{page - 1}"))
    if (page + 1) * 10 < len(songs):
        nav.append(("بعدی", f"alp:{page + 1}"))
    rows += [nav, [("ثبت آلبوم", "ald"), ("لغو", "m")]]
    text = f"آلبوم: {name}\nآهنگ‌های این آلبوم را انتخاب کن و «ثبت آلبوم» را بزن.\nانتخاب‌شده: {' '.join(sorted(checked)) or '-'}"
    ctx.show(text, tg.kb(rows))


def album_state(text):
    m = re.search(r"آلبوم: (.+)", text or "")
    sel = re.search(r"انتخاب‌شده: (.*)", text or "")
    picked = set(x for x in (sel.group(1).split() if sel else []) if re.fullmatch(r"[0-9a-f]{10}", x))
    return (m.group(1).strip() if m else ""), picked


# ---- curation ----

def curation_menu(ctx):
    cat = load_cat()
    f = cat.get("featured") or {}
    fs, _ = co.find(cat, f.get("songId")) if f.get("songId") else (None, None)
    text = ("چیدمان خانه\n"
            f"پیشنهاد امروز: {fs.get('title') + ' - ' + fs.get('artist') if fs else '-'}\n"
            f"خوانندهٔ روز: {f.get('artist') or '-'}\n"
            f"سنجاق‌شده‌ها: {len(cat.get('pinned', []))}")
    ctx.show(text, tg.kb([
        [("قفسه‌ها", "lsl:s"), ("پلی‌لیست‌ها", "lsl:p")],
        [("خوانندهٔ روز", "fa"), ("برداشتن پیشنهاد روز", "fx")],
        [("ترتیب بخش‌های خانه", "ho"), ("صفحهٔ خواننده‌ها", "ar:0")],
        [("منو", "m")],
    ]))


def list_index(ctx, kind):
    cat = load_cat()
    rows = [[(f"{x.get('title')} ({len(x.get('items', []))})"[:50], f"l:{kind}:{co.short(x['id'])}")]
            for x in cat.get(LIST_KEY[kind], []) if x.get("id") not in co.RESERVED_SECTIONS]
    rows.append([(f"{LIST_FA[kind]} تازه", f"ln:{kind}"), ("بازگشت", "cu")])
    ctx.show(f"{'قفسه‌ها (به همین ترتیب در خانه)' if kind == 's' else 'پلی‌لیست‌ها'}", tg.kb(rows))


def list_card(ctx, kind, lk, note=""):
    cat = load_cat()
    x = co.find_list(cat, LIST_KEY[kind], lk)
    if x is None:
        return list_index(ctx, kind)
    songs = [co.find(cat, i)[0] for i in x.get("items", [])]
    lines = [note, f"{LIST_FA[kind]}: {x.get('title')}"]
    if kind == "s":
        lines.append(f"نوع: {SEC_KIND_FA.get(x.get('kind', 'row'), x.get('kind'))}")
        pls = [co.find_list(cat, 'playlists', p) for p in x.get("playlists", [])]
        if pls:
            lines.append("پلی‌لیست‌ها: " + "، ".join(p.get("title", "") for p in pls if p))
    else:
        lines.append(f"توضیح: {x.get('description') or '-'}")
    lines.append("آهنگ‌ها:")
    lines += [f"{i + 1}. {s.get('title')} - {s.get('artist')}" for i, s in enumerate(songs) if s] or ["-"]
    rows = [
        [("نام", f"le:{kind}:{lk}:title"), ("نوع", f"lk:{lk}") if kind == "s" else ("توضیح", f"le:{kind}:{lk}:description")],
        [("بالاتر", f"lm:{kind}:{lk}:u"), ("پایین‌تر", f"lm:{kind}:{lk}:d")],
        [("انتخاب آهنگ‌ها", f"li:{kind}:{lk}:0"), ("ترتیب آهنگ‌ها", f"lo:{kind}:{lk}")],
        [("پلی‌لیست‌های این قفسه", f"lpi:{lk}") if kind == "s" else None],
        [("حذف", f"ld:{kind}:{lk}"), ("بازگشت", f"lsl:{kind}")],
    ]
    ctx.show("\n".join(l for l in lines if l), tg.kb(rows))


def list_pick(ctx, kind, lk, page):
    cat = load_cat()
    x = co.find_list(cat, LIST_KEY[kind], lk)
    if x is None:
        return
    songs = cat.get("items", [])[::-1]
    chunk = songs[page * 10:(page + 1) * 10]
    rows = [[(("✓ " if s["id"] in x.get("items", []) else "") + f"{s.get('title')} - {s.get('artist')}"[:55], f"lt:{kind}:{lk}:{co.short(s['id'])}:{page}")] for s in chunk]
    nav = []
    if page > 0:
        nav.append(("قبلی", f"li:{kind}:{lk}:{page - 1}"))
    if (page + 1) * 10 < len(songs):
        nav.append(("بعدی", f"li:{kind}:{lk}:{page + 1}"))
    rows += [nav, [("تمام", f"l:{kind}:{lk}")]]
    ctx.show(f"آهنگ‌های «{x.get('title')}» (زدن هر آهنگ آن را اضافه یا حذف می‌کند)", tg.kb(rows))


def list_order(ctx, kind, lk):
    cat = load_cat()
    x = co.find_list(cat, LIST_KEY[kind], lk)
    if x is None:
        return
    rows = []
    for i in x.get("items", []):
        s, _ = co.find(cat, i)
        if s:
            k = co.short(i)
            rows.append([(f"{s.get('title')}"[:30], f"s:{k}"), ("↑", f"lu:{kind}:{lk}:{k}:u"), ("↓", f"lu:{kind}:{lk}:{k}:d")])
    rows.append([("تمام", f"l:{kind}:{lk}")])
    ctx.show(f"ترتیب آهنگ‌های «{x.get('title')}»", tg.kb(rows))


def section_playlists(ctx, lk):
    cat = load_cat()
    x = co.find_list(cat, "sections", lk)
    if x is None:
        return
    rows = [[(("✓ " if p["id"] in x.get("playlists", []) else "") + p.get("title", "")[:50], f"lpt:{lk}:{co.short(p['id'])}")] for p in cat.get("playlists", [])]
    rows.append([("تمام", f"l:s:{lk}")])
    ctx.show(f"پلی‌لیست‌هایی که در قفسهٔ «{x.get('title')}» دیده شوند", tg.kb(rows))


def home_order(ctx):
    cfg = ac.load()
    order = ac.home_order(cfg)
    rows = [[(f"{i + 1}. {ac.HOME_TITLES[s]}" + ("" if ac.flag(cfg, 'home.' + s) else " (خاموش)"), "ho"), ("↑", f"hom:{s}:u"), ("↓", f"hom:{s}:d")] for i, s in enumerate(order)]
    rows.append([("بازگشت", "cu")])
    ctx.show("ترتیب بخش‌های خانه در برنامه (روشن و خاموش کردن هر بخش: کنترل برنامه > قابلیت‌ها)", tg.kb(rows))


def artist_list(ctx, page):
    cat = load_cat()
    names = co.artists(cat)
    chunk = names[page * PAGE:(page + 1) * PAGE]
    known = {a.get("name"): a for a in cat.get("artists", [])}
    rows = [[((("✓ " if n in known else "") + n)[:50], f"a:{co.short(n)}")] for n in chunk]
    nav = []
    if page > 0:
        nav.append(("قبلی", f"ar:{page - 1}"))
    if (page + 1) * PAGE < len(names):
        nav.append(("بعدی", f"ar:{page + 1}"))
    rows += [nav, [("بازگشت", "cu")]]
    ctx.show("صفحهٔ خواننده‌ها (✓ یعنی بیوگرافی یا عکس دارد)", tg.kb(rows))


def artist_by_key(cat, ak):
    for n in co.artists(cat) + [a.get("name") for a in cat.get("artists", [])]:
        if co.short(n) == ak:
            return n
    return None


def artist_card(ctx, ak, note=""):
    cat = load_cat()
    name = artist_by_key(cat, ak)
    if not name:
        return artist_list(ctx, 0)
    a = next((x for x in cat.get("artists", []) if x.get("name") == name), {})
    n = sum(1 for s in cat.get("items", []) if s.get("artist") == name)
    text = "\n".join(x for x in [note, f"خواننده: {name}", f"آهنگ‌ها: {n}", f"عکس: {'دارد' if a.get('photoUrl') else 'ندارد'}",
                                 "بیوگرافی:", a.get("bio") or "-"] if x)
    ctx.show(text, tg.kb([
        [("بیوگرافی", f"abio:{ak}"), ("عکس", f"aph:{ak}"), ("حذف عکس", f"aphx:{ak}") if a.get("photoUrl") else None],
        [("خوانندهٔ روز", f"afd:{ak}"), ("بازگشت", "ar:0")],
    ]))


def artist_photo(ctx, ak, src):
    cat = load_cat()
    name = artist_by_key(cat, ak)
    if not name:
        return ctx.say("خواننده پیدا نشد.")
    rel = co.media_name("artist-" + co.short(name), ".jpg")
    dst = co.media_path(ROOT, rel)

    def fn(c):
        import shutil
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copyfile(src, dst)
        old = next((x.get("photoUrl") for x in c.get("artists", []) if x.get("name") == name), None)
        if old and str(old).startswith("media/") and os.path.exists(co.media_path(ROOT, old)):
            os.remove(co.media_path(ROOT, old))
        return co.set_artist(c, name, "photoUrl", rel)
    sync()
    try:
        cat = fn(load_cat())
        save_cat(cat)
        commit_change(ctx, f"photo of artist {co.short(name)}", artist_pins=[name])
        artist_card(ctx, ak, "ذخیره شد.")
    except Exception as e:
        print(tg.clean(e))
        repo.reset_to_main()
        ctx.say("ذخیره نشد.")


# ---- in-app messages ----

def messages_menu(ctx):
    cfg = ac.load()
    rows = []
    for m in cfg.get("messages", []):
        rows.append([(f"{KIND_FA.get(m.get('kind'), m.get('kind'))}: {m.get('title') or m.get('body', '')}"[:50], f"mv:{m['id']}")])
    rows.append([("بنر تازه", "mn:banner"), ("اطلاعیهٔ تازه", "mn:announcement")])
    rows.append([("پنجرهٔ یک‌باره", "mn:popup"), ("تازه‌های نسخه", "chl")])
    rows.append([("منو", "m")])
    ctx.show("پیام‌هایی که در برنامه دیده می‌شوند. هر پیام می‌تواند زمان شروع، پایان و لینک داشته باشد.", tg.kb(rows))


MSG_FORM = ("عنوان: ...\nمتن: ...\nلینک: https://...   (اختیاری؛ یا nava://song/شناسه)\nمتن دکمه: ...   (اختیاری)\n"
            "شروع: 2026-12-20 18:00   (اختیاری، به وقت تهران)\nپایان: 2026-12-27 18:00   (اختیاری)\n"
            "کمترین نسخه: 140   (اختیاری، versionCode)")
MSG_KEYS = {"عنوان": "title", "متن": "body", "لینک": "link", "متن دکمه": "linkText", "شروع": "start", "پایان": "end",
            "کمترین نسخه": "minVersionCode", "بیشترین نسخه": "maxVersionCode",
            "title": "title", "body": "body", "link": "link", "start": "start", "end": "end"}


def parse_form(text, keys):
    out, last = {}, None
    for line in text.splitlines():
        if ":" in line:
            k, v = line.split(":", 1)
            kk = keys.get(k.strip())
            if kk:
                out[kk] = v.strip()
                last = kk
                continue
        if last == "body":
            out["body"] += "\n" + line
    return out


def build_message(kind, text, now=None):
    f = parse_form(text, MSG_KEYS)
    if not f.get("title") and not f.get("body"):
        f = {"body": text.strip()}
    m = {"id": "m" + hashlib.sha1((text + str(time.time())).encode()).hexdigest()[:8], "kind": kind}
    for k in ("title", "body", "link", "linkText"):
        if f.get(k):
            m[k] = f[k].strip()
    for k in ("start", "end"):
        if f.get(k):
            m[k] = co.parse_time(f[k], now).isoformat(timespec="minutes")
    for k in ("minVersionCode", "maxVersionCode"):
        if f.get(k):
            m[k] = int(co.to_ascii(f[k]))
    errs = ac.validate({**ac.default(), "messages": [m]})
    if errs:
        raise ValueError("؛ ".join(errs))
    return m


# ---- app control ----

def config_menu(ctx):
    cfg = ac.load()
    up = cfg.get("update", {})
    text = "\n".join([
        "کنترل برنامه (app-config.json، نسخهٔ " + str(cfg.get("serial", 0)) + ")",
        f"به‌روزرسانی: آخرین {up.get('latestVersionName') or '-'} ({up.get('latestVersionCode', 0)})، اجباری زیر {up.get('minVersionCode', 0)}",
        f"حالت تعمیر: {'روشن' if cfg['maintenance'].get('enabled') else 'خاموش'}",
        f"توقف اضطراری: {'روشن' if cfg['killSwitch'].get('enabled') else 'خاموش'}",
        f"قابلیت‌های خاموش: {'، '.join(k for k, v in cfg.get('flags', {}).items() if not v) or '-'}",
        f"آینه‌های خاموش: {'، '.join(cfg['mirrors'].get('disabled', [])) or '-'}",
        f"منابع کاور خاموش: {'، '.join(cfg['coverSources'].get('disabled', [])) or '-'}",
    ])
    ctx.show(text, tg.kb([
        [("به‌روزرسانی", "up"), ("حالت تعمیر", "mt")],
        [("قابلیت‌ها", "fl"), ("تنظیمات پیش‌فرض", "df")],
        [("آینه‌ها", "mr"), ("منابع کاور", "cv")],
        [("ترتیب خانه", "ho"), ("توقف اضطراری", "ks")],
        [("منو", "m")],
    ]))


def update_menu(ctx):
    cfg = ac.load()
    up = cfg["update"]
    text = "\n".join([
        "به‌روزرسانی برنامه",
        f"آخرین نسخه: {up.get('latestVersionName') or '-'} (کد {up.get('latestVersionCode', 0)})",
        f"اجباری برای کد کمتر از: {up.get('minVersionCode', 0) or '-'}",
        f"فایل: {up.get('apkUrl') or '-'}",
        "",
        "«از آخرین انتشار» نسخه و فایل APK را از آخرین انتشار GitHub برمی‌دارد (پیشنهاد معمولی).",
    ])
    ctx.show(text, tg.kb([
        [("از آخرین انتشار", "upl")],
        [("اجباری کن", "upf"), ("برداشتن اجبار", "upx")],
        [("خاموش کردن پیشنهاد", "upn"), ("بازگشت", "ac")],
    ]))


def latest_release_update():
    r = gh.latest_release()
    if not r:
        raise ValueError("هنوز انتشاری در GitHub نیست.")
    tag = r["tag_name"]
    name, code = gh.app_version_at(tag)
    if not code:
        raise ValueError("کد نسخه در این انتشار خوانده نشد.")
    apk = next((a["browser_download_url"] for a in r.get("assets", []) if a["name"].endswith("-universal-release.apk")), None)
    if not apk:
        raise ValueError("فایل APK همگانی در این انتشار نیست.")
    notes = re.sub(r"\s+\n", "\n", (r.get("body") or ""))[:600]
    return {"latestVersionCode": code, "latestVersionName": name or tag.lstrip("v"), "apkUrl": apk, "notes": notes}


def flags_menu(ctx):
    cfg = ac.load()
    names = list(ac.FLAGS) + [k for k in cfg.get("flags", {}) if k not in ac.FLAGS]
    rows = [[(("روشن  " if ac.flag(cfg, n) else "خاموش  ") + ac.FLAGS.get(n, n), f"flt:{n}")] for n in names]
    rows.append([("بازگشت", "ac")])
    ctx.show("قابلیت‌ها (زدن هر کدام روشن/خاموشش می‌کند). قابلیت دیگری با /flag نام on|off", tg.kb(rows))


def defaults_menu(ctx):
    cfg = ac.load()
    d = cfg.get("defaults", {})
    rows = [[(f"{n}: {d[n] if n in d else '-'}", f"dfs:{n}"), ("حذف", f"dfx:{n}") if n in d else None] for n in ac.DEFAULTS]
    rows.append([("بازگشت", "ac")])
    ctx.show("تنظیمات پیش‌فرض (فقط برای کسانی که خودشان آن را عوض نکرده‌اند)", tg.kb(rows))


def mirrors_menu(ctx):
    cfg = ac.load()
    dis = set(cfg["mirrors"].get("disabled", []))
    rows = []
    for i, m in enumerate(ac.mirror_order(cfg)):
        rows.append([(f"{i + 1}. {MIRROR_FA[m]}" + (" (خاموش)" if m in dis else ""), f"mrt:{m}"), ("↑", f"mrm:{m}:u"), ("↓", f"mrm:{m}:d")])
    rows.append([("بازگشت", "ac")])
    ctx.show("ترتیب آینه‌ها برای خواندن فهرست و فایل‌ها. زدن نام، آن را خاموش/روشن می‌کند (GitHub همیشه روشن می‌ماند).", tg.kb(rows))


def covers_menu(ctx):
    cfg = ac.load()
    dis = set(cfg["coverSources"].get("disabled", []))
    rows = [[(("خاموش  " if s in dis else "روشن  ") + COVER_FA[s], f"cvt:{s}")] for s in ac.COVER_SOURCES]
    rows.append([("بازگشت", "ac")])
    ctx.show("منابع کاور برای آهنگ‌های روی گوشی", tg.kb(rows))


# ---- ops ----

def status(ctx):
    ctx.show("در حال بررسی…")
    local = load_cat().get("serial", 0)
    lines = [f"فهرست در مخزن: شمارهٔ {local}", "آینه‌ها:"]
    for name, serial, err in gh.mirror_serials():
        lines.append(f"  {MIRROR_FA.get(name, name)}: " + (f"{serial}" + (" (به‌روز)" if serial == local else " (قدیمی)") if serial is not None else f"در دسترس نیست ({err})"))
    try:
        ci = gh.runs("ci.yml", branch="main", per_page=1)
        if ci:
            r = ci[0]
            lines.append(f"آخرین CI روی main: {r.get('conclusion') or r.get('status')} - {r['head_sha'][:7]} - {r.get('created_at', '')[:16].replace('T', ' ')} UTC")
        else:
            lines.append("آخرین CI روی main: اجرایی نیست")
    except Exception as e:
        lines.append(f"CI: {tg.clean(e)}")
    rel = gh.latest_release()
    lines.append(f"آخرین انتشار: {rel['tag_name']} ({rel.get('published_at', '')[:10]})" if rel else "آخرین انتشار: -")
    lines.append(bot_uptime())
    ctx.show("\n".join(lines), tg.kb([[("دوباره", "st"), ("منو", "m")]]))


def bot_uptime():
    here = int((time.time() - STARTED) / 60)
    try:
        rs = gh.runs("telegram.yml", per_page=60)
    except Exception:
        rs = []
    since = None
    prev = None
    for r in rs:
        t = datetime.datetime.fromisoformat(r["created_at"].replace("Z", "+00:00"))
        if r.get("conclusion") == "failure" or (prev and (prev - t).total_seconds() > 20 * 60):
            break
        since, prev = t, t
    out = f"ربات: این شنونده {here} دقیقه است که کار می‌کند"
    if since:
        mins = int((datetime.datetime.now(datetime.timezone.utc) - since).total_seconds() / 60)
        out += f"؛ بی‌وقفه از {mins // 60} ساعت و {mins % 60} دقیقه پیش"
    bad = sum(1 for r in rs if r.get("conclusion") == "failure")
    return out + (f"؛ {bad} اجرای ناموفق در اجراهای اخیر" if bad else "")


def mirrors_report(ctx):
    ctx.show("در حال بررسی آینه‌ها…")
    local = load_cat().get("serial", 0)
    cfg_local = ac.load().get("serial", 0)
    lines = [f"آخرین فهرست: {local}، آخرین تنظیمات برنامه: {cfg_local}"]
    cfgs = {n: s for n, s, _ in gh.mirror_serials("catalog/app-config.json")}
    for name, serial, err in gh.mirror_serials():
        ok = "به‌روز" if serial == local else ("قدیمی" if serial is not None else "در دسترس نیست")
        lines.append(f"{MIRROR_FA.get(name, name)}: فهرست {serial if serial is not None else '-'} ({ok})، تنظیمات {cfgs.get(name) if cfgs.get(name) is not None else '-'}")
    lines.append("برنامه هر بار تازه‌ترین نسخه را از بین آینه‌ها برمی‌دارد.")
    ctx.show("\n".join(lines), tg.kb([[("پاک کردن کش jsDelivr", "pg"), ("منو", "m")]]))


def stats(ctx):
    ctx.show("در حال خواندن آمار عمومی jsDelivr و GitHub…")
    cat = load_cat()
    hits = gh.jsdelivr_file_hits()
    assets = gh.catalog_asset_downloads()
    top = [x for x in gh.top_songs(cat, hits, assets, 10) if x[1] > 0]
    lines = ["آمار ۳۰ روز اخیر (فقط شمارش عمومی CDN و GitHub؛ برنامه چیزی نمی‌فرستد)",
             f"دریافت فهرست آهنگ‌ها: {hits.get('catalog/catalog.json', 0)}",
             f"دریافت تنظیمات برنامه: {hits.get('catalog/app-config.json', 0)}", "", "پرشنونده‌ترین آهنگ‌ها:"]
    lines += [f"{i + 1}. {s.get('title')} - {s.get('artist')}: {c}" for i, (s, c) in enumerate(top)] or ["هنوز آماری نیست."]
    dl = gh.release_downloads()
    by = {}
    for tag, name, n in dl:
        if name.endswith(".apk"):
            by[tag] = by.get(tag, 0) + n
    lines += ["", "دانلود برنامه از GitHub:"] + [f"{t}: {n}" for t, n in list(by.items())[:6]] or ["-"]
    ctx.show("\n".join(lines), tg.kb([[("منو", "m")]]))


def release_info(ctx):
    ctx.show("در حال بررسی…")
    rel = gh.latest_release()
    sha = gh.branch_sha("main")
    name, code = gh.app_version_at(sha)
    green = gh.ci_green(sha)
    lines = [
        f"آخرین انتشار: {rel['tag_name']} ({rel.get('published_at', '')[:10]})" if rel else "آخرین انتشار: -",
        f"main: {sha[:7]}، نسخهٔ {name} (کد {code})",
        f"CI روی همین commit: {'سبز' if green else 'سبز نیست'}",
    ]
    if rel:
        n = sum(a.get("download_count", 0) for a in rel.get("assets", []) if a["name"].endswith(".apk"))
        lines.append(f"دانلود APKهای این انتشار: {n}")
    ctx.show("\n".join(lines), tg.kb([[("اجرای CI روی main", "ci")], [("انتشار نسخه از main", "rl1")], [("منو", "m")]]))


def release_token(sha, exp):
    return hmac.new(SECRET.encode(), f"{sha}:{exp}".encode(), hashlib.sha256).hexdigest()[:10]


def release_gate(sha):
    """(tag, problems) for publishing main at sha."""
    probs = []
    name, code = gh.app_version_at(sha)
    tag = f"v{name}" if name else None
    if not tag:
        probs.append("نسخهٔ برنامه خوانده نشد.")
    elif gh.tag_exists(tag):
        probs.append(f"برچسب {tag} از قبل هست؛ اول نسخه را در build.gradle.kts بالا ببر.")
    if not gh.ci_green(sha):
        probs.append("CI روی همین commit سبز نیست.")
    if tag and not gh.file_exists(f"docs/release-notes/{tag}.md", sha):
        probs.append(f"یادداشت انتشار docs/release-notes/{tag}.md نیست.")
    return tag, probs


def release_step1(ctx):
    ctx.show("در حال بررسی شرط‌های انتشار…")
    sha = gh.branch_sha("main")
    tag, probs = release_gate(sha)
    if probs:
        return ctx.show("انتشار ممکن نیست:\n" + "\n".join("- " + p for p in probs), tg.kb([[("بازگشت", "rl")]]))
    exp = int(time.time()) + 300
    tok = release_token(sha[:12], exp)
    ctx.show(f"انتشار {tag} از commit {sha[:7]}\nCI سبز است. ساخت با کلید امضای انتشار انجام می‌شود (بدون کلید، انتشار شکست می‌خورد).\n"
             "برای انتشار، تا ۵ دقیقه «تأیید نهایی» را بزن.",
             tg.kb([[("تأیید نهایی انتشار", f"rl2:{sha[:12]}:{exp}:{tok}")], [("لغو", "rl")]]))


def release_step2(ctx, sha12, exp, tok):
    if not hmac.compare_digest(tok, release_token(sha12, int(exp))) or time.time() > int(exp):
        return ctx.show("این تأیید منقضی شده؛ دوباره از «انتشار و CI» شروع کن.", tg.kb([[("انتشار و CI", "rl")]]))
    sha = gh.branch_sha("main")
    if not sha.startswith(sha12):
        return ctx.show("main در این فاصله عوض شده؛ دوباره بررسی کن.", tg.kb([[("انتشار و CI", "rl")]]))
    tag, probs = release_gate(sha)
    if probs:
        return ctx.show("انتشار ممکن نیست:\n" + "\n".join("- " + p for p in probs), tg.kb([[("بازگشت", "rl")]]))
    gh.create_tag(tag, sha)
    gh.dispatch("release.yml", ref=tag)
    gh.audit(f"[{who(ctx)}] release {tag} at {sha[:7]} started")
    ctx.show(f"ساخت انتشار {tag} شروع شد. نتیجه در Actions > Release build دیده می‌شود.", tg.kb([[("منو", "m")]]))


def backup(ctx):
    ctx.show("در حال ساختن پشتیبان…")
    tmp = tempfile.mkdtemp()
    path = os.path.join(tmp, f"nava-catalog-{time.strftime('%Y%m%d-%H%M')}.zip")
    audio_ext = {".mp3", ".m4a", ".aac", ".flac", ".ogg", ".oga", ".opus", ".wav"}
    skipped = 0
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z:
        for base, _, files in os.walk(os.path.join(ROOT, "catalog")):
            for f in files:
                p = os.path.join(base, f)
                if os.path.splitext(f)[1].lower() in audio_ext:
                    skipped += 1
                    continue
                z.write(p, os.path.relpath(p, ROOT))
        rp = os.path.join(ROOT, "bot", "roles.json")
        if os.path.exists(rp):
            z.write(rp, "bot/roles.json")
    try:
        tg.send_document(ctx.chat, path, f"پشتیبان فهرست نوا (json، کاورها، متن‌ها). {skipped} فایل صوتی داخلش نیست؛ آن‌ها در مخزن GitHub هستند.")
        gh.audit(f"[{who(ctx)}] catalog backup sent")
    except Exception as e:
        ctx.say("فرستادن پشتیبان ممکن نشد: " + tg.clean(e)[:200])


def undo_ask(ctx):
    sync()
    try:
        cid, subject, files, _ = repo.plan_undo()
    except ValueError as e:
        return ctx.show(str(e), tg.kb([[("منو", "m")]]))
    ctx.show(f"آخرین تغییر: {subject}\nفایل‌ها: {len(files)}\nبرگردانده شود؟", tg.kb([[("بله، برگردان", f"uny:{cid}")], [("نه", "m")]]))


def undo_do(ctx, cid):
    sync()
    try:
        c, subject, files, base = repo.plan_undo()
        if c != cid:
            return ctx.show("در این فاصله تغییر دیگری ثبت شده؛ دوباره /undo بزن.")
        repo.apply_undo(c, subject, files, base)
    except ValueError as e:
        return ctx.show(str(e))
    except Exception as e:
        print(tg.clean(e))
        repo.reset_to_main()
        return ctx.show("بازگردانی ذخیره نشد.")
    gh.purge(["catalog/catalog.json", "catalog/app-config.json", "catalog/covers-index.json"])
    gh.audit(f"[{who(ctx)}] undo: {subject}")
    ctx.show(f"برگردانده شد: {subject}", tg.kb([[("منو", "m")]]))


def roles_menu(ctx):
    d = rl.load()
    counts = {}
    for v in d["members"].values():
        counts[v] = counts.get(v, 0) + 1
    ctx.show("\n".join([
        "دسترسی‌ها",
        f"مالک‌ها از تنظیمات مخفی: {len(ALLOWED)}",
        f"مالک‌های دیگر: {counts.get('owner', 0)}، ویرایشگرها: {counts.get('editor', 0)}",
        "",
        "/addeditor شناسه  - افزودن ویرایشگر (آهنگ، چیدمان، پیام)",
        "/addowner شناسه  - افزودن مالک",
        "/removerole شناسه  - برداشتن دسترسی",
        "شناسهٔ هر کس را با /whoami در همین ربات می‌بیند.",
    ]), tg.kb([[("منو", "m")]]))


def set_role(ctx, arg, role):
    uid = co.to_ascii(arg).strip()
    if not re.fullmatch(r"\d{4,15}", uid):
        return ctx.say("شناسهٔ عددی تلگرام را بنویس، مثل: /addeditor 123456789")
    if int(uid) in ALLOWED:
        return ctx.say("این شناسه مالک اصلی است و از اینجا عوض نمی‌شود.")
    sync()
    d = rl.set_role(rl.load(), int(uid), role, SECRET)
    rl.save(d)
    try:
        commit_change(ctx, f"role {role or 'removed'} for a member", paths=("bot",))
    except Exception:
        return ctx.say("ذخیره نشد.")
    ctx.say("ثبت شد." if role else "دسترسی برداشته شد.")


# ---- routing ----

def handle_command(ctx, cmd, arg):
    if cmd not in ("whoami",) and not rl_allowed(ctx.role, "command", cmd):
        return ctx.say("این کار فقط برای مالک است.")
    if cmd in ("start", "admin", "menu"):
        return main_menu(ctx)
    if cmd == "help":
        return ctx.say(help_text(ctx.role))
    if cmd == "whoami":
        return ctx.say(f"شناسه: {ctx.user}\nنقش: {rl.ROLE_FA.get(ctx.role, 'بدون دسترسی')}")
    if cmd == "songs":
        return song_list(ctx, 0, arg or None)
    if cmd == "album":
        if not arg:
            return ctx.ask("نام آلبوم را بنویس:", "alb")
        return album_picker(ctx, arg)
    if cmd == "curate":
        return curation_menu(ctx)
    if cmd == "messages":
        return messages_menu(ctx)
    if cmd == "config":
        return config_menu(ctx)
    if cmd == "status":
        return status(ctx)
    if cmd == "mirrors":
        return mirrors_report(ctx)
    if cmd == "stats":
        return stats(ctx)
    if cmd == "ci":
        return ctx.say("CI روی main اجرا شود؟", tg.kb([[("بله", "ciy")], [("نه", "m")]]))
    if cmd == "release":
        return release_info(ctx)
    if cmd == "backup":
        return backup(ctx)
    if cmd == "undo":
        return undo_ask(ctx)
    if cmd == "roles":
        return roles_menu(ctx)
    if cmd == "addeditor":
        return set_role(ctx, arg, "editor")
    if cmd == "addowner":
        return set_role(ctx, arg, "owner")
    if cmd == "removerole":
        return set_role(ctx, arg, None)
    if cmd == "flag":
        parts = arg.split()
        if len(parts) != 2 or parts[1].lower() not in ("on", "off"):
            return ctx.say("مثل: /flag lyrics off")
        if safe(ctx, apply_cfg, ctx, f"flag {parts[0]} {parts[1].lower()}", lambda c: ac.set_flag(c, parts[0], parts[1].lower() == "on")) is not None:
            ctx.say("ثبت شد.")
        return None
    ctx.say("این فرمان را نمی‌شناسم. /help")


def rl_allowed(role, kind, name):
    if role == "owner":
        return True
    if role != "editor":
        return False
    if kind == "command":
        return name not in OWNER_COMMANDS
    return name.split(":", 1)[0] not in OWNER_HEADS


def handle_callback(ctx, data):
    if not rl_allowed(ctx.role, "callback", data):
        return tg.answer(ctx.cb_id, "این کار فقط برای مالک است.", alert=True)
    tg.answer(ctx.cb_id)
    p = data.split(":")
    h = p[0]
    # navigation
    if h == "m":
        return main_menu(ctx)
    if h == "sl":
        return song_list(ctx, int(p[1]))
    if h == "sq":
        return ctx.ask("چه آهنگی؟ (بخشی از عنوان، خواننده یا آلبوم)", "q")
    if h == "s":
        return song_card(ctx, p[1])
    if h == "se":
        return ctx.ask(f"{co.EDITABLE[p[2]]} تازه را بنویس (برای خالی کردن: -)", f"e.{p[2]}.{p[1]}")
    if h == "scr":
        return ctx.ask("عکس کاور را در جواب همین پیام بفرست (عکس یا فایل JPG/PNG).", f"cover.{p[1]}")
    if h == "scx":
        return remove_media(ctx, p[1], "coverUrl", "remove cover")
    if h == "sco":
        ctx.show("در حال جست‌وجوی کاور همین آهنگ…")
        return online_cover(ctx, p[1])
    if h == "sly":
        return ctx.ask("متن آهنگ را در جواب همین پیام بفرست: متن ساده، یا LRC همگام ([00:12.30] خط)، یا فایل .lrc", f"lyr.{p[1]}")
    if h == "slx":
        return remove_media(ctx, p[1], "lyricsUrl", "remove lyrics")
    if h in ("sh", "sx", "sp", "sf"):
        cat = load_cat()
        s, where = co.find(cat, p[1])
        if s is None:
            return song_card(ctx, p[1])
        if h == "sh":
            fn, desc = (lambda c: co.hide(c, s["id"], where == "items")), ("hide " if where == "items" else "show ") + s["id"]
        elif h == "sx":
            fn, desc = (lambda c: co.set_flag(c, s["id"], "explicit", not s.get("explicit"))), "explicit mark of " + s["id"]
        elif h == "sp":
            fn, desc = (lambda c: co.toggle_pin(c, s["id"])), "pin " + s["id"]
        else:
            fn, desc = (lambda c: co.set_featured(c, song=s["id"])), "song of the day " + s["id"]
        if safe(ctx, apply_cat, ctx, desc, fn) is not None:
            song_card(ctx, p[1], "ذخیره شد.")
        return None
    if h == "ss":
        return ctx.ask("زمان انتشار (به وقت تهران): 2026-12-20 18:30 یا 18:30 یا +2h\nآهنگ تا آن زمان در برنامه دیده نمی‌شود.", f"sch.{p[1]}")
    if h == "sd":
        cat = load_cat()
        s, _ = co.find(cat, p[1])
        if s is None:
            return None
        return ctx.show(f"«{s.get('title')} - {s.get('artist')}» و فایل‌هایش پاک شود؟ (با /undo برمی‌گردد)",
                        tg.kb([[("بله، پاک کن", f"sdy:{p[1]}")], [("نه", f"s:{p[1]}")]]))
    if h == "sdy":
        cat = load_cat()
        s, _ = co.find(cat, p[1])
        if s is None:
            return None

        def fn(c):
            c2, files = co.remove(c, s["id"])
            for f in files:
                fp = os.path.join(ROOT, f)
                if os.path.exists(fp):
                    os.remove(fp)
            idx = nc.load(nc.COVERS)
            idx["covers"].pop(nc.key(s.get("artist", ""), s.get("title", "")), None)
            nc.save(nc.COVERS, idx)
            return c2
        if safe(ctx, apply_cat, ctx, f"delete {s['id']}", fn) is not None:
            ctx.show(f"پاک شد: {s.get('title')} - {s.get('artist')}", tg.kb([[("آهنگ‌ها", "sl:0")]]))
        return None
    if h == "spq":
        return ctx.ask("لینک اسپاتیفای همین آهنگ را بفرست (از Share > Copy link).", f"sp.{p[1]}")
    if h == "spf":
        return spotify_choose(ctx, p[1], p[2], int(p[3], 16))
    if h == "spy":
        return spotify_apply(ctx, p[1], p[2], int(p[3], 16))
    if h == "spdx":
        return spotify_draft_cancel(ctx, p[1])
    if h == "sm":
        return song_lists(ctx, p[1])
    if h == "smt":
        kind, lk, k = p[1], p[2], p[3]
        cat = load_cat()
        s, _ = co.find(cat, k)
        if s and safe(ctx, apply_cat, ctx, f"{LIST_KEY[kind]} member {s['id']}", lambda c: co.toggle_member(c, LIST_KEY[kind], lk, s["id"])) is not None:
            song_lists(ctx, k)
        return None
    # album grouping
    if h == "alq":
        return ctx.ask("نام آلبوم را بنویس:", "alb")
    if h in ("alt", "alp", "ald"):
        name, picked = album_state(ctx_text(ctx))
        if h == "alt":
            picked ^= {p[1]}
            return album_picker(ctx, name, picked, int(p[2]))
        if h == "alp":
            return album_picker(ctx, name, picked, int(p[1]))
        if not picked:
            return tg.answer(ctx.cb_id, "هیچ آهنگی انتخاب نشده.")
        cat = load_cat()
        ids = [s["id"] for s in co.all_songs(cat) if co.short(s["id"]) in picked]
        if safe(ctx, apply_cat, ctx, f"album {name} for {len(ids)} songs", lambda c: co.set_album(c, ids, name)) is not None:
            ctx.show(f"آلبوم «{name}» برای {len(ids)} آهنگ ثبت شد.", tg.kb([[("آهنگ‌ها", "sl:0")]]))
        return None
    # curation
    if h == "cu":
        return curation_menu(ctx)
    if h == "lsl":
        return list_index(ctx, p[1])
    if h == "l":
        return list_card(ctx, p[1], p[2])
    if h == "ln":
        return ctx.ask(f"نام {LIST_FA[p[1]]} تازه را بنویس:", f"new.{p[1]}")
    if h == "le":
        return ctx.ask("مقدار تازه را بنویس:", f"le.{p[1]}.{p[2]}.{p[3]}")
    if h == "lk":
        cat = load_cat()
        x = co.find_list(cat, "sections", p[1])
        if x is None:
            return None
        kinds = ["row", "featured", "list"]
        nxt = kinds[(kinds.index(x.get("kind", "row")) + 1) % 3] if x.get("kind", "row") in kinds else "row"
        if safe(ctx, apply_cat, ctx, f"section {x['id']} kind {nxt}", lambda c: co.edit_list(c, "sections", p[1], "kind", nxt)) is not None:
            list_card(ctx, "s", p[1])
        return None
    if h == "lm":
        if safe(ctx, apply_cat, ctx, f"move {LIST_KEY[p[1]]} {p[2]}", lambda c: co.move_list(c, LIST_KEY[p[1]], p[2], -1 if p[3] == "u" else 1)) is not None:
            list_card(ctx, p[1], p[2])
        return None
    if h == "li":
        return list_pick(ctx, p[1], p[2], int(p[3]))
    if h == "lt":
        kind, lk, k, page = p[1], p[2], p[3], int(p[4])
        cat = load_cat()
        s, _ = co.find(cat, k)
        if s and safe(ctx, apply_cat, ctx, f"{LIST_KEY[kind]} member {s['id']}", lambda c: co.toggle_member(c, LIST_KEY[kind], lk, s["id"])) is not None:
            list_pick(ctx, kind, lk, page)
        return None
    if h == "lo":
        return list_order(ctx, p[1], p[2])
    if h == "lu":
        kind, lk, k, d = p[1], p[2], p[3], p[4]
        cat = load_cat()
        s, _ = co.find(cat, k)
        if s and safe(ctx, apply_cat, ctx, f"order in {LIST_KEY[kind]}", lambda c: co.move_member(c, LIST_KEY[kind], lk, s["id"], -1 if d == "u" else 1)) is not None:
            list_order(ctx, kind, lk)
        return None
    if h == "lpi":
        return section_playlists(ctx, p[1])
    if h == "lpt":
        cat = load_cat()
        pl = co.find_list(cat, "playlists", p[2])
        if pl and safe(ctx, apply_cat, ctx, "section playlists", lambda c: co.toggle_member(c, "sections", p[1], pl["id"], "playlists")) is not None:
            section_playlists(ctx, p[1])
        return None
    if h == "ld":
        return ctx.show(f"این {LIST_FA[p[1]]} پاک شود؟ (آهنگ‌ها پاک نمی‌شوند)", tg.kb([[("بله", f"ldy:{p[1]}:{p[2]}")], [("نه", f"l:{p[1]}:{p[2]}")]]))
    if h == "ldy":
        if safe(ctx, apply_cat, ctx, f"delete {LIST_KEY[p[1]]} {p[2]}", lambda c: co.delete_list(c, LIST_KEY[p[1]], p[2])) is not None:
            list_index(ctx, p[1])
        return None
    if h == "fa":
        return ctx.ask("نام خوانندهٔ روز را بنویس (همان‌طور که در آهنگ‌ها آمده):", "fart")
    if h == "fx":
        if safe(ctx, apply_cat, ctx, "clear song of the day", lambda c: co.set_featured(c, song="", artist="")) is not None:
            curation_menu(ctx)
        return None
    if h == "ho":
        return home_order(ctx)
    if h == "hom":
        if safe(ctx, apply_cfg, ctx, f"home order {p[1]} {p[2]}", lambda c: {**c, "home": {"order": ac.move(ac.home_order(c), p[1], -1 if p[2] == "u" else 1)}}) is not None:
            home_order(ctx)
        return None
    if h == "ar":
        return artist_list(ctx, int(p[1]))
    if h == "a":
        return artist_card(ctx, p[1])
    if h == "abio":
        return ctx.ask("بیوگرافی خواننده را بنویس (برای حذف: -)", f"bio.{p[1]}")
    if h == "aph":
        return ctx.ask("عکس خواننده را در جواب همین پیام بفرست.", f"aph.{p[1]}")
    if h == "aphx":
        cat = load_cat()
        name = artist_by_key(cat, p[1])
        if name and safe(ctx, apply_cat, ctx, f"remove photo of artist {p[1]}", lambda c: co.set_artist(c, name, "photoUrl", None)) is not None:
            artist_card(ctx, p[1], "حذف شد.")
        return None
    if h == "afd":
        cat = load_cat()
        name = artist_by_key(cat, p[1])
        if name and safe(ctx, apply_cat, ctx, f"artist of the day {p[1]}", lambda c: co.set_featured(c, artist=name)) is not None:
            artist_card(ctx, p[1], "خوانندهٔ روز شد.")
        return None
    # messages
    if h == "ms":
        return messages_menu(ctx)
    if h == "mn":
        return ctx.ask(f"{KIND_FA[p[1]]} تازه. در جواب همین پیام بنویس:\n{MSG_FORM}", f"msg.{p[1]}")
    if h == "mv":
        cfg = ac.load()
        m = next((x for x in cfg["messages"] if x["id"] == p[1]), None)
        if not m:
            return messages_menu(ctx)
        lines = [f"{KIND_FA.get(m['kind'])}", f"عنوان: {m.get('title', '-')}", f"متن: {m.get('body', '-')}",
                 f"لینک: {m.get('link', '-')}", f"شروع: {m.get('start', '-')}", f"پایان: {m.get('end', '-')}"]
        return ctx.show("\n".join(lines), tg.kb([[("حذف", f"mx:{m['id']}"), ("بازگشت", "ms")]]))
    if h == "mx":
        if safe(ctx, apply_cfg, ctx, f"remove message {p[1]}", lambda c: ac.remove_message(c, p[1])) is not None:
            messages_menu(ctx)
        return None
    if h == "chl":
        return ctx.ask("تازه‌های نسخه. در جواب بنویس:\nنسخه: 1.4.0\n- مورد اول\n- مورد دوم", "chl")
    # app control (owner)
    if h == "ac":
        return config_menu(ctx)
    if h == "up":
        return update_menu(ctx)
    if h in ("upl", "upf", "upx", "upn"):
        def fn(c):
            c = dict(c)
            up = dict(c["update"])
            if h == "upl":
                up.update(latest_release_update())
            elif h == "upf":
                if not up.get("latestVersionCode"):
                    raise ValueError("اول «از آخرین انتشار» را بزن.")
                up["minVersionCode"] = up["latestVersionCode"]
            elif h == "upx":
                up["minVersionCode"] = 0
            else:
                up = ac.default()["update"]
            c["update"] = up
            return c
        if safe(ctx, apply_cfg, ctx, {"upl": "update offer from latest release", "upf": "forced update", "upx": "update no longer forced", "upn": "update offer off"}[h], fn) is not None:
            update_menu(ctx)
        return None
    if h == "mt":
        cfg = ac.load()
        on = cfg["maintenance"].get("enabled")
        return ctx.show(f"حالت تعمیر: {'روشن' if on else 'خاموش'}\n{cfg['maintenance'].get('message', '')}",
                        tg.kb([[("روشن کردن با پیام", "mt1"), ("خاموش کردن", "mt0")], [("بازگشت", "ac")]]))
    if h == "mt1":
        return ctx.ask("پیام حالت تعمیر را بنویس (مثلاً: تا ساعت ۲۰ در حال به‌روزرسانی هستیم). آهنگ‌های روی گوشی همچنان پخش می‌شوند.", "mnt")
    if h == "mt0":
        if safe(ctx, apply_cfg, ctx, "maintenance off", lambda c: {**c, "maintenance": {"enabled": False, "message": ""}}) is not None:
            config_menu(ctx)
        return None
    if h == "ks":
        cfg = ac.load()
        on = cfg["killSwitch"].get("enabled")
        return ctx.show("توقف اضطراری: برنامه فقط پیام را نشان می‌دهد و هیچ چیز را باز نمی‌کند.\nوضعیت: " + ("روشن" if on else "خاموش"),
                        tg.kb([[("روشن کردن", "ks1"), ("خاموش کردن", "ks0")], [("بازگشت", "ac")]]))
    if h == "ks1":
        return ctx.ask("پیامی که برنامه هنگام توقف نشان دهد:", "kill")
    if h == "ksy":
        msg = ctx_text(ctx).split("پیام:", 1)[-1].strip() if "پیام:" in ctx_text(ctx) else ""
        if safe(ctx, apply_cfg, ctx, "kill switch on", lambda c: {**c, "killSwitch": {"enabled": True, "message": msg}}) is not None:
            config_menu(ctx)
        return None
    if h == "ks0":
        if safe(ctx, apply_cfg, ctx, "kill switch off", lambda c: {**c, "killSwitch": {"enabled": False, "message": ""}}) is not None:
            config_menu(ctx)
        return None
    if h == "fl":
        return flags_menu(ctx)
    if h == "flt":
        cfg = ac.load()
        if safe(ctx, apply_cfg, ctx, f"flag {p[1]} {'off' if ac.flag(cfg, p[1]) else 'on'}", lambda c: ac.set_flag(c, p[1], not ac.flag(c, p[1]))) is not None:
            flags_menu(ctx)
        return None
    if h == "df":
        return defaults_menu(ctx)
    if h == "dfs":
        kind, arg = ac.DEFAULTS[p[1]]
        hint = {"bool": "روشن یا خاموش", "enum": " / ".join(arg or []), "int": f"عدد {arg[0]} تا {arg[1]}" if arg else ""}[kind]
        return ctx.ask(f"مقدار پیش‌فرض {p[1]} ({hint}):", f"def.{p[1]}")
    if h == "dfx":
        if safe(ctx, apply_cfg, ctx, f"default {p[1]} cleared", lambda c: ac.set_default(c, p[1], None)) is not None:
            defaults_menu(ctx)
        return None
    if h == "mr":
        return mirrors_menu(ctx)
    if h == "mrm":
        if safe(ctx, apply_cfg, ctx, f"mirror order {p[1]} {p[2]}", lambda c: {**c, "mirrors": {**c["mirrors"], "order": ac.move(ac.mirror_order(c), p[1], -1 if p[2] == "u" else 1)}}) is not None:
            mirrors_menu(ctx)
        return None
    if h == "mrt":
        if p[1] in ac.ALWAYS_ON:
            return tg.answer(ctx.cb_id, "GitHub همیشه روشن می‌ماند تا برنامه راهی داشته باشد.", alert=True)
        if safe(ctx, apply_cfg, ctx, f"mirror {p[1]} toggled", lambda c: ac.toggle_in(c, "mirrors", "disabled", p[1], ac.MIRRORS)) is not None:
            mirrors_menu(ctx)
        return None
    if h == "cv":
        return covers_menu(ctx)
    if h == "cvt":
        if safe(ctx, apply_cfg, ctx, f"cover source {p[1]} toggled", lambda c: ac.toggle_in(c, "coverSources", "disabled", p[1], ac.COVER_SOURCES)) is not None:
            covers_menu(ctx)
        return None
    # ops
    if h == "st":
        return status(ctx)
    if h == "mir":
        return mirrors_report(ctx)
    if h == "pg":
        gh.purge(["catalog/catalog.json", "catalog/app-config.json", "catalog/covers-index.json"])
        return ctx.show("درخواست تازه‌سازی کش jsDelivr فرستاده شد.", tg.kb([[("بررسی آینه‌ها", "mir")]]))
    if h == "sts":
        return stats(ctx)
    if h == "rl":
        return release_info(ctx)
    if h == "ci":
        return ctx.show("CI روی main اجرا شود؟", tg.kb([[("بله", "ciy")], [("نه", "rl")]]))
    if h == "ciy":
        try:
            gh.dispatch("ci.yml", "main")
            gh.audit(f"[{who(ctx)}] CI started on main")
            return ctx.show("CI روی main شروع شد.", tg.kb([[("انتشار و CI", "rl")]]))
        except Exception as e:
            return ctx.show("شروع نشد: " + tg.clean(e)[:200])
    if h == "rl1":
        return release_step1(ctx)
    if h == "rl2":
        return release_step2(ctx, p[1], p[2], p[3])
    if h == "bk":
        return backup(ctx)
    if h == "un":
        return undo_ask(ctx)
    if h == "uny":
        return undo_do(ctx, p[1])
    if h == "ro":
        return roles_menu(ctx)
    return None


_texts = {}


def ctx_text(ctx):
    return _texts.get((ctx.chat, ctx.cb_msg), "")


def handle_reply(ctx, ref, msg):
    """The owner's answer to a question the bot asked (#ref ...)."""
    text = (msg.get("text") or msg.get("caption") or "").strip()
    parts = ref.split(".")
    h = parts[0]
    if h == "q":
        return song_list(ctx, 0, text)
    if h == "sp":
        return spotify_preview(ctx, parts[1], text)
    if h == "e":
        return song_edit_reply(ctx, parts[2], parts[1], text)
    if h in ("cover", "aph"):
        fid = None
        if msg.get("photo"):
            fid = max(msg["photo"], key=lambda x: x.get("width", 0) * x.get("height", 0))["file_id"]
        elif msg.get("document") and str(msg["document"].get("mime_type", "")).startswith("image/"):
            fid = msg["document"]["file_id"]
        if not fid:
            return ctx.say("عکس نبود. دوباره دکمه را بزن و یک عکس بفرست.")
        tmp = tempfile.mkdtemp()
        path = tg.download(fid, os.path.join(tmp, "img"))
        ext = ".png" if open(path, "rb").read(8).startswith(b"\x89PNG") else ".jpg"
        if h == "cover":
            return save_media(ctx, parts[1], "coverUrl", path, ext, "new cover")
        return artist_photo(ctx, parts[1], path)
    if h == "lyr":
        if msg.get("document"):
            if (msg["document"].get("file_size") or 0) > 512 * 1024:
                return ctx.say("فایل متن بزرگ است.")
            tmp = tempfile.mkdtemp()
            p = tg.download(msg["document"]["file_id"], os.path.join(tmp, "l.lrc"))
            raw = open(p, "rb").read()
            try:
                text = raw.decode("utf-8-sig")
            except UnicodeDecodeError:
                text = raw.decode("cp1256", errors="replace")
        if not co.lrc_kind(text):
            return ctx.say("متنی نبود.")
        tmp = tempfile.mkdtemp()
        p = os.path.join(tmp, "l.lrc")
        with open(p, "w", encoding="utf-8") as h2:
            h2.write(text.replace("\r\n", "\n").strip() + "\n")
        return save_media(ctx, parts[1], "lyricsUrl", p, ".lrc", "lyrics")
    if h == "sch":
        try:
            when = co.parse_time(text)
        except ValueError as e:
            return ctx.say(str(e))
        cat = load_cat()
        s, _ = co.find(cat, parts[1])
        if s and safe(ctx, apply_cat, ctx, f"schedule {s['id']} {when.isoformat(timespec='minutes')}", lambda c: co.schedule(c, s["id"], when)) is not None:
            song_card(ctx, parts[1], "زمان‌بندی شد.")
        return None
    if h == "alb":
        return album_picker(ctx, text)
    if h == "new":
        kind = parts[1]
        if not text:
            return ctx.say("نام خالی است.")
        out = {}

        def fn(c):
            c2, lid = (co.add_section(c, text) if kind == "s" else co.add_playlist(c, text))
            out["id"] = lid
            return c2
        if safe(ctx, apply_cat, ctx, f"new {LIST_KEY[kind][:-1]} {text}", fn) is not None:
            list_card(ctx, kind, co.short(out["id"]), "ساخته شد. حالا آهنگ‌هایش را انتخاب کن.")
        return None
    if h == "le":
        kind, lk, field = parts[1], parts[2], parts[3]
        if safe(ctx, apply_cat, ctx, f"{LIST_KEY[kind]} {field}", lambda c: co.edit_list(c, LIST_KEY[kind], lk, field, "" if text == "-" else text)) is not None:
            list_card(ctx, kind, lk, "ذخیره شد.")
        return None
    if h == "fart":
        if safe(ctx, apply_cat, ctx, "artist of the day", lambda c: co.set_featured(c, artist=text)) is not None:
            curation_menu(ctx)
        return None
    if h == "bio":
        cat = load_cat()
        name = artist_by_key(cat, parts[1])
        if name and safe(ctx, apply_cat, ctx, f"bio of artist {parts[1]}", lambda c: co.set_artist(c, name, "bio", "" if text == "-" else text[:3000])) is not None:
            artist_card(ctx, parts[1], "ذخیره شد.")
        return None
    if h == "msg":
        try:
            m = build_message(parts[1], text)
        except (ValueError, KeyError) as e:
            return ctx.say("ثبت نشد: " + str(e))
        if safe(ctx, apply_cfg, ctx, f"new {parts[1]} {m['id']}", lambda c: ac.upsert_message(c, m)) is not None:
            messages_menu(ctx)
        return None
    if h == "chl":
        lines = [x.strip() for x in text.splitlines() if x.strip()]
        ver = ""
        notes = []
        for x in lines:
            if x.split(":", 1)[0].strip() in ("نسخه", "version") and ":" in x:
                ver = co.to_ascii(x.split(":", 1)[1].strip())
            else:
                notes.append(x.lstrip("-•* ").strip())
        if not ver or not notes:
            return ctx.say("نسخه و دست‌کم یک مورد لازم است.")

        def fn(c):
            c = dict(c)
            c["changelog"] = [x for x in c.get("changelog", []) if x.get("version") != ver]
            c["changelog"].insert(0, {"version": ver, "notes": notes})
            c["changelog"] = c["changelog"][:10]
            return c
        if safe(ctx, apply_cfg, ctx, f"changelog {ver}", fn) is not None:
            ctx.say("ثبت شد.")
        return None
    if h == "mnt":
        if safe(ctx, apply_cfg, ctx, "maintenance on", lambda c: {**c, "maintenance": {"enabled": True, "message": text[:500]}}) is not None:
            config_menu(ctx)
        return None
    if h == "kill":
        return ctx.say(f"توقف اضطراری روشن شود؟ برنامه تا خاموش‌کردن دوباره کار نمی‌کند.\nپیام: {text[:500]}",
                       tg.kb([[("بله، روشن کن", "ksy")], [("نه", "ac")]]))
    if h == "def":
        try:
            v = ac.parse_default(parts[1], text)
        except ValueError as e:
            return ctx.say("مقدار درست نیست: " + str(e))
        if safe(ctx, apply_cfg, ctx, f"default {parts[1]}", lambda c: ac.set_default(c, parts[1], v)) is not None:
            defaults_menu(ctx)
        return None
    ctx.say("این جواب به سؤالی که می‌شناسم نیست.")


REF_RE = re.compile(r"#ref ([A-Za-z0-9_.-]+)\s*$")


def ref_of(msg, bot_id):
    r = msg.get("reply_to_message") or {}
    if (r.get("from") or {}).get("id") != bot_id:
        return None
    m = REF_RE.search(r.get("text") or "")
    return m.group(1) if m else None


def handle_update_message(msg, role, bot_id):
    """True when the message was an admin command or an answer."""
    chat = msg["chat"]["id"]
    user = (msg.get("from") or {}).get("id")
    ctx = Ctx(chat, user, role, msg_id=msg["message_id"])
    ref = ref_of(msg, bot_id)
    if ref and ref.split(".")[0] in ("sp", "spd") and (msg.get("audio") or msg.get("document")):
        # An audio file sent as a reply to a draft or a published song is an upload.
        return False
    if ref:
        safe_run(ctx, handle_reply, ctx, ref, msg)
        return True
    text = (msg.get("text") or "").strip()
    if text.startswith("/"):
        head, _, arg = text.partition(" ")
        cmd = head[1:].split("@", 1)[0].lower()
        safe_run(ctx, handle_command, ctx, cmd, arg.strip())
        return True
    return False


def handle_callback_query(cq, role):
    msg = cq.get("message") or {}
    chat = (msg.get("chat") or {}).get("id")
    ctx = Ctx(chat, (cq.get("from") or {}).get("id"), role, cb_msg=msg.get("message_id"), cb_id=cq["id"])
    _texts[(chat, msg.get("message_id"))] = msg.get("text") or ""
    safe_run(ctx, handle_callback, ctx, cq.get("data") or "")
    _texts.pop((chat, msg.get("message_id")), None)


def safe_run(ctx, fn, *a):
    try:
        fn(*a)
    except Exception as e:
        print(tg.clean(f"admin: {type(e).__name__}: {e}"))
        try:
            repo.reset_to_main()
        except Exception:
            pass
        ctx.say("کار انجام نشد (خطای داخلی). دوباره امتحان کن.")


def run_schedule(chat_ids):
    """Publishes scheduled songs whose time has come; tells the owners."""
    now = datetime.datetime.now(co.TEHRAN)
    cat = load_cat()
    ids = co.due(cat, now)
    if not ids:
        return []
    ctx = Ctx(None, 0, "owner")
    try:
        sync()
        c, done = co.publish_due(load_cat(), now)
        if not done:
            return []
        save_cat(c)
        commit_change(ctx, "scheduled publish " + ", ".join(done))
    except Exception as e:
        print(tg.clean(e))
        repo.reset_to_main()
        return []
    for chat in chat_ids:
        names = []
        for sid in done:
            s, _ = co.find(c, sid)
            if s:
                names.append(f"{s.get('title')} - {s.get('artist')}")
        tg.send(chat, "منتشر شد (زمان‌بندی‌شده):\n" + "\n".join(names))
    return done
