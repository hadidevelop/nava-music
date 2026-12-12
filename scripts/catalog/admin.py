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
import timepick as tp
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
COVER_FA = {"index": "فهرست کاور اویکو بیت", "wordpress": "سایت‌های موسیقی ایرانی", "wsrv": "پراکسی تصویر",
            "itunes": "iTunes", "deezer": "Deezer", "musicbrainz": "MusicBrainz", "spotify": "Spotify"}

# Callback heads only an owner may press (exact match on the part before ":").
OWNER_HEADS = {"ac", "adv", "up", "upl", "upf", "upx", "upn", "chl", "chv", "mt", "mt1", "mt0", "ks", "ks1", "ks0",
               "fl", "flt", "df", "dfs", "dfv", "dfx", "mr", "mrm", "mrt", "cv", "cvt", "ci", "ciy", "rl", "rl1", "rl2",
               "bu", "bk", "un", "uny", "ro", "roa", "sd", "sdy", "st", "mir", "pg"}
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


NAV_BACK, NAV_CANCEL = "بازگشت", "لغو"
ASK_TTL = 30 * 60
_ASK = {}      # user -> (ref, time): the question a plain message answers
_OK = {}       # token -> (user, run, time): a change waiting for "save"
_WIZ = {}      # user -> dict: a new in-app message being written


def with_nav(keyboard, back):
    """Every screen ends with Back and Cancel (Cancel returns to the menu)."""
    rows = list((keyboard or {}).get("inline_keyboard", []))
    nav = []
    if back:
        nav.append({"text": NAV_BACK, "callback_data": back})
    nav.append({"text": NAV_CANCEL, "callback_data": "x"})
    return {"inline_keyboard": rows + [nav]}


class Ctx:
    def __init__(self, chat, user, role, msg_id=None, cb_msg=None, cb_id=None):
        self.chat, self.user, self.role = chat, user, role
        self.msg_id, self.cb_msg, self.cb_id = msg_id, cb_msg, cb_id

    def show(self, text, keyboard=None, back="m", nav=True):
        """Edits the message the button was on, or sends a new one (which
        the next show then edits). Adds Back and Cancel unless nav is False."""
        if nav:
            keyboard = with_nav(keyboard, back)
        if self.cb_msg:
            tg.edit(self.chat, self.cb_msg, text, keyboard)
        else:
            r = tg.send(self.chat, text, keyboard)
            if r:
                self.cb_msg = r.get("message_id")

    def say(self, text, keyboard=None):
        tg.send(self.chat, text, keyboard)

    def ask(self, text, ref, placeholder=None, back="m", keyboard=None):
        """One question; the answer is simply the next message (or a reply
        to this one, which still works after the bot restarts)."""
        _ASK[self.user] = (ref, time.time())
        tg.send(self.chat, f"{text}\n\n#ref {ref}", with_nav(keyboard, back))


def pending_ask(user):
    got = _ASK.get(user)
    if got and time.time() - got[1] < ASK_TTL:
        return got[0]
    _ASK.pop(user, None)
    return None


def confirm(ctx, summary, run, back="m"):
    """Shows what will change and saves only after "save" is pressed."""
    tok = os.urandom(4).hex()
    _OK[tok] = (ctx.user, run, time.time())
    ctx.show(summary + "\n\nذخیره شود؟", tg.kb([[("بله، ذخیره کن", f"ok:{tok}")]]), back=back)


def run_ok(ctx, tok):
    got = _OK.pop(tok, None)
    if not got or got[0] != ctx.user or time.time() - got[2] > ASK_TTL:
        return ctx.show("این تأیید قدیمی شده و چیزی ذخیره نشد. لطفاً دوباره از منو انجام بده.")
    return got[1](ctx)


def friendly(e):
    """A plain Persian sentence for an error, never a technical one."""
    if isinstance(e, KeyError):
        return "این مورد دیگر وجود ندارد. از منو دوباره انتخاب کن."
    msg = str(e)
    if isinstance(e, ValueError) and re.search(r"[\u0600-\u06FF]", msg) and not re.search(r"[A-Za-z]{4,}", msg):
        return msg
    if isinstance(e, ValueError):
        return "این تغییر با بقیهٔ اطلاعات جور نبود و ذخیره نشد. دوباره امتحان کن، یا از «پشتیبان و بازگردانی» آخرین تغییر را برگردان."
    return "ذخیره نشد؛ احتمالاً اینترنت ربات لحظه‌ای قطع شد. یک دقیقهٔ دیگر دوباره امتحان کن."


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
        print(tg.clean(f"admin: {type(e).__name__}: {e}"))
        ctx.say("انجام نشد. " + friendly(e))
    except Exception as e:
        print(tg.clean(e))
        ctx.say("انجام نشد. " + friendly(e))
    return None


# ---- menus ----

MENU = [("add", "افزودن آهنگ"), ("sl:0", "آهنگ‌های من"), ("cu", "صفحهٔ اول برنامه"), ("ms", "پیام به کاربران"),
        ("up", "به‌روزرسانی برنامه"), ("sts", "آمار"), ("bu", "پشتیبان و بازگردانی"), ("adv", "پیشرفته")]
EDITOR_MENU = {"add", "sl:0", "cu", "ms", "sts"}
MENU_LABELS = {label: data for data, label in MENU}
MENU_LABELS["منو"] = "m"
# Typing a section name (as the old bottom buttons did) still opens it.


def menu_items(role):
    return [(d, label) for d, label in MENU if role == "owner" or d in EDITOR_MENU]


def main_menu(ctx, note=""):
    _WIZ.pop(ctx.user, None)
    _ASK.pop(ctx.user, None)
    items = menu_items(ctx.role)
    rows = [[(label, d) for d, label in items[i:i + 2]] for i in range(0, len(items), 2)]
    ctx.show((note + "\n\n" if note else "") + "منوی اویکو بیت. چه کاری انجام بدهیم؟", tg.kb(rows), nav=False)


def remove_old_keyboard(ctx, always=False):
    """Earlier versions kept the main sections as buttons at the bottom of
    the chat; this takes them away (the menu is the message itself)."""
    if always or ctx.chat not in tg.CLEARED:
        tg.send(ctx.chat, "منوی اصلی همین پیام است؛ هر وقت لازم شد /menu را بفرست.", tg.REMOVE_KEYBOARD)


def add_song_help(ctx):
    ctx.show("افزودن آهنگ\n\n"
             "۱. اگر لینک اسپاتیفای آهنگ را داری، اول همان لینک را اینجا بفرست؛ اسم، خواننده، کاور و متن آهنگ خودکار پر می‌شود.\n"
             "۲. بعد فایل صوتی آهنگ را بفرست (تا ۲۰ مگابایت). چند فایل را هم می‌شود با هم فرستاد.\n\n"
             "بدون لینک هم می‌شود: فقط فایل را بفرست؛ اسم و خواننده از خود فایل خوانده می‌شود.")


def backup_menu(ctx):
    ctx.show("پشتیبان و بازگردانی\n\n«گرفتن پشتیبان» یک فایل از فهرست آهنگ‌ها، کاورها و متن‌ها همین‌جا می‌فرستد.\n"
             "«برگرداندن آخرین تغییر» آخرین کاری را که در ربات ثبت شده برمی‌گرداند.",
             tg.kb([[("گرفتن پشتیبان", "bk")], [("برگرداندن آخرین تغییر", "un")]]))


def advanced_menu(ctx):
    ctx.show("پیشرفته (برای کارهای فنی؛ معمولاً لازم نیست)",
             tg.kb([[("قابلیت‌های برنامه", "fl"), ("حالت تعمیر", "mt")],
                    [("دسترسی‌ها", "ro"), ("وضعیت", "st")],
                    [("آینه‌ها", "mr"), ("بررسی آینه‌ها", "mir")],
                    [("منابع کاور", "cv"), ("تنظیمات پیش‌فرض", "df")],
                    [("ساخت و انتشار نسخه", "rl"), ("توقف اضطراری", "ks")]]))


TOUR = [
    "سلام! این ربات آهنگ‌ها و صفحه‌های برنامهٔ اویکو بیت را مدیریت می‌کند. همه‌چیز با دکمه است و لازم نیست چیزی حفظ کنی.",
    "افزودن آهنگ: فایل صوتی را همین‌جا بفرست. اگر اول لینک اسپاتیفای آهنگ را بفرستی، اسم، کاور و متن آهنگ خودکار پر می‌شود.",
    "آهنگ‌های من: هر آهنگ را بزن تا اسم، کاور، متن یا زمان انتشارش را عوض کنی. برای عوض کردن یک نوشته، فقط نوشتهٔ تازه را بفرست.",
    "صفحهٔ اول برنامه و پیام به کاربران: چیدمان برنامه و بنرها. هر تغییر قبل از ذخیره یک بار نشانت داده می‌شود.\n"
    "اشتباه شد؟ «پشتیبان و بازگردانی» آخرین تغییر را برمی‌گرداند. منوی اصلی هر وقت با /menu باز می‌شود.",
]


def tour(ctx, step):
    step = max(0, min(step, len(TOUR) - 1))
    head = f"راهنمای شروع ({step + 1} از {len(TOUR)})\n\n"
    if step + 1 < len(TOUR):
        kb = tg.kb([[("بعدی", f"tour:{step + 1}")], [("رد شدن از راهنما", "m")]])
    else:
        kb = tg.kb([[("شروع", "m")]])
    ctx.show(head + TOUR[step], kb, nav=False)


def help_text(role):
    lines = ["راهنمای ربات اویکو بیت", "",
             "همه‌چیز با دکمه‌هاست: /menu (یا /admin) را بزن.", "",
             "جستجو: /search و اسم آهنگ (یا فقط اسم آهنگ را بفرست). از نتیجه‌های اسپاتیفای یکی را بزن و تأیید کن؛ بعد فایل صوتی را بفرست.", "",
             "افزودن آهنگ: فایل صوتی را بفرست. اگر اول لینک اسپاتیفای آهنگ را بفرستی، اسم، خواننده، کاور و متن خودکار پر می‌شود "
             "(لینک را در توضیح خود فایل هم می‌شود نوشت). برای آهنگی که منتشر شده، لینک را در جواب پیام «منتشر شد» بفرست یا در کارت آهنگ «از اسپاتیفای» را بزن. "
             "لینک آلبوم هم می‌شود؛ بعد فایل‌های همان آلبوم را بفرست. فقط مشخصات و کاور از اسپاتیفای گرفته می‌شود، نه خود آهنگ؛ پیش‌نویس‌ها ۲۴ ساعت می‌مانند.",
             "",
             "آهنگ‌های من: آهنگ را بزن؛ برای عوض کردن اسم، خواننده، آلبوم یا متن آهنگ فقط نوشتهٔ تازه را بفرست. زمان انتشار با دکمه انتخاب می‌شود.",
             "صفحهٔ اول برنامه: قفسه‌ها، پلی‌لیست‌ها، پیشنهاد روز و ترتیب بخش‌ها.",
             "پیام به کاربران: بنر، اطلاعیه یا پنجره‌ای که یک بار باز می‌شود؛ زمان شروع و مدت با دکمه.",
             "قبل از هر ذخیره، خلاصهٔ تغییر نشانت داده می‌شود. «لغو» همیشه به منو برمی‌گردد."]
    if role == "owner":
        lines += ["به‌روزرسانی برنامه، پشتیبان و بازگردانی و بخش «پیشرفته» فقط برای مالک است.",
                  "افزودن ویرایشگر: پیشرفته > دسترسی‌ها، بعد یک پیام از او را فوروارد کن یا مخاطبش را بفرست."]
    lines += ["", "میان‌بُرها (لازم نیستند):"] + [f"/{c} - {d}" for c, d in COMMANDS if role == "owner" or c not in OWNER_COMMANDS]
    return "\n".join(lines)


