"""Choosing a date and time with buttons, in Tehran time and Persian
(Jalali) dates, so nobody has to type a date format.

Buttons carry the picked moment as digits (yyyymmdd, yyyymmddHH,
yyyymmddHHMM, Gregorian, Tehran time); labels are Jalali.
"""
import datetime

TEHRAN = datetime.timezone(datetime.timedelta(hours=3, minutes=30))
MONTHS = ["فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"]
# datetime.weekday(): Monday is 0.
WEEKDAYS = ["دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "شنبه", "یکشنبه"]
DAYS = 30
STEP = 15
TONIGHT = 21


def g2j(gy, gm, gd):
    """Gregorian to Jalali (year, month, day)."""
    g_d_m = [0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334]
    gy2 = gy + 1 if gm > 2 else gy
    days = 355666 + 365 * gy + (gy2 + 3) // 4 - (gy2 + 99) // 100 + (gy2 + 399) // 400 + gd + g_d_m[gm - 1]
    jy = -1595 + 33 * (days // 12053)
    days %= 12053
    jy += 4 * (days // 1461)
    days %= 1461
    if days > 365:
        jy += (days - 1) // 365
        days = (days - 1) % 365
    if days < 186:
        return jy, 1 + days // 31, 1 + days % 31
    return jy, 7 + (days - 186) // 30, 1 + (days - 186) % 30


def fa(s):
    return str(s).translate(str.maketrans("0123456789", "۰۱۲۳۴۵۶۷۸۹"))


def now():
    return datetime.datetime.now(TEHRAN)


def day_label(d, today=None):
    """"امروز"، "فردا" or "شنبه ۲۲ آذر"."""
    if today is not None:
        if d == today:
            return "امروز"
        if d == today + datetime.timedelta(days=1):
            return "فردا"
    _, m, day = g2j(d.year, d.month, d.day)
    return f"{WEEKDAYS[d.weekday()]} {fa(day)} {MONTHS[m - 1]}"


def when_text(dt):
    """Full Persian date and time, e.g. "شنبه ۲۲ آذر ۱۴۰۵، ساعت ۱۸:۳۰"."""
    dt = dt.astimezone(TEHRAN)
    y, m, d = g2j(dt.year, dt.month, dt.day)
    return f"{WEEKDAYS[dt.weekday()]} {fa(d)} {MONTHS[m - 1]} {fa(y)}، ساعت {fa(dt.strftime('%H:%M'))}"


def quick_options(t=None):
    """[(label, code)] for the first screen."""
    t = (t or now()).astimezone(TEHRAN)
    out = [("همین حالا", "now"), ("یک ساعت دیگر", "1h")]
    if t.hour < TONIGHT:
        out.append((f"امشب ساعت {fa(TONIGHT)}", "tn"))
    out += [("فردا (انتخاب ساعت)", "tm"), ("انتخاب روز", "cal")]
    return out


def quick(code, t=None):
    """The moment for a quick option (now, 1h, tn); None for the others."""
    t = (t or now()).astimezone(TEHRAN).replace(second=0, microsecond=0)
    if code == "now":
        return t
    if code == "1h":
        return t + datetime.timedelta(hours=1)
    if code == "tn":
        return t.replace(hour=TONIGHT, minute=0)
    return None


def days(t=None, n=DAYS):
    today = (t or now()).astimezone(TEHRAN).date()
    return [today + datetime.timedelta(days=i) for i in range(n)]


def hours(day, t=None):
    """Hours still ahead on that day (all of them for a later day)."""
    t = (t or now()).astimezone(TEHRAN)
    if day == t.date():
        return [h for h in range(24) if h > t.hour or (h == t.hour and t.minute < 60 - STEP)]
    return list(range(24))


def minutes(day, hour, t=None):
    t = (t or now()).astimezone(TEHRAN)
    out = list(range(0, 60, STEP))
    if day == t.date() and hour == t.hour:
        out = [m for m in out if m > t.minute]
    return out


def ymd(d):
    return d.strftime("%Y%m%d")


def parse_day(s):
    return datetime.date(int(s[:4]), int(s[4:6]), int(s[6:8]))


def parse_moment(s):
    """yyyymmddHHMM (Tehran) to an aware datetime."""
    return datetime.datetime(int(s[:4]), int(s[4:6]), int(s[6:8]), int(s[8:10]), int(s[10:12]), tzinfo=TEHRAN)


def moment(dt):
    return dt.astimezone(TEHRAN).strftime("%Y%m%d%H%M")


DURATIONS = [("یک روز", "1d", 1), ("سه روز", "3d", 3), ("یک هفته", "1w", 7), ("تا وقتی خاموشش کنم", "0", None)]


def duration_end(start, code):
    for _, c, n in DURATIONS:
        if c == code:
            return None if n is None else start + datetime.timedelta(days=n)
    raise ValueError(code)