# ---- songs ----

def song_state(s, where):
    if where == "hiddenItems":
        return "پنهان"
    if where == "scheduled":
        try:
            return "منتشر می‌شود در " + tp.when_text(datetime.datetime.fromisoformat(s.get("publishAt", "")))
        except ValueError:
            return "زمان‌بندی‌شده"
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
        nav.append(("صفحهٔ قبل", f"sl:{page - 1}"))
    if (page + 1) * PAGE < total and not query:
        nav.append(("صفحهٔ بعد", f"sl:{page + 1}"))
    rows.append(nav)
    rows.append([("جست‌وجو", "sq"), ("یک آلبوم کردن چند آهنگ", "alq")])
    head = f"نتیجهٔ «{query}»: {total} آهنگ" if query else f"آهنگ‌های من ({total})، تازه‌ترین اول. آهنگ را بزن."
    if not chunk:
        head += "\nچیزی پیدا نشد."
    ctx.show(head, tg.kb(rows), back="sl:0" if query else "m")


def song_card(ctx, key, note=""):
    cat = load_cat()
    s, where = co.find(cat, key)
    if s is None:
        ctx.show("این آهنگ دیگر در فهرست نیست.", back="sl:0")
        return
    k = co.short(s["id"])
    lyr = "ندارد"
    if s.get("lyricsUrl"):
        lyr = "همگام با آهنگ" if s.get("lyricsSynced") else "ساده"
    pinned = s["id"] in cat.get("pinned", [])
    featured = (cat.get("featured") or {}).get("songId") == s["id"]
    lines = [
        (note + "\n") if note else "",
        f"اسم آهنگ: {s.get('title', '')}", f"خواننده: {s.get('artist', '')}", f"آلبوم: {s.get('album') or '-'}",
        f"سبک: {s.get('genre') or '-'}", f"سال: {s.get('year') or '-'}", f"وضعیت: {song_state(s, where)}",
        f"کاور: {'دارد' if s.get('coverUrl') else 'ندارد'}", f"متن آهنگ: {lyr}",
        f"بزرگسال: {'بله' if s.get('explicit') else 'نه'}",
        f"حال‌وهوا: {co.MOOD_FA.get(s.get('mood'), 'خودکار')}",
        f"در صفحهٔ اول سنجاق شده: {'بله' if pinned else 'نه'}" + ("، پیشنهاد امروز" if featured else ""),
        "", "برای عوض کردن هر مورد، دکمه‌اش را بزن.",
    ]
    rows = [
        [("اسم آهنگ", f"se:{k}:title"), ("خواننده", f"se:{k}:artist"), ("آلبوم", f"se:{k}:album")],
        [("سبک", f"se:{k}:genre"), ("سال", f"sy:{k}")],
        [("کاور", f"scm:{k}"), ("متن آهنگ", f"sly:{k}"), ("حال‌وهوا", f"smd:{k}")],
        [("از اسپاتیفای", f"spq:{k}"), ("زمان انتشار", f"ss:{k}")],
        [("آشکار کردن" if where != "items" else "پنهان کردن", f"sh:{k}"),
         ("برداشتن علامت بزرگسال" if s.get("explicit") else "علامت بزرگسال", f"sx:{k}")],
        [("برداشتن سنجاق" if pinned else "سنجاق در صفحهٔ اول", f"sp:{k}"), ("پیشنهاد امروز", f"sf:{k}")],
        [("افزودن به قفسه یا پلی‌لیست", f"sm:{k}")],
        [("پاک کردن آهنگ", f"sd:{k}") if ctx.role == "owner" else None],
    ]
    ctx.show("\n".join(x for x in lines if x is not None), tg.kb(rows), back="sl:0")


def year_value(text):
    """A four-digit year; a Jalali year (13xx/14xx) is turned into the Gregorian one."""
    v = co.to_ascii(text).strip()
    if v in ("-", "حذف"):
        return ""
    if not re.fullmatch(r"\d{4}", v):
        raise ValueError("سال را با چهار رقم بفرست، مثلاً ۲۰۲۴ یا ۱۴۰۳.")
    y = int(v)
    if 1300 <= y <= 1500:
        y += 621
    if not 1900 <= y <= tp.now().year + 1:
        raise ValueError("این سال درست به نظر نمی‌رسد. سال انتشار آهنگ را بفرست، مثلاً ۲۰۲۴.")
    return str(y)


def ask_field(ctx, k, field):
    cat = load_cat()
    s, _ = co.find(cat, k)
    if s is None:
        return song_card(ctx, k)
    label = {"title": "اسم آهنگ", "artist": "نام خواننده", "album": "نام آلبوم", "genre": "سبک"}[field]
    now_v = s.get(field) or "-"
    extra = tg.kb([[("خالی کردن", f"sev:{k}:{field}")]]) if field in ("album", "genre") else None
    ctx.ask(f"{label} تازه را بفرست.\nالان: {now_v}", f"e.{field}.{k}", back=f"s:{k}", keyboard=extra)


def ask_year(ctx, k):
    y = tp.now().year
    years = [str(y - i) for i in range(8)]
    rows = [[(tp.fa(x), f"syv:{k}:{x}") for x in years[i:i + 4]] for i in (0, 4)]
    rows.append([("قدیمی‌تر (بنویس)", f"syt:{k}"), ("خالی کردن", f"syv:{k}:-")])
    ctx.show("سال انتشار آهنگ را انتخاب کن:", tg.kb(rows), back=f"s:{k}")


def song_edit_reply(ctx, key, field, text):
    cat = load_cat()
    s, _ = co.find(cat, key)
    if s is None:
        return ctx.say("این آهنگ دیگر در فهرست نیست. از «آهنگ‌های من» دوباره انتخاب کن.")
    text = text.strip()
    if field == "year":
        try:
            text = year_value(text)
        except ValueError as e:
            return ctx.ask(str(e), f"e.year.{key}", back=f"s:{key}")
    value = "" if text in ("-", "حذف") else text
    if not value and field in ("title", "artist"):
        return ctx.ask("این مورد نمی‌تواند خالی باشد. لطفاً یک نام بفرست.", f"e.{field}.{key}", back=f"s:{key}")
    label = co.EDITABLE[field]
    old = s.get(field) or "-"

    def run(c2):
        if safe(c2, apply_cat, c2, f"{label} of {s['id']}", lambda c: co.edit_field(c, s["id"], field, value)) is not None:
            song_card(c2, key, "ذخیره شد.")
    ctx.cb_msg = None
    confirm(ctx, f"«{s.get('title')}»\n{label}: {old}\nمی‌شود: {value or 'خالی'}", run, back=f"s:{key}")


def save_media(ctx, key, field, src_path, ext, desc, ask_first=True):
    """Puts a new cover or lyrics file in catalog/media and points the song at it."""
    cat = load_cat()
    s, _ = co.find(cat, key)
    if s is None:
        return ctx.say("این آهنگ دیگر در فهرست نیست. از «آهنگ‌های من» دوباره انتخاب کن.")
    sid = s["id"]
    rel = co.media_name(sid, ext)
    old = s.get(field, "")
    dst = co.media_path(ROOT, rel)

    def fn(c):
        import shutil
        os.makedirs(os.path.dirname(dst), exist_ok=True)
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

    def run(c2):
        if safe(c2, apply_cat, c2, f"{desc} of {sid}", fn, [sid]) is not None:
            c2.cb_msg = None
            song_card(c2, key, "ذخیره شد.")
    if not ask_first:
        return run(ctx)
    if field == "lyricsUrl":
        with open(src_path, encoding="utf-8") as h:
            text = h.read()
        kind = "همگام با آهنگ" if co.lrc_kind(text) == "synced" else "ساده"
        summary = f"متن تازه برای «{s.get('title')}» ({kind}):\n" + "\n".join("  " + x for x in ly.first_lines(text, 4))
    else:
        summary = f"کاور تازه برای «{s.get('title')}»."
    ctx.cb_msg = None
    confirm(ctx, summary, run, back=f"s:{key}")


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

    def run(c2):
        if safe(c2, apply_cat, c2, f"{desc} of {s['id']}", fn) is not None:
            song_card(c2, key, "پاک شد.")
    what = "کاور" if field == "coverUrl" else "متن آهنگ"
    confirm(ctx, f"{what} «{s.get('title')}» پاک شود؟", run, back=f"s:{key}")


def cover_menu(ctx, k):
    cat = load_cat()
    s, _ = co.find(cat, k)
    if s is None:
        return song_card(ctx, k)
    rows = [[("فرستادن عکس", f"scr:{k}")], [("پیدا کردن کاور در اینترنت", f"sco:{k}")]]
    if s.get("coverUrl"):
        rows.append([("پاک کردن کاور", f"scx:{k}")])
    ctx.show(f"کاور «{s.get('title')}»: {'دارد' if s.get('coverUrl') else 'ندارد'}\nچه کنیم؟", tg.kb(rows), back=f"s:{k}")


def mood_menu(ctx, k):
    """The song's mood for the app's mood mixes: one of five, or automatic."""
    s, _ = co.find(load_cat(), k)
    if s is None:
        return song_card(ctx, k)
    now = s.get("mood")
    keys = list(co.MOOD_FA)
    rows = [[(("✓ " if now == m else "") + co.MOOD_FA[m], f"smv:{k}:{m}") for m in keys[i:i + 3]] for i in (0, 3)]
    rows.append([(("✓ " if not now else "") + "خودکار", f"smv:{k}:-")])
    ctx.show(f"حال‌وهوای «{s.get('title')}» در میکس‌های برنامه:\n"
             "«خودکار» یعنی برنامه خودش از اسم و سبک آهنگ تشخیص می‌دهد.", tg.kb(rows), back=f"s:{k}")


def mood_set(ctx, k, m):
    s, _ = co.find(load_cat(), k)
    if s is None:
        return song_card(ctx, k)
    if m != "-" and m not in co.MOOD_FA:
        return mood_menu(ctx, k)
    if (s.get("mood") or "-") == m:
        return song_card(ctx, k, "تغییری نبود.")
    sid, t = s["id"], s.get("title")
    if m == "-":
        fn, desc, summary = (lambda c: co.clear_mood(c, sid)), "mood of " + sid + ": auto", f"حال‌وهوای «{t}» خودکار شود."
    else:
        fn, desc, summary = (lambda c: co.set_mood(c, sid, m)), f"mood of {sid}: {m}", f"حال‌وهوای «{t}»: {co.MOOD_FA[m]}"

    def run(c2):
        if safe(c2, apply_cat, c2, desc, fn) is not None:
            song_card(c2, k, "ذخیره شد.")
    confirm(ctx, summary, run, back=f"s:{k}")


def lyrics_menu(ctx, k):
    cat = load_cat()
    s, _ = co.find(cat, k)
    if s is None:
        return song_card(ctx, k)
    rows = [[("پاک کردن متن", f"slx:{k}")]] if s.get("lyricsUrl") else None
    ctx.ask("متن آهنگ را همین‌جا بچسبان و بفرست، یا فایل متن (.lrc یا .txt) را بفرست.\n"
            "اگر متن زمان‌دار باشد، در برنامه همراه آهنگ پیش می‌رود.", f"lyr.{k}", back=f"s:{k}",
            keyboard=tg.kb(rows) if rows else None)


def online_cover(ctx, key):
    import telegram_bot as tb
    cat = load_cat()
    s, _ = co.find(cat, key)
    if s is None:
        return
    tmp = tempfile.mkdtemp()
    p = tb.online_cover(s.get("artist", ""), s.get("title", ""), os.path.join(tmp, "online.jpg"))
    if not p:
        return ctx.show("کاور مطمئنی برای همین آهنگ در اینترنت پیدا نشد. می‌توانی خودت عکس کاور را بفرستی.",
                        tg.kb([[("فرستادن عکس", f"scr:{key}")]]), back=f"s:{key}")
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
                    [("انتخاب بخش‌ها", f"spf:{k}:{data['id']}:{si.mask_hex(si.ALL)}")]]), back=f"s:{k}")


def spotify_choose(ctx, k, tid, mask):
    rows = []
    for i, (part, label) in enumerate(si.PARTS):
        on = bool(mask >> i & 1)
        rows.append([(("✓ " if on else "") + label, f"spf:{k}:{tid}:{si.mask_hex(mask ^ (1 << i))}")])
    rows.append([("اعمال انتخاب‌شده‌ها", f"spy:{k}:{tid}:{si.mask_hex(mask)}")])
    ctx.show("کدام بخش‌ها از اسپاتیفای گرفته شود؟ (زدن هر کدام انتخاب یا برداشتنش است)", tg.kb(rows), back=f"s:{k}")


def spotify_apply(ctx, key, tid, mask):
    cat = load_cat()
    s, _ = co.find(cat, key)
    if s is None:
        return ctx.show("این آهنگ دیگر در فهرست نیست.", back="sl:0")
    if not mask:
        return tg.answer(ctx.cb_id, "هیچ بخشی انتخاب نشده.")
    ctx.show("در حال گرفتن اطلاعات، کاور و متن…", nav=False)
    info = sp.track(tid)
    if not info.get("title"):
        return ctx.show("اطلاعات این آهنگ از اسپاتیفای خوانده نشد. چند دقیقهٔ دیگر دوباره امتحان کن.", back=f"s:{key}")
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
    rows.append([("قفسهٔ تازه", "ln:s"), ("پلی‌لیست تازه", "ln:p")])
    ctx.show(f"«{s.get('title')}» در کدام قفسه یا پلی‌لیست باشد؟ (زدن هر کدام اضافه یا برش می‌دارد)", tg.kb(rows), back=f"s:{k}")


def spotify_draft_cancel(ctx, did):
    sync()
    d = si.load_drafts()
    if did not in d["drafts"] or d["drafts"][did].get("user") != rl.key_of(ctx.user, SECRET):
        return ctx.show("این پیش‌نویس دیگر نیست (لغو شده یا ۲۴ ساعتش گذشته).")
    d["drafts"].pop(did)
    si.save_drafts(d)
    try:
        si.commit_drafts("bot: Spotify draft cancelled")
    except Exception as e:
        print(tg.clean(e))
        repo.reset_to_main()
        return ctx.show("لغو ذخیره نشد. یک دقیقهٔ دیگر دوباره بزن.")
    ctx.show("پیش‌نویس لغو شد.")


# ---- album grouping (a checklist kept in the message itself) ----

def album_picker(ctx, name, checked=(), page=0):
    cat = load_cat()
    songs = cat.get("items", [])[::-1]
    chunk = songs[page * 10:(page + 1) * 10]
    rows = [[(("✓ " if co.short(s["id"]) in checked else "") + f"{s.get('title')} - {s.get('artist')}"[:55], f"alt:{co.short(s['id'])}:{page}")] for s in chunk]
    nav = []
    if page > 0:
        nav.append(("صفحهٔ قبل", f"alp:{page - 1}"))
    if (page + 1) * 10 < len(songs):
        nav.append(("صفحهٔ بعد", f"alp:{page + 1}"))
    rows += [nav, [("ثبت آلبوم", "ald")]]
    text = (f"آلبوم: {name}\nآهنگ‌های این آلبوم را بزن، بعد «ثبت آلبوم».\nانتخاب‌شده: {len(checked)} آهنگ"
            f"\n\n#sel {' '.join(sorted(checked))}")
    ctx.show(text, tg.kb(rows), back="sl:0")


def album_state(text):
    m = re.search(r"آلبوم: (.+)", text or "")
    sel = re.search(r"#sel ?(.*)", text or "")
    picked = set(x for x in (sel.group(1).split() if sel else []) if re.fullmatch(r"[0-9a-f]{10}", x))
    return (m.group(1).strip() if m else ""), picked


# ---- curation ----

def curation_menu(ctx):
    cat = load_cat()
    f = cat.get("featured") or {}
    fs, _ = co.find(cat, f.get("songId")) if f.get("songId") else (None, None)
    text = ("صفحهٔ اول برنامه\n"
            f"پیشنهاد امروز: {fs.get('title') + ' - ' + fs.get('artist') if fs else '-'}\n"
            f"خوانندهٔ روز: {f.get('artist') or '-'}\n"
            f"سنجاق‌شده‌ها: {len(cat.get('pinned', []))}")
    ctx.show(text, tg.kb([
        [("قفسه‌ها", "lsl:s"), ("پلی‌لیست‌ها", "lsl:p")],
        [("خوانندهٔ روز", "ar:0"), ("برداشتن پیشنهاد روز", "fx")],
        [("ترتیب و روشن/خاموش بخش‌ها", "ho"), ("صفحهٔ خواننده‌ها", "ar:0")],
    ]))


def list_index(ctx, kind):
    cat = load_cat()
    rows = [[(f"{x.get('title')} ({len(x.get('items', []))})"[:50], f"l:{kind}:{co.short(x['id'])}")]
            for x in cat.get(LIST_KEY[kind], []) if x.get("id") not in co.RESERVED_SECTIONS]
    rows.append([(f"{LIST_FA[kind]} تازه", f"ln:{kind}")])
    ctx.show(f"{'قفسه‌ها (به همین ترتیب در صفحهٔ اول)' if kind == 's' else 'پلی‌لیست‌ها'}", tg.kb(rows), back="cu")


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
        [("پاک کردن", f"ld:{kind}:{lk}")],
    ]
    ctx.show("\n".join(l for l in lines if l), tg.kb(rows), back=f"lsl:{kind}")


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
        nav.append(("صفحهٔ قبل", f"li:{kind}:{lk}:{page - 1}"))
    if (page + 1) * 10 < len(songs):
        nav.append(("صفحهٔ بعد", f"li:{kind}:{lk}:{page + 1}"))
    rows += [nav, [("تمام", f"l:{kind}:{lk}")]]
    ctx.show(f"آهنگ‌های «{x.get('title')}» (زدن هر آهنگ آن را اضافه یا برش می‌دارد)", tg.kb(rows), back=f"l:{kind}:{lk}")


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
    ctx.show(f"ترتیب آهنگ‌های «{x.get('title')}» (با ↑ و ↓ جابه‌جا کن)", tg.kb(rows), back=f"l:{kind}:{lk}")


def section_playlists(ctx, lk):
    cat = load_cat()
    x = co.find_list(cat, "sections", lk)
    if x is None:
        return
    rows = [[(("✓ " if p["id"] in x.get("playlists", []) else "") + p.get("title", "")[:50], f"lpt:{lk}:{co.short(p['id'])}")] for p in cat.get("playlists", [])]
    rows.append([("تمام", f"l:s:{lk}")])
    ctx.show(f"پلی‌لیست‌هایی که در قفسهٔ «{x.get('title')}» دیده شوند", tg.kb(rows), back=f"l:s:{lk}")


def home_order(ctx):
    cfg = ac.load()
    order = ac.home_order(cfg)
    rows = [[((f"{i + 1}. {ac.HOME_TITLES[s]}") + ("" if ac.flag(cfg, 'home.' + s) else " (خاموش)"), f"hot:{s}"), ("↑", f"hom:{s}:u"), ("↓", f"hom:{s}:d")] for i, s in enumerate(order)]
    ctx.show("بخش‌های صفحهٔ اول برنامه به همین ترتیب. با ↑ و ↓ جابه‌جا کن؛ زدن نام هر بخش روشن یا خاموشش می‌کند.", tg.kb(rows), back="cu")


def artist_list(ctx, page):
    cat = load_cat()
    names = co.artists(cat)
    chunk = names[page * PAGE:(page + 1) * PAGE]
    known = {a.get("name"): a for a in cat.get("artists", [])}
    rows = [[((("✓ " if n in known else "") + n)[:50], f"a:{co.short(n)}")] for n in chunk]
    nav = []
    if page > 0:
        nav.append(("صفحهٔ قبل", f"ar:{page - 1}"))
    if (page + 1) * PAGE < len(names):
        nav.append(("صفحهٔ بعد", f"ar:{page + 1}"))
    rows += [nav]
    ctx.show("خواننده‌ها (✓ یعنی بیوگرافی یا عکس دارد). خواننده را بزن.", tg.kb(rows), back="cu")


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
        [("بیوگرافی", f"abio:{ak}"), ("عکس", f"aph:{ak}"), ("پاک کردن عکس", f"aphx:{ak}") if a.get("photoUrl") else None],
        [("خوانندهٔ روز شود", f"afd:{ak}")],
    ]), back="ar:0")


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


# ---- choosing a time with buttons (Tehran, Jalali dates) ----

TIME_BACK = {"ss": lambda a: f"s:{a}", "mg": lambda a: "ms"}
TIME_TITLE = {"ss": "این آهنگ کی در برنامه دیده شود؟", "mg": "پیام از کی نشان داده شود؟"}


def time_picker(ctx, pp, a):
    rows = [[(label, f"tq:{pp}:{a}:{code}")] for label, code in tp.quick_options()]
    ctx.show(TIME_TITLE[pp] + " (به وقت تهران)", tg.kb(rows), back=TIME_BACK[pp](a))


def time_calendar(ctx, pp, a, page=0):
    ds = tp.days()
    per = 16
    chunk = ds[page * per:(page + 1) * per]
    rows = [[(tp.day_label(d, ds[0]), f"td:{pp}:{a}:{tp.ymd(d)}") for d in chunk[i:i + 2]] for i in range(0, len(chunk), 2)]
    nav = []
    if page > 0:
        nav.append(("روزهای قبل", f"tc:{pp}:{a}:{page - 1}"))
    if (page + 1) * per < len(ds):
        nav.append(("روزهای بعد", f"tc:{pp}:{a}:{page + 1}"))
    rows.append(nav)
    ctx.show("کدام روز؟", tg.kb(rows), back=f"tp:{pp}:{a}")


def time_hours(ctx, pp, a, day):
    hs = tp.hours(day)
    if not hs:
        return time_calendar(ctx, pp, a)
    rows = [[(tp.fa(f"{h:02d}"), f"th:{pp}:{a}:{tp.ymd(day)}{h:02d}") for h in hs[i:i + 6]] for i in range(0, len(hs), 6)]
    ctx.show(f"{tp.day_label(day, tp.now().date())}، چه ساعتی؟", tg.kb(rows), back=f"tc:{pp}:{a}:0")


def time_minutes(ctx, pp, a, day, hour):
    ms = tp.minutes(day, hour)
    if not ms:
        return time_hours(ctx, pp, a, day)
    rows = [[(tp.fa(f"{hour:02d}:{m:02d}"), f"tt:{pp}:{a}:{tp.ymd(day)}{hour:02d}{m:02d}") for m in ms]]
    ctx.show(f"{tp.day_label(day, tp.now().date())}، ساعت {tp.fa(hour)} و چند دقیقه؟", tg.kb(rows), back=f"td:{pp}:{a}:{tp.ymd(day)}")


def time_done(ctx, pp, a, when):
    if when < tp.now() - datetime.timedelta(minutes=1):
        ctx.say("این زمان گذشته است. زمان دیگری انتخاب کن.")
        return time_picker(ctx, pp, a)
    if pp == "ss":
        cat = load_cat()
        s, where = co.find(cat, a)
        if s is None:
            return song_list(ctx)
        if when <= tp.now():
            def run(c2):
                if safe(c2, apply_cat, c2, "show " + s["id"], lambda c: co.hide(c, s["id"], False)) is not None:
                    song_card(c2, a, "ذخیره شد؛ آهنگ در برنامه دیده می‌شود.")
            return confirm(ctx, f"«{s.get('title')}» همین حالا در برنامه دیده شود.", run, back=f"s:{a}")

        def run(c2):
            if safe(c2, apply_cat, c2, f"schedule {s['id']} {when.isoformat(timespec='minutes')}", lambda c: co.schedule(c, s["id"], when)) is not None:
                song_card(c2, a, "زمان‌بندی شد.")
        return confirm(ctx, f"«{s.get('title')}» تا {tp.when_text(when)} پنهان می‌ماند و بعد خودکار منتشر می‌شود.", run, back=f"s:{a}")
    if pp == "mg":
        w = wizard(ctx)
        if w is None:
            return None
        w["start"] = when
        rows = [[(label, f"mwd:{code}")] for label, code, _ in tp.DURATIONS]
        return ctx.show(f"شروع: {tp.when_text(when)}\nتا کی نشان داده شود؟", tg.kb(rows), back="tp:mg:0")
    return None


# ---- in-app messages ----

def messages_menu(ctx):
    cfg = ac.load()
    rows = []
    for m in cfg.get("messages", []):
        rows.append([(f"{KIND_FA.get(m.get('kind'), m.get('kind'))}: {m.get('title') or m.get('body', '')}"[:50], f"mv:{m['id']}")])
    rows.append([("پیام تازه", "mn")])
    ctx.show("پیام به کاربران\nپیام‌هایی که الان در برنامه هستند (بزن تا ببینی یا پاک کنی):" if cfg.get("messages") else
             "پیام به کاربران\nالان پیامی در برنامه نیست.", tg.kb(rows))


KIND_HELP = {"banner": "بنر: نوار کوچک بالای صفحهٔ اول", "announcement": "اطلاعیه: کارت در صفحهٔ اول",
             "popup": "پنجره: یک بار هنگام باز کردن برنامه دیده می‌شود"}


def wizard(ctx):
    w = _WIZ.get(ctx.user)
    if w is None:
        ctx.show("این کار نیمه‌کاره ماند (ربات در این فاصله دوباره راه افتاد). لطفاً از «پیام به کاربران» دوباره شروع کن.", back="ms")
    return w


def wiz_link(ctx):
    ctx.show("پیام دکمه یا لینک داشته باشد؟", tg.kb([[("بدون لینک", "mwl0")], [("لینک به یک آهنگ", "mwls:0")],
                                                     [("لینک یک سایت", "mwlu")]]), back="ms")


def wiz_summary(ctx):
    w = wizard(ctx)
    if w is None:
        return None
    m = {"id": "m" + os.urandom(4).hex(), "kind": w["kind"]}
    for k in ("title", "body", "link"):
        if w.get(k):
            m[k] = w[k]
    if w.get("link"):
        m["linkText"] = "باز کردن" if w["link"].startswith("https://") else "پخش آهنگ"
    m["start"] = w["start"].isoformat(timespec="minutes")
    if w.get("end"):
        m["end"] = w["end"].isoformat(timespec="minutes")
    errs = ac.validate({**ac.default(), "messages": [m]})
    if errs:
        _WIZ.pop(ctx.user, None)
        return ctx.show("این پیام درست ساخته نشد. لطفاً از «پیام تازه» دوباره شروع کن.", back="ms")
    link = w.get("link_label") or "-"
    summary = "\n".join([KIND_HELP[w["kind"]], f"عنوان: {w.get('title') or '-'}", f"متن: {w.get('body') or '-'}",
                         f"لینک: {link}", f"از: {tp.when_text(w['start'])}",
                         f"تا: {tp.when_text(w['end']) if w.get('end') else 'تا وقتی خاموشش کنی'}"])

    def run(c2):
        _WIZ.pop(c2.user, None)
        if safe(c2, apply_cfg, c2, f"new {m['kind']} {m['id']}", lambda c: ac.upsert_message(c, m)) is not None:
            c2.cb_msg = None
            messages_menu(c2)
    confirm(ctx, summary, run, back="ms")


def message_view(ctx, mid):
    cfg = ac.load()
    m = next((x for x in cfg["messages"] if x["id"] == mid), None)
    if not m:
        return messages_menu(ctx)

    def t(v):
        try:
            return tp.when_text(datetime.datetime.fromisoformat(v)) if v else "-"
        except ValueError:
            return v
    lines = [KIND_HELP.get(m["kind"], m["kind"]), f"عنوان: {m.get('title', '-')}", f"متن: {m.get('body', '-')}",
             f"لینک: {'دارد' if m.get('link') else 'ندارد'}", f"از: {t(m.get('start'))}", f"تا: {t(m.get('end')) if m.get('end') else 'تا وقتی خاموشش کنی'}"]
    ctx.show("\n".join(lines), tg.kb([[("پاک کردن این پیام", f"mx:{m['id']}")]]), back="ms")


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

def update_menu(ctx):
    cfg = ac.load()
    up = cfg["update"]
    state = "خاموش" if not up.get("latestVersionCode") else (
        "اجباری" if up.get("minVersionCode") and up.get("minVersionCode") >= up.get("latestVersionCode") else "پیشنهادی")
    text = "\n".join([
        "به‌روزرسانی برنامه",
        f"نسخه‌ای که به کاربران پیشنهاد می‌شود: {up.get('latestVersionName') or 'هیچ'}",
        f"حالت: {state}",
        "",
        "«پیشنهاد آخرین نسخه» آخرین نسخهٔ منتشرشده را به کاربران پیشنهاد می‌کند.",
        "«اجباری» یعنی کاربرِ نسخهٔ قدیمی تا به‌روزرسانی نکند نمی‌تواند از برنامه استفاده کند.",
    ])
    ctx.show(text, tg.kb([
        [("پیشنهاد آخرین نسخه", "upl")],
        [("اجباری کن", "upf"), ("اجباری نباشد", "upx")],
        [("خاموش کردن پیشنهاد", "upn")],
        [("تازه‌های نسخه (متن برای کاربران)", "chl")],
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


FLAG_HELP = "روشن یعنی این قسمت در برنامه هست. زدن هر کدام روشن یا خاموشش می‌کند (قبلش می‌پرسم)."


def flags_menu(ctx):
    cfg = ac.load()
    rows = [[(("روشن: " if ac.flag(cfg, n) else "خاموش: ") + desc, f"flt:{n}")] for n, desc in ac.FLAGS.items()]
    ctx.show("قابلیت‌های برنامه\n" + FLAG_HELP, tg.kb(rows), back="adv")


DEFAULT_FA = {"theme": "رنگ برنامه", "language": "زبان", "artColors": "رنگ از کاور", "haptics": "لرزش دکمه‌ها",
              "onlineCovers": "کاور آنلاین", "reduceMotion": "حرکت کمتر", "crossfadeSec": "محو شدن بین آهنگ‌ها (ثانیه)",
              "minDurationSec": "کوتاه‌ترین فایل قابل نمایش (ثانیه)"}
VALUE_FA = {"DARK": "تیره", "LIGHT": "روشن", "SYSTEM": "مثل گوشی", "FA": "فارسی", "EN": "انگلیسی", True: "روشن", False: "خاموش"}
INT_CHOICES = {"crossfadeSec": [0, 2, 4, 6, 8, 10, 12], "minDurationSec": [0, 15, 30, 45, 60, 90, 120]}


def default_choices(name):
    kind, arg = ac.DEFAULTS[name]
    if kind == "bool":
        return [True, False]
    if kind == "enum":
        return list(arg)
    return [n for n in INT_CHOICES.get(name, list(range(arg[0], arg[1] + 1))) if arg[0] <= n <= arg[1]]


def value_fa(v):
    return VALUE_FA.get(v, tp.fa(v)) if not isinstance(v, bool) else VALUE_FA[v]


def defaults_menu(ctx):
    cfg = ac.load()
    d = cfg.get("defaults", {})
    rows = [[(f"{DEFAULT_FA.get(n, n)}: {value_fa(d[n]) if n in d else 'دست‌نخورده'}", f"dfs:{n}")] for n in ac.DEFAULTS]
    ctx.show("تنظیمات پیش‌فرض (فقط برای کسانی که خودشان آن را عوض نکرده‌اند). یکی را بزن.", tg.kb(rows), back="adv")


def default_pick(ctx, name):
    ch = default_choices(name)
    rows = [[(value_fa(v), f"dfv:{name}:{i}") for i, v in enumerate(ch[j:j + 4], j)] for j in range(0, len(ch), 4)]
    rows.append([("برگشت به حالت معمول برنامه", f"dfx:{name}")])
    ctx.show(f"{DEFAULT_FA.get(name, name)}: کدام؟", tg.kb(rows), back="df")


def mirrors_menu(ctx):
    cfg = ac.load()
    dis = set(cfg["mirrors"].get("disabled", []))
    rows = []
    for i, m in enumerate(ac.mirror_order(cfg)):
        rows.append([(f"{i + 1}. {MIRROR_FA[m]}" + (" (خاموش)" if m in dis else ""), f"mrt:{m}"), ("↑", f"mrm:{m}:u"), ("↓", f"mrm:{m}:d")])
    ctx.show("ترتیب آینه‌ها برای خواندن فهرست و فایل‌ها. زدن نام، آن را خاموش/روشن می‌کند (GitHub همیشه روشن می‌ماند).", tg.kb(rows), back="adv")


def covers_menu(ctx):
    cfg = ac.load()
    dis = set(cfg["coverSources"].get("disabled", []))
    rows = [[(("خاموش: " if s in dis else "روشن: ") + COVER_FA[s], f"cvt:{s}")] for s in ac.COVER_SOURCES]
    ctx.show("منابع کاور برای آهنگ‌های روی گوشی", tg.kb(rows), back="adv")


def maintenance_menu(ctx):
    cfg = ac.load()
    on = cfg["maintenance"].get("enabled")
    rows = [[("خاموش کردن", "mt0")]] if on else [[("روشن کردن", "mt1")]]
    ctx.show(f"حالت تعمیر: {'روشن' if on else 'خاموش'}\n{cfg['maintenance'].get('message', '')}\n\n"
             "وقتی روشن است، برنامه پیام تو را نشان می‌دهد و آهنگ‌های روی گوشی همچنان پخش می‌شوند.", tg.kb(rows), back="adv")


def kill_menu(ctx):
    cfg = ac.load()
    on = cfg["killSwitch"].get("enabled")
    rows = [[("خاموش کردن", "ks0")]] if on else [[("روشن کردن", "ks1")]]
    ctx.show("توقف اضطراری: برنامه فقط یک پیام نشان می‌دهد و هیچ چیز دیگری باز نمی‌شود.\nوضعیت: " + ("روشن" if on else "خاموش"),
             tg.kb(rows), back="adv")


def changelog_versions():
    out = []
    try:
        name, _ = gh.app_version_at(gh.branch_sha("main"))
        if name:
            out.append(name)
    except Exception as e:
        print(tg.clean(e))
    try:
        r = gh.latest_release()
        if r and r["tag_name"].lstrip("v") not in out:
            out.append(r["tag_name"].lstrip("v"))
    except Exception as e:
        print(tg.clean(e))
    return out


def changelog_menu(ctx):
    vers = changelog_versions()
    if not vers:
        return ctx.show("نسخه‌ای پیدا نشد. چند دقیقهٔ دیگر دوباره امتحان کن.", back="up")
    rows = [[(f"نسخهٔ {tp.fa(v)}", f"chv:{v}")] for v in vers]
    ctx.show("تازه‌های کدام نسخه را می‌نویسی؟", tg.kb(rows), back="up")


# ---- ops ----

def status(ctx):
    ctx.show("در حال بررسی…", nav=False)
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
    ctx.show("\n".join(lines), tg.kb([[("دوباره", "st")]]), back="adv")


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
    ctx.show("در حال بررسی آینه‌ها…", nav=False)
    local = load_cat().get("serial", 0)
    cfg_local = ac.load().get("serial", 0)
    lines = [f"آخرین فهرست: {local}، آخرین تنظیمات برنامه: {cfg_local}"]
    cfgs = {n: s for n, s, _ in gh.mirror_serials("catalog/app-config.json")}
    for name, serial, err in gh.mirror_serials():
        ok = "به‌روز" if serial == local else ("قدیمی" if serial is not None else "در دسترس نیست")
        lines.append(f"{MIRROR_FA.get(name, name)}: فهرست {serial if serial is not None else '-'} ({ok})، تنظیمات {cfgs.get(name) if cfgs.get(name) is not None else '-'}")
    lines.append("برنامه هر بار تازه‌ترین نسخه را از بین آینه‌ها برمی‌دارد.")
    ctx.show("\n".join(lines), tg.kb([[("پاک کردن کش jsDelivr", "pg")]]), back="adv")


def stats(ctx):
    ctx.show("در حال خواندن آمار…", nav=False)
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
    ctx.show("\n".join(lines))


def release_info(ctx):
    ctx.show("در حال بررسی…", nav=False)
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
    ctx.show("\n".join(lines), tg.kb([[("اجرای CI روی main", "ci")], [("انتشار نسخه از main", "rl1")]]), back="adv")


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
    ctx.show("در حال بررسی شرط‌های انتشار…", nav=False)
    sha = gh.branch_sha("main")
    tag, probs = release_gate(sha)
    if probs:
        return ctx.show("انتشار ممکن نیست:\n" + "\n".join("- " + p for p in probs), back="rl")
    exp = int(time.time()) + 300
    tok = release_token(sha[:12], exp)
    ctx.show(f"انتشار {tag} از commit {sha[:7]}\nCI سبز است. ساخت با کلید امضای انتشار انجام می‌شود (بدون کلید، انتشار شکست می‌خورد).\n"
             "برای انتشار، تا ۵ دقیقه «تأیید نهایی» را بزن.",
             tg.kb([[("تأیید نهایی انتشار", f"rl2:{sha[:12]}:{exp}:{tok}")]]), back="rl")


def release_step2(ctx, sha12, exp, tok):
    if not hmac.compare_digest(tok, release_token(sha12, int(exp))) or time.time() > int(exp):
        return ctx.show("این تأیید منقضی شده؛ دوباره از «ساخت و انتشار نسخه» شروع کن.", back="rl")
    sha = gh.branch_sha("main")
    if not sha.startswith(sha12):
        return ctx.show("main در این فاصله عوض شده؛ دوباره بررسی کن.", back="rl")
    tag, probs = release_gate(sha)
    if probs:
        return ctx.show("انتشار ممکن نیست:\n" + "\n".join("- " + p for p in probs), back="rl")
    gh.create_tag(tag, sha)
    gh.dispatch("release.yml", ref=tag)
    gh.audit(f"[{who(ctx)}] release {tag} at {sha[:7]} started")
    ctx.show(f"ساخت انتشار {tag} شروع شد. نتیجه در Actions > Release build دیده می‌شود.", back="adv")


def backup(ctx):
    ctx.show("در حال ساختن پشتیبان…", back="bu")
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
        tg.send_document(ctx.chat, path, f"پشتیبان فهرست اویکو بیت (json، کاورها، متن‌ها). {skipped} فایل صوتی داخلش نیست؛ آن‌ها در مخزن GitHub هستند.")
        gh.audit(f"[{who(ctx)}] catalog backup sent")
    except Exception as e:
        ctx.say("فرستادن پشتیبان ممکن نشد: " + tg.clean(e)[:200])


def undo_ask(ctx):
    sync()
    try:
        cid, subject, files, _ = repo.plan_undo()
    except ValueError as e:
        return ctx.show(str(e), back="bu")
    ctx.show(f"آخرین تغییر: {change_name(subject)}\nبرگردانده شود؟", tg.kb([[("بله، برگردان", f"uny:{cid}")]]), back="bu")


def undo_do(ctx, cid):
    sync()
    try:
        c, subject, files, base = repo.plan_undo()
        if c != cid:
            return ctx.show("در این فاصله تغییر دیگری ثبت شد؛ دوباره «برگرداندن آخرین تغییر» را بزن.", back="bu")
        repo.apply_undo(c, subject, files, base)
    except ValueError as e:
        return ctx.show(str(e), back="bu")
    except Exception as e:
        print(tg.clean(e))
        repo.reset_to_main()
        return ctx.show("برگرداندن ذخیره نشد؛ یک دقیقهٔ دیگر دوباره امتحان کن.", back="bu")
    gh.purge(["catalog/catalog.json", "catalog/app-config.json", "catalog/covers-index.json"])
    gh.audit(f"[{who(ctx)}] undo: {subject}")
    ctx.show(f"برگردانده شد: {change_name(subject)}", back="bu")


def change_name(subject):
    for pre in ("admin: ", "catalog: ", "bot: "):
        if subject.startswith(pre):
            return subject[len(pre):]
    return subject


def roles_menu(ctx):
    d = rl.load()
    counts = {}
    for v in d["members"].values():
        counts[v] = counts.get(v, 0) + 1
    ctx.show("\n".join([
        "دسترسی‌ها",
        f"مالک‌های اصلی: {tp.fa(len(ALLOWED))}",
        f"مالک‌های دیگر: {tp.fa(counts.get('owner', 0))}، ویرایشگرها: {tp.fa(counts.get('editor', 0))}",
        "",
        "ویرایشگر می‌تواند آهنگ، صفحهٔ اول و پیام‌ها را عوض کند؛ مالک همه‌کار.",
    ]), tg.kb([[("افزودن ویرایشگر", "roa:editor"), ("افزودن مالک", "roa:owner")],
               [("برداشتن دسترسی کسی", "roa:none")]]), back="adv")


ROLE_ASK = ("یک پیام از او را همین‌جا فوروارد کن، یا شماره‌اش را بفرست (سنجاق > Contact).\n"
            "او باید قبلاً یک بار به این ربات پیام داده باشد.")


def person_of(msg):
    """(id, name, problem) of the person in a forwarded message or a shared contact."""
    c = msg.get("contact")
    if c:
        if c.get("user_id"):
            return int(c["user_id"]), (c.get("first_name") or "").strip(), None
        return None, None, "این شماره در تلگرام پیدا نشد. یک پیام از خودش را فوروارد کن."
    o = msg.get("forward_origin") or {}
    u = o.get("sender_user") or msg.get("forward_from")
    if u and u.get("id"):
        if u.get("is_bot"):
            return None, None, "این پیام از یک ربات است. پیامی از خود آن شخص فوروارد کن."
        return int(u["id"]), (u.get("first_name") or "").strip(), None
    if o.get("type") == "hidden_user" or msg.get("forward_sender_name"):
        return None, None, "او اجازه نداده حسابش در پیام‌های فورواردی دیده شود. شماره‌اش را بفرست (سنجاق > Contact)."
    return None, None, "پیام فورواردی یا شماره‌ای نبود. " + ROLE_ASK


def role_answer(ctx, role, msg):
    uid, name, problem = person_of(msg)
    if problem:
        return ctx.ask(problem, f"role.{role}", back="ro")
    role = None if role == "none" else role
    who_txt = name or "این شخص"
    if uid in ALLOWED:
        return ctx.show("او مالک اصلی است و از اینجا عوض نمی‌شود.", back="ro")
    if role:
        summary = f"{who_txt} {rl.ROLE_FA[role]} شود."
    else:
        summary = f"دسترسی {who_txt} برداشته شود."
    confirm(ctx, summary, lambda c2: set_role(c2, str(uid), role), back="ro")


def set_role(ctx, arg, role):
    uid = co.to_ascii(arg).strip()
    if not re.fullmatch(r"\d{4,15}", uid):
        return ctx.say("برای افزودن کسی: پیشرفته > دسترسی‌ها، بعد یک پیام از او را فوروارد کن.")
    if int(uid) in ALLOWED:
        return ctx.say("این شخص مالک اصلی است و از اینجا عوض نمی‌شود.")
    sync()
    d = rl.set_role(rl.load(), int(uid), role, SECRET)
    rl.save(d)
    try:
        commit_change(ctx, f"role {role or 'removed'} for a member", paths=("bot",))
    except Exception as e:
        return ctx.say("ذخیره نشد. " + friendly(e))
    ctx.show("ثبت شد." if role else "دسترسی برداشته شد.", back="ro")


# ---- routing ----

def handle_command(ctx, cmd, arg):
    if cmd not in ("whoami", "start", "help") and not rl_allowed(ctx.role, "command", cmd):
        return ctx.say("این کار فقط برای مالک است.")
    if cmd == "start":
        remove_old_keyboard(ctx, always=True)
        if ctx.role == "owner":
            return tour(ctx, 0)
        return main_menu(ctx, "سلام! برای افزودن آهنگ فقط فایل صوتی را بفرست. بقیهٔ کارها با همین دکمه‌هاست.")
    if cmd in ("admin", "menu"):
        remove_old_keyboard(ctx)
        return main_menu(ctx)
    if cmd == "help":
        return ctx.say(help_text(ctx.role))
    if cmd == "whoami":
        return ctx.say(f"نقش تو: {rl.ROLE_FA.get(ctx.role, 'بدون دسترسی')}\nشناسهٔ تلگرام: {ctx.user}")
    if cmd == "songs":
        return song_list(ctx, 0, arg or None)
    if cmd == "album":
        if not arg:
            return ctx.ask("اسم آلبوم را بفرست:", "alb", back="sl:0")
        return album_picker(ctx, arg)
    if cmd == "curate":
        return curation_menu(ctx)
    if cmd == "messages":
        return messages_menu(ctx)
    if cmd == "config":
        return advanced_menu(ctx)
    if cmd == "status":
        return status(ctx)
    if cmd == "mirrors":
        return mirrors_report(ctx)
    if cmd == "stats":
        return stats(ctx)
    if cmd == "ci":
        return ctx.show("CI روی main اجرا شود؟", tg.kb([[("بله", "ciy")]]), back="adv")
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
            return flags_menu(ctx)
        if safe(ctx, apply_cfg, ctx, f"flag {parts[0]} {parts[1].lower()}", lambda c: ac.set_flag(c, parts[0], parts[1].lower() == "on")) is not None:
            ctx.say("ثبت شد.")
        return None
    ctx.say("این فرمان را نمی‌شناسم. /admin را بزن تا منو باز شود.")


def rl_allowed(role, kind, name):
    if role == "owner":
        return True
    if role != "editor":
        return False
    if kind == "command":
        return name not in OWNER_COMMANDS
    return name.split(":", 1)[0] not in OWNER_HEADS


def song_toggle(ctx, h, k):
    cat = load_cat()
    s, where = co.find(cat, k)
    if s is None:
        return song_card(ctx, k)
    t = s.get("title")
    if h == "sh":
        fn, desc = (lambda c: co.hide(c, s["id"], where == "items")), ("hide " if where == "items" else "show ") + s["id"]
        summary = f"«{t}» از برنامه پنهان شود." if where == "items" else f"«{t}» در برنامه دیده شود."
    elif h == "sx":
        fn, desc = (lambda c: co.set_flag(c, s["id"], "explicit", not s.get("explicit"))), "explicit mark of " + s["id"]
        summary = f"علامت بزرگسال «{t}» برداشته شود." if s.get("explicit") else f"«{t}» علامت بزرگسال بگیرد."
    elif h == "sp":
        fn, desc = (lambda c: co.toggle_pin(c, s["id"])), "pin " + s["id"]
        summary = f"«{t}» از صفحهٔ اول برداشته شود." if s["id"] in cat.get("pinned", []) else f"«{t}» در صفحهٔ اول سنجاق شود."
    else:
        fn, desc = (lambda c: co.set_featured(c, song=s["id"])), "song of the day " + s["id"]
        summary = f"«{t}» پیشنهاد امروز شود."

    def run(c2):
        if safe(c2, apply_cat, c2, desc, fn) is not None:
            song_card(c2, k, "ذخیره شد.")
    confirm(ctx, summary, run, back=f"s:{k}")


def handle_callback(ctx, data):
    if not rl_allowed(ctx.role, "callback", data):
        if ctx.cb_id:
            return tg.answer(ctx.cb_id, "این کار فقط برای مالک است.", alert=True)
        return ctx.say("این کار فقط برای مالک است.")
    if ctx.cb_id:
        tg.answer(ctx.cb_id)
    p = data.split(":")
    h = p[0]
    # navigation
    if h == "m":
        return main_menu(ctx)
    if h == "x":
        return main_menu(ctx, "لغو شد.")
    if h == "ok":
        return run_ok(ctx, p[1])
    if h == "tour":
        return tour(ctx, int(p[1]))
    if h == "add":
        return add_song_help(ctx)
    if h == "adv":
        return advanced_menu(ctx)
    if h == "bu":
        return backup_menu(ctx)
    # songs
    if h == "sl":
        return song_list(ctx, int(p[1]))
    if h == "sq":
        return ctx.ask("چه آهنگی؟ بخشی از اسم آهنگ، خواننده یا آلبوم را بفرست.", "q", back="sl:0")
    if h == "s":
        return song_card(ctx, p[1])
    if h == "se":
        return ask_field(ctx, p[1], p[2])
    if h == "sev":
        return song_edit_reply(ctx, p[1], p[2], "-")
    if h == "sy":
        return ask_year(ctx, p[1])
    if h == "syv":
        return song_edit_reply(ctx, p[1], "year", p[2])
    if h == "syt":
        return ctx.ask("سال انتشار را بفرست (مثلاً ۲۰۱۸ یا ۱۳۹۷).", f"e.year.{p[1]}", back=f"s:{p[1]}")
    if h == "scm":
        return cover_menu(ctx, p[1])
    if h == "scr":
        return ctx.ask("عکس کاور را بفرست.", f"cover.{p[1]}", back=f"scm:{p[1]}")
    if h == "scx":
        return remove_media(ctx, p[1], "coverUrl", "remove cover")
    if h == "sco":
        ctx.show("در حال جست‌وجوی کاور همین آهنگ…", nav=False)
        return online_cover(ctx, p[1])
    if h == "sly":
        return lyrics_menu(ctx, p[1])
    if h == "smd":
        return mood_menu(ctx, p[1])
    if h == "smv":
        return mood_set(ctx, p[1], p[2])
    if h == "slx":
        return remove_media(ctx, p[1], "lyricsUrl", "remove lyrics")
    if h == "spq":
        return ctx.ask("لینک اسپاتیفای همین آهنگ را بفرست (در اسپاتیفای: Share > Copy link).", f"sp.{p[1]}", back=f"s:{p[1]}")
    if h == "spf":
        return spotify_choose(ctx, p[1], p[2], int(p[3], 16))
    if h == "spy":
        return spotify_apply(ctx, p[1], p[2], int(p[3], 16))
    if h == "spdx":
        return spotify_draft_cancel(ctx, p[1])
    if h in ("sh", "sx", "sp", "sf"):
        return song_toggle(ctx, h, p[1])
    if h == "ss":
        return time_picker(ctx, "ss", p[1])
    # time picker
    if h == "tp":
        return time_picker(ctx, p[1], p[2])
    if h == "tq":
        pp, a, code = p[1], p[2], p[3]
        if code == "cal":
            return time_calendar(ctx, pp, a)
        if code == "tm":
            return time_hours(ctx, pp, a, tp.now().date() + datetime.timedelta(days=1))
        return time_done(ctx, pp, a, tp.quick(code))
    if h == "tc":
        return time_calendar(ctx, p[1], p[2], int(p[3]))
    if h == "td":
        return time_hours(ctx, p[1], p[2], tp.parse_day(p[3]))
    if h == "th":
        return time_minutes(ctx, p[1], p[2], tp.parse_day(p[3][:8]), int(p[3][8:10]))
    if h == "tt":
        return time_done(ctx, p[1], p[2], tp.parse_moment(p[3]))
    if h == "sd":
        cat = load_cat()
        s, _ = co.find(cat, p[1])
        if s is None:
            return None
        return ctx.show(f"«{s.get('title')} - {s.get('artist')}» و فایل‌هایش پاک شود؟ (با «برگرداندن آخرین تغییر» برمی‌گردد)",
                        tg.kb([[("بله، پاک کن", f"sdy:{p[1]}")]]), back=f"s:{p[1]}")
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
            ctx.show(f"پاک شد: {s.get('title')} - {s.get('artist')}", back="sl:0")
        return None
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
        return ctx.ask("اسم آلبوم را بفرست:", "alb", back="sl:0")
    if h in ("alt", "alp", "ald"):
        name, picked = album_state(ctx_text(ctx))
        if h == "alt":
            picked ^= {p[1]}
            return album_picker(ctx, name, picked, int(p[2]))
        if h == "alp":
            return album_picker(ctx, name, picked, int(p[1]))
        if not picked:
            if ctx.cb_id:
                tg.answer(ctx.cb_id, "هیچ آهنگی انتخاب نشده.")
            return None
        cat = load_cat()
        ids = [s["id"] for s in co.all_songs(cat) if co.short(s["id"]) in picked]

        def run(c2):
            if safe(c2, apply_cat, c2, f"album {name} for {len(ids)} songs", lambda c: co.set_album(c, ids, name)) is not None:
                c2.show(f"آلبوم «{name}» برای {tp.fa(len(ids))} آهنگ ثبت شد.", back="sl:0")
        return confirm(ctx, f"{tp.fa(len(ids))} آهنگ در آلبوم «{name}» قرار بگیرند.", run, back="sl:0")
    # home page (curation)
    if h == "cu":
        return curation_menu(ctx)
    if h == "lsl":
        return list_index(ctx, p[1])
    if h == "l":
        return list_card(ctx, p[1], p[2])
    if h == "ln":
        return ctx.ask(f"اسم {LIST_FA[p[1]]} تازه را بفرست:", f"new.{p[1]}", back=f"lsl:{p[1]}")
    if h == "le":
        what = "اسم" if p[3] == "title" else "توضیح"
        return ctx.ask(f"{what} تازه را بفرست:", f"le.{p[1]}.{p[2]}.{p[3]}", back=f"l:{p[1]}:{p[2]}")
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
        return ctx.show(f"این {LIST_FA[p[1]]} پاک شود؟ (آهنگ‌ها پاک نمی‌شوند)", tg.kb([[("بله، پاک کن", f"ldy:{p[1]}:{p[2]}")]]), back=f"l:{p[1]}:{p[2]}")
    if h == "ldy":
        if safe(ctx, apply_cat, ctx, f"delete {LIST_KEY[p[1]]} {p[2]}", lambda c: co.delete_list(c, LIST_KEY[p[1]], p[2])) is not None:
            list_index(ctx, p[1])
        return None
    if h == "fa":
        return artist_list(ctx, 0)
    if h == "fx":
        def run(c2):
            if safe(c2, apply_cat, c2, "clear song of the day", lambda c: co.set_featured(c, song="", artist="")) is not None:
                curation_menu(c2)
        return confirm(ctx, "پیشنهاد روز و خوانندهٔ روز برداشته شوند.", run, back="cu")
    if h == "ho":
        return home_order(ctx)
    if h == "hom":
        if safe(ctx, apply_cfg, ctx, f"home order {p[1]} {p[2]}", lambda c: {**c, "home": {"order": ac.move(ac.home_order(c), p[1], -1 if p[2] == "u" else 1)}}) is not None:
            home_order(ctx)
        return None
    if h == "hot":
        cfg = ac.load()
        on = ac.flag(cfg, "home." + p[1])

        def run(c2):
            if safe(c2, apply_cfg, c2, f"flag home.{p[1]} {'off' if on else 'on'}", lambda c: ac.set_flag(c, "home." + p[1], not on)) is not None:
                home_order(c2)
        return confirm(ctx, f"بخش «{ac.HOME_TITLES[p[1]]}» در صفحهٔ اول {'خاموش' if on else 'روشن'} شود.", run, back="ho")
    if h == "ar":
        return artist_list(ctx, int(p[1]))
    if h == "a":
        return artist_card(ctx, p[1])
    if h == "abio":
        return ctx.ask("بیوگرافی خواننده را بفرست.", f"bio.{p[1]}", back=f"a:{p[1]}", keyboard=tg.kb([[("پاک کردن بیوگرافی", f"abx:{p[1]}")]]))
    if h == "abx":
        return handle_reply(ctx, f"bio.{p[1]}", {"text": "-"})
    if h == "aph":
        return ctx.ask("عکس خواننده را بفرست.", f"aph.{p[1]}", back=f"a:{p[1]}")
    if h in ("aphx", "afd"):
        cat = load_cat()
        name = artist_by_key(cat, p[1])
        if not name:
            return artist_list(ctx, 0)
        if h == "aphx":
            fn, desc, summary, note = (lambda c: co.set_artist(c, name, "photoUrl", None)), f"remove photo of artist {p[1]}", f"عکس {name} پاک شود.", "پاک شد."
        else:
            fn, desc, summary, note = (lambda c: co.set_featured(c, artist=name)), f"artist of the day {p[1]}", f"{name} خوانندهٔ روز شود.", "خوانندهٔ روز شد."

        def run(c2):
            if safe(c2, apply_cat, c2, desc, fn) is not None:
                artist_card(c2, p[1], note)
        return confirm(ctx, summary, run, back=f"a:{p[1]}")
    # messages to users
    if h == "ms":
        return messages_menu(ctx)
    if h == "mn":
        rows = [[(KIND_HELP[k], f"mwk:{k}")] for k in ("banner", "announcement", "popup")]
        return ctx.show("چه نوع پیامی؟", tg.kb(rows), back="ms")
    if h == "mwk":
        _WIZ[ctx.user] = {"kind": p[1]}
        return ctx.ask("عنوان پیام را بفرست (کوتاه).", "mwt", back="mn", keyboard=tg.kb([[("بدون عنوان", "mwt0")]]))
    if h == "mwt0":
        if wizard(ctx) is None:
            return None
        return ctx.ask("متن پیام را بفرست.", "mwb", back="mn")
    if h == "mwl0":
        w = wizard(ctx)
        if w is None:
            return None
        w.pop("link", None)
        return time_picker(ctx, "mg", "0")
    if h == "mwls":
        cat = load_cat()
        songs = cat.get("items", [])[::-1]
        page = int(p[1])
        chunk = songs[page * PAGE:(page + 1) * PAGE]
        rows = [[(f"{s.get('title')} - {s.get('artist')}"[:55], f"mwlp:{co.short(s['id'])}")] for s in chunk]
        nav = []
        if page > 0:
            nav.append(("صفحهٔ قبل", f"mwls:{page - 1}"))
        if (page + 1) * PAGE < len(songs):
            nav.append(("صفحهٔ بعد", f"mwls:{page + 1}"))
        rows.append(nav)
        return ctx.show("کدام آهنگ؟", tg.kb(rows), back="mwback")
    if h == "mwback":
        return wiz_link(ctx) if wizard(ctx) is not None else None
    if h == "mwlp":
        w = wizard(ctx)
        if w is None:
            return None
        s, _ = co.find(load_cat(), p[1])
        if s is None:
            return None
        w["link"] = f"nava://song/{s['id']}"
        w["link_label"] = f"آهنگ «{s.get('title')}»"
        return time_picker(ctx, "mg", "0")
    if h == "mwlu":
        if wizard(ctx) is None:
            return None
        return ctx.ask("لینک سایت را بفرست (با https:// شروع شود).", "mwu", back="mwback")
    if h == "mwd":
        w = wizard(ctx)
        if w is None or "start" not in w:
            return wizard(ctx) if w is None else time_picker(ctx, "mg", "0")
        w["end"] = tp.duration_end(w["start"], p[1])
        return wiz_summary(ctx)
    if h == "mv":
        return message_view(ctx, p[1])
    if h == "mx":
        def run(c2):
            if safe(c2, apply_cfg, c2, f"remove message {p[1]}", lambda c: ac.remove_message(c, p[1])) is not None:
                messages_menu(c2)
        return confirm(ctx, "این پیام از برنامه برداشته شود.", run, back=f"mv:{p[1]}")
    # update app (owner)
    if h == "up":
        return update_menu(ctx)
    if h == "chl":
        return changelog_menu(ctx)
    if h == "chv":
        return ctx.ask(f"تازه‌های نسخهٔ {tp.fa(p[1])} را بفرست؛ هر مورد در یک خط.", f"chn.{p[1]}", back="chl")
    if h in ("upl", "upf", "upx", "upn"):
        def fn(c):
            c = dict(c)
            up = dict(c["update"])
            if h == "upl":
                up.update(latest_release_update())
            elif h == "upf":
                if not up.get("latestVersionCode"):
                    raise ValueError("اول «پیشنهاد آخرین نسخه» را بزن.")
                up["minVersionCode"] = up["latestVersionCode"]
            elif h == "upx":
                up["minVersionCode"] = 0
            else:
                up = ac.default()["update"]
            c["update"] = up
            return c
        summary = {"upl": "آخرین نسخهٔ منتشرشده به همهٔ کاربران پیشنهاد شود.",
                   "upf": "به‌روزرسانی اجباری شود: نسخه‌های قدیمی تا به‌روزرسانی نکنند باز نمی‌شوند.",
                   "upx": "به‌روزرسانی فقط پیشنهادی باشد، نه اجباری.",
                   "upn": "پیشنهاد به‌روزرسانی خاموش شود."}[h]
        desc = {"upl": "update offer from latest release", "upf": "forced update", "upx": "update no longer forced", "upn": "update offer off"}[h]

        def run(c2):
            if safe(c2, apply_cfg, c2, desc, fn) is not None:
                update_menu(c2)
        return confirm(ctx, summary, run, back="up")
    # advanced (owner)
    if h == "ac":
        return advanced_menu(ctx)
    if h == "mt":
        return maintenance_menu(ctx)
    if h == "mt1":
        return ctx.ask("پیامی که در حالت تعمیر نشان داده شود را بفرست (مثلاً: تا ساعت ۲۰ در حال به‌روزرسانی هستیم).", "mnt", back="mt")
    if h == "mt0":
        def run(c2):
            if safe(c2, apply_cfg, c2, "maintenance off", lambda c: {**c, "maintenance": {"enabled": False, "message": ""}}) is not None:
                maintenance_menu(c2)
        return confirm(ctx, "حالت تعمیر خاموش شود.", run, back="mt")
    if h == "ks":
        return kill_menu(ctx)
    if h == "ks1":
        return ctx.ask("پیامی که برنامه هنگام توقف نشان دهد را بفرست:", "kill", back="ks")
    if h == "ks0":
        def run(c2):
            if safe(c2, apply_cfg, c2, "kill switch off", lambda c: {**c, "killSwitch": {"enabled": False, "message": ""}}) is not None:
                kill_menu(c2)
        return confirm(ctx, "توقف اضطراری خاموش شود و برنامه دوباره کار کند.", run, back="ks")
    if h == "fl":
        return flags_menu(ctx)
    if h == "flt":
        cfg = ac.load()
        on = ac.flag(cfg, p[1])

        def run(c2):
            if safe(c2, apply_cfg, c2, f"flag {p[1]} {'off' if on else 'on'}", lambda c: ac.set_flag(c, p[1], not on)) is not None:
                flags_menu(c2)
        return confirm(ctx, f"«{ac.FLAGS.get(p[1], p[1])}» {'خاموش' if on else 'روشن'} شود.", run, back="fl")
    if h == "df":
        return defaults_menu(ctx)
    if h == "dfs":
        return default_pick(ctx, p[1])
    if h in ("dfv", "dfx"):
        name = p[1]
        v = default_choices(name)[int(p[2])] if h == "dfv" else None

        def run(c2):
            if safe(c2, apply_cfg, c2, f"default {name}" + (" cleared" if v is None else ""), lambda c: ac.set_default(c, name, v)) is not None:
                defaults_menu(c2)
        txt = "حالت معمول برنامه" if v is None else value_fa(v)
        return confirm(ctx, f"{DEFAULT_FA.get(name, name)}: {txt}", run, back="df")
    if h == "mr":
        return mirrors_menu(ctx)
    if h == "mrm":
        if safe(ctx, apply_cfg, ctx, f"mirror order {p[1]} {p[2]}", lambda c: {**c, "mirrors": {**c["mirrors"], "order": ac.move(ac.mirror_order(c), p[1], -1 if p[2] == "u" else 1)}}) is not None:
            mirrors_menu(ctx)
        return None
    if h == "mrt":
        if p[1] in ac.ALWAYS_ON:
            if ctx.cb_id:
                tg.answer(ctx.cb_id, "GitHub همیشه روشن می‌ماند تا برنامه راهی داشته باشد.", alert=True)
            return None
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
        return ctx.show("درخواست تازه‌سازی کش jsDelivr فرستاده شد.", tg.kb([[("بررسی آینه‌ها", "mir")]]), back="adv")
    if h == "sts":
        return stats(ctx)
    if h == "rl":
        return release_info(ctx)
    if h == "ci":
        return ctx.show("CI روی main اجرا شود؟", tg.kb([[("بله", "ciy")]]), back="rl")
    if h == "ciy":
        try:
            gh.dispatch("ci.yml", "main")
            gh.audit(f"[{who(ctx)}] CI started on main")
            return ctx.show("CI روی main شروع شد.", back="rl")
        except Exception as e:
            print(tg.clean(e))
            return ctx.show("شروع نشد. " + friendly(e), back="rl")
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
    if h == "roa":
        what = {"editor": "افزودن ویرایشگر", "owner": "افزودن مالک", "none": "برداشتن دسترسی"}[p[1]]
        return ctx.ask(f"{what}: {ROLE_ASK}", f"role.{p[1]}", back="ro")
    return None


_texts = {}


def ctx_text(ctx):
    return _texts.get((ctx.chat, ctx.cb_msg), "")


def read_lyrics(ctx, msg, text):
    if msg.get("document"):
        if (msg["document"].get("file_size") or 0) > 512 * 1024:
            ctx.say("این فایل برای متن آهنگ خیلی بزرگ است. فقط متن را بچسبان و بفرست.")
            return None
        tmp = tempfile.mkdtemp()
        p = tg.download(msg["document"]["file_id"], os.path.join(tmp, "l.lrc"))
        raw = open(p, "rb").read()
        try:
            text = raw.decode("utf-8-sig")
        except UnicodeDecodeError:
            text = raw.decode("cp1256", errors="replace")
    return text


def handle_reply(ctx, ref, msg):
    """The answer to a question the bot asked (a reply, or the next message)."""
    text = (msg.get("text") or msg.get("caption") or "").strip()
    parts = ref.split(".")
    h = parts[0]
    ctx.cb_msg = None
    if h == "q":
        return song_list(ctx, 0, text)
    if h == "sp":
        return spotify_preview(ctx, parts[1], text)
    if h == "e":
        if not text:
            return ctx.ask("نوشته‌ای نبود. لطفاً نوشتهٔ تازه را بفرست.", ref, back=f"s:{parts[2]}")
        return song_edit_reply(ctx, parts[2], parts[1], text)
    if h in ("cover", "aph"):
        fid = None
        if msg.get("photo"):
            fid = max(msg["photo"], key=lambda x: x.get("width", 0) * x.get("height", 0))["file_id"]
        elif msg.get("document") and str(msg["document"].get("mime_type", "")).startswith("image/"):
            fid = msg["document"]["file_id"]
        if not fid:
            return ctx.ask("عکس نبود. لطفاً یک عکس بفرست.", ref, back=f"s:{parts[1]}" if h == "cover" else f"a:{parts[1]}")
        tmp = tempfile.mkdtemp()
        path = tg.download(fid, os.path.join(tmp, "img"))
        ext = ".png" if open(path, "rb").read(8).startswith(b"\x89PNG") else ".jpg"
        if h == "cover":
            return save_media(ctx, parts[1], "coverUrl", path, ext, "new cover")
        return artist_photo(ctx, parts[1], path)
    if h == "lyr":
        text = read_lyrics(ctx, msg, text)
        if text is None:
            return None
        if not co.lrc_kind(text):
            return ctx.ask("متنی نبود. متن آهنگ را بچسبان و بفرست، یا فایلش را بفرست.", ref, back=f"s:{parts[1]}")
        tmp = tempfile.mkdtemp()
        p = os.path.join(tmp, "l.lrc")
        with open(p, "w", encoding="utf-8") as h2:
            h2.write(text.replace("\r\n", "\n").strip() + "\n")
        return save_media(ctx, parts[1], "lyricsUrl", p, ".lrc", "lyrics")
    if h == "sch":
        try:
            when = co.parse_time(text)
        except ValueError:
            return time_picker(ctx, "ss", parts[1])
        return time_done(ctx, "ss", parts[1], when)
    if h == "alb":
        if not text:
            return ctx.ask("اسم آلبوم را بفرست:", "alb", back="sl:0")
        return album_picker(ctx, text)
    if h == "new":
        kind = parts[1]
        if not text:
            return ctx.ask("اسم خالی است. لطفاً یک اسم بفرست.", ref, back=f"lsl:{kind}")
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
        if not name:
            return artist_list(ctx, 0)
        value = "" if text in ("-", "") else text[:3000]

        def run(c2):
            if safe(c2, apply_cat, c2, f"bio of artist {parts[1]}", lambda c: co.set_artist(c, name, "bio", value)) is not None:
                artist_card(c2, parts[1], "ذخیره شد.")
        return confirm(ctx, f"بیوگرافی {name}: " + (value[:300] + ("…" if len(value) > 300 else "") if value else "پاک شود"), run, back=f"a:{parts[1]}")
    if h == "msg":
        try:
            m = build_message(parts[1], text)
        except (ValueError, KeyError):
            return ctx.say("ثبت نشد: این پیام کامل نبود. از «پیام به کاربران» > «پیام تازه» با دکمه‌ها بساز.")
        if safe(ctx, apply_cfg, ctx, f"new {parts[1]} {m['id']}", lambda c: ac.upsert_message(c, m)) is not None:
            messages_menu(ctx)
        return None
    if h == "mwt":
        w = wizard(ctx)
        if w is None:
            return None
        w["title"] = text[:80]
        return ctx.ask("متن پیام را بفرست.", "mwb", back="mn")
    if h == "mwb":
        w = wizard(ctx)
        if w is None:
            return None
        if not text:
            return ctx.ask("متنی نبود. متن پیام را بفرست.", "mwb", back="mn")
        w["body"] = text[:1000]
        return wiz_link(ctx)
    if h == "mwu":
        w = wizard(ctx)
        if w is None:
            return None
        if not ac.LINK_RE.match(text) or not text.startswith("https://"):
            return ctx.ask("این لینک درست نیست. لینکی بفرست که با https:// شروع شود.", "mwu", back="mwback")
        w["link"], w["link_label"] = text, text
        return time_picker(ctx, "mg", "0")
    if h in ("chn", "chl"):
        lines = [x.strip() for x in text.splitlines() if x.strip()]
        ver = parts[1] if h == "chn" else ""
        notes = []
        for x in lines:
            if x.split(":", 1)[0].strip() in ("نسخه", "version") and ":" in x:
                ver = co.to_ascii(x.split(":", 1)[1].strip())
            else:
                notes.append(x.lstrip("-•* ").strip())
        if not ver:
            return changelog_menu(ctx)
        if not notes:
            return ctx.ask("چیزی نوشته نشده بود. تازه‌های نسخه را بفرست؛ هر مورد در یک خط.", f"chn.{ver}", back="chl")

        def fn(c):
            c = dict(c)
            c["changelog"] = [x for x in c.get("changelog", []) if x.get("version") != ver]
            c["changelog"].insert(0, {"version": ver, "notes": notes})
            c["changelog"] = c["changelog"][:10]
            return c

        def run(c2):
            if safe(c2, apply_cfg, c2, f"changelog {ver}", fn) is not None:
                c2.show("ثبت شد.", back="up")
        return confirm(ctx, f"تازه‌های نسخهٔ {tp.fa(ver)}:\n" + "\n".join("- " + n for n in notes), run, back="chl")
    if h == "mnt":
        msg_txt = text[:500]

        def run(c2):
            if safe(c2, apply_cfg, c2, "maintenance on", lambda c: {**c, "maintenance": {"enabled": True, "message": msg_txt}}) is not None:
                maintenance_menu(c2)
        return confirm(ctx, f"حالت تعمیر روشن شود با این پیام:\n{msg_txt}", run, back="mt")
    if h == "kill":
        msg_txt = text[:500]

        def run(c2):
            if safe(c2, apply_cfg, c2, "kill switch on", lambda c: {**c, "killSwitch": {"enabled": True, "message": msg_txt}}) is not None:
                kill_menu(c2)
        return confirm(ctx, f"توقف اضطراری روشن شود؟ برنامه تا خاموش‌کردن دوباره کار نمی‌کند.\nپیام: {msg_txt}", run, back="ks")
    if h == "def":
        try:
            v = ac.parse_default(parts[1], text)
        except ValueError:
            return default_pick(ctx, parts[1])
        if safe(ctx, apply_cfg, ctx, f"default {parts[1]}", lambda c: ac.set_default(c, parts[1], v)) is not None:
            defaults_menu(ctx)
        return None
    if h == "role":
        return role_answer(ctx, parts[1], msg)
    main_menu(ctx, "این پیام به کاری که در جریان باشد مربوط نبود.")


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
    text = (msg.get("text") or "").strip()
    if not ref and text in MENU_LABELS:
        _ASK.pop(user, None)
        safe_run(ctx, handle_callback, ctx, MENU_LABELS[text])
        return True
    if ref:
        _ASK.pop(user, None)
        safe_run(ctx, handle_reply, ctx, ref, msg)
        return True
    if text.startswith("/"):
        _ASK.pop(user, None)
        head, _, arg = text.partition(" ")
        cmd = head[1:].split("@", 1)[0].lower()
        safe_run(ctx, handle_command, ctx, cmd, arg.strip())
        return True
    pend = pending_ask(user)
    if pend and not (msg.get("audio") or (msg.get("document") and not pend.startswith(("lyr.", "cover.", "aph.")))):
        _ASK.pop(user, None)
        safe_run(ctx, handle_reply, ctx, pend, msg)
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
        ctx.say("کار انجام نشد. " + friendly(e) + " اگر باز هم نشد، /admin را بزن و از منو دوباره شروع کن.")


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
