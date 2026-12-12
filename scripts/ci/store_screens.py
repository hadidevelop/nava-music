#!/usr/bin/env python3
"""Store screenshots from the CI emulator: real screens of the debug APK at
1080x1920 (9:16 portrait), for the Myket listing (docs/store/screens/).

Runs after smoke.py on the same emulator. Adds a few generated songs (tones
with ID3 title, artist, cover and synced lyrics, so the player shows lyrics),
then captures Home, New, the song list, the player with lyrics, Search and
Settings. The status bar is put in Android's demo mode (fixed clock, full
battery and signal, no notifications).

The owner's remote config can switch on maintenance or post messages, which
would cover Home. For the capture only, a saved config without them is put in
the app's own storage with a serial above the published one, so the app keeps
it. This uses run-as and so works on the debuggable build only; release
builds always follow the published config.

usage: store_screens.py <apk> <out-dir>
"""
import json
import math
import os
import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zlib

PKG = "com.navamusic.app"
APK, OUT = sys.argv[1], sys.argv[2]
os.makedirs(OUT, exist_ok=True)
W, H, DPI = 1080, 1920, 420
TMP = "/tmp/store-screens"
os.makedirs(TMP, exist_ok=True)
report = {"size": f"{W}x{H}", "shots": [], "problems": []}


def adb(*args, check=True, timeout=90):
    try:
        r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        print("adb timed out:", args)
        return ""
    if check and r.returncode != 0:
        print("adb", args, r.stdout, r.stderr)
    return r.stdout


def sh(*args, check=False):
    return adb("shell", *args, check=check)


# ---------- sample songs ----------

def png(path, c1, c2, size=512):
    """A diagonal two-colour gradient with soft rings, as a PNG."""
    rows = []
    cx = cy = size / 2
    for y in range(size):
        row = bytearray([0])
        for x in range(size):
            t = (x + y) / (2 * size - 2)
            r = math.hypot(x - cx, y - cy) / size
            ring = 0.5 + 0.5 * math.cos(r * 40)
            k = 0.85 + 0.15 * ring
            row += bytes(int(max(0, min(255, (c1[i] * (1 - t) + c2[i] * t) * k))) for i in range(3))
        rows.append(bytes(row))
    raw = b"".join(rows)

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    data = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 2, 0, 0, 0))
    data += chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(data)


def u16(s):
    return b"\xff\xfe" + s.encode("utf-16-le")


def frame(fid, body):
    return fid.encode() + struct.pack(">I", len(body)) + b"\x00\x00" + body


def id3(title, artist, album, cover, lrc):
    frames = frame("TIT2", b"\x01" + u16(title)) + frame("TPE1", b"\x01" + u16(artist)) + frame("TALB", b"\x01" + u16(album))
    frames += frame("USLT", b"\x01" + b"per" + u16("") + b"\x00\x00" + u16(lrc))
    frames += frame("APIC", b"\x00" + b"image/png\x00" + b"\x03" + b"\x00" + open(cover, "rb").read())
    n = len(frames)
    size = bytes([(n >> 21) & 0x7F, (n >> 14) & 0x7F, (n >> 7) & 0x7F, n & 0x7F])
    return b"ID3\x03\x00\x00" + size + frames


# Sample content made up for the screenshots (not real releases).
SONGS = [
    ("باران پاییزی", "آوای شب", "شب‌های شهر", (255, 92, 57), (120, 20, 60), 196),
    ("جاده", "رها", "سفر", (40, 90, 200), (10, 20, 60), 247),
    ("نسیم", "آوای شب", "شب‌های شهر", (30, 160, 140), (10, 50, 70), 294),
    ("آسمان آبی", "گروه مهتاب", "مهتاب", (120, 70, 220), (30, 10, 70), 330),
    ("خانه", "رها", "سفر", (230, 160, 40), (110, 40, 10), 370),
    ("کوچه", "سارا نیک", "کوچه", (200, 60, 120), (50, 10, 40), 415),
]
LYRICS = [
    "باران که می‌بارد",
    "شهر آرام می‌شود",
    "چراغ پنجره‌ها",
    "یکی‌یکی روشن است",
    "من و این کوچه‌ی خیس",
    "تا صبح قدم می‌زنیم",
    "صدای قطره‌ها",
    "آهنگ این شب است",
    "باران که می‌بارد",
    "دل آرام می‌شود",
]


def make_songs():
    out = []
    for i, (title, artist, album, c1, c2, freq) in enumerate(SONGS):
        cover = f"{TMP}/c{i}.png"
        png(cover, c1, c2)
        bare = f"{TMP}/s{i}.bare.mp3"
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", f"sine=frequency={freq}:duration=180",
                        "-af", "volume=0.25", "-ac", "1", "-ar", "22050", "-b:a", "48k",
                        "-write_id3v2", "0", "-id3v2_version", "0", bare], check=True)
        lrc = "".join(f"[00:{4 * k:02d}.00]{line}\n" for k, line in enumerate(LYRICS))
        path = f"{TMP}/{artist} - {title}.mp3"
        with open(path, "wb") as f:
            f.write(id3(title, artist, album, cover, lrc) + open(bare, "rb").read())
        out.append(path)
    return out


# ---------- screen ----------

def dump():
    for _ in range(3):
        sh("uiautomator", "dump", "/sdcard/ui.xml")
        xml = sh("cat", "/sdcard/ui.xml")
        if xml.strip().startswith("<?xml"):
            root = ET.fromstring(xml[xml.index("<"):])
            # A system "isn't responding" dialog for another app: Wait.
            for n in root.iter("node"):
                if n.get("package") == "android" and n.get("text") == "Wait":
                    tap_bounds(n.get("bounds"))
                    time.sleep(1.5)
                    break
            else:
                return root
        time.sleep(1)
    return None


def tap_bounds(b):
    m = re.findall(r"\d+", b or "")
    if len(m) == 4:
        x1, y1, x2, y2 = map(int, m)
        sh("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def find(label, lowest=True, exact=True):
    root = dump()
    if root is None:
        return None
    best = None
    for n in root.iter("node"):
        t, d = n.get("text") or "", n.get("content-desc") or ""
        hit = (t == label or d == label) if exact else (label in t or label in d)
        if hit:
            m = re.findall(r"\d+", n.get("bounds", ""))
            if len(m) == 4:
                x1, y1, x2, y2 = map(int, m)
                c = ((x1 + x2) // 2, (y1 + y2) // 2)
                if best is None or (c[1] > best[1] if lowest else c[1] < best[1]):
                    best = c
    return best


def tap(label, wait=2.5, lowest=True, exact=True):
    p = find(label, lowest, exact)
    if p is None:
        report["problems"].append(f"not on screen: {label}")
        print("missing", label)
        return False
    sh("input", "tap", str(p[0]), str(p[1]))
    time.sleep(wait)
    return True


def shot(name, what):
    path = os.path.join(OUT, name + ".png")
    try:
        data = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=30).stdout
    except subprocess.TimeoutExpired:
        report["problems"].append(f"screencap timed out: {name}")
        return
    with open(path, "wb") as f:
        f.write(data)
    w, h = struct.unpack(">II", data[16:24]) if data[:8] == b"\x89PNG\r\n\x1a\n" else (0, 0)
    report["shots"].append({"file": name + ".png", "screen": what, "width": w, "height": h})
    if (w, h) != (W, H):
        report["problems"].append(f"{name}: {w}x{h}, not {W}x{H}")
    print("shot", name, w, h)


def demo_mode(on):
    if not on:
        sh("am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "exit")
        return
    sh("settings", "put", "global", "sysui_demo_allowed", "1")
    # SystemUI picks the setting up a moment later; commands sent at once are
    # dropped.
    time.sleep(3)
    for extra in (
        ["-e", "command", "enter"],
        ["-e", "command", "clock", "-e", "hhmm", "1200"],
        ["-e", "command", "battery", "-e", "level", "100", "-e", "plugged", "false"],
        ["-e", "command", "network", "-e", "wifi", "show", "-e", "level", "4"],
        ["-e", "command", "network", "-e", "mobile", "show", "-e", "datatype", "none", "-e", "level", "4"],
        ["-e", "command", "notifications", "-e", "visible", "false"],
    ):
        sh("am", "broadcast", "-a", "com.android.systemui.demo", *extra)
        time.sleep(0.3)


def capture_config():
    """The published config without maintenance or messages (see top)."""
    try:
        cfg = json.load(open("catalog/app-config.json", encoding="utf-8"))
    except (OSError, ValueError):
        cfg = {"schema": 1}
    cfg["serial"] = 1_000_000
    cfg["maintenance"] = {"enabled": False, "message": ""}
    cfg["killSwitch"] = {"enabled": False, "message": ""}
    cfg["messages"] = []
    cfg["changelog"] = []
    return json.dumps(cfg, ensure_ascii=False)


def main():
    songs = make_songs()
    sh("rm", "-rf", "/sdcard/Music/smoke")
    sh("mkdir", "-p", "/sdcard/Music/AvikoBeat")
    for p in songs:
        adb("push", p, "/sdcard/Music/AvikoBeat/" + os.path.basename(p))
    sh("content", "call", "--method", "scan_volume", "--uri", "content://media", "--arg", "external_primary")
    time.sleep(4)

    # A fresh app on a 9:16 screen.
    sh("pm", "clear", PKG)
    adb("install", "-r", "-g", APK)
    for perm in ["android.permission.READ_MEDIA_AUDIO", "android.permission.READ_EXTERNAL_STORAGE", "android.permission.POST_NOTIFICATIONS"]:
        sh("pm", "grant", PKG, perm)
    sh("wm", "size", f"{W}x{H}")
    sh("wm", "density", str(DPI))
    sh("cmd", "overlay", "enable", "com.android.internal.systemui.navbar.gestural")
    time.sleep(3)

    prefs = '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map>\n<boolean name="onboarded" value="true" />\n</map>\n'
    with open(f"{TMP}/nava.xml", "w") as f:
        f.write(prefs)
    with open(f"{TMP}/app-config.json", "w", encoding="utf-8") as f:
        f.write(capture_config())
    for name in ("nava.xml", "app-config.json"):
        adb("push", f"{TMP}/{name}", f"/data/local/tmp/{name}")
        sh("chmod", "644", f"/data/local/tmp/{name}")
    sh("run-as", PKG, "mkdir", "-p", "shared_prefs", "files/catalog")
    sh("run-as", PKG, "cp", "/data/local/tmp/nava.xml", "shared_prefs/nava.xml")
    sh("run-as", PKG, "cp", "/data/local/tmp/app-config.json", "files/catalog/app-config.json")
    if "app-config.json" not in sh("run-as", PKG, "ls", "files/catalog"):
        print(sh("run-as", PKG, "ls", "-la", "files/catalog"))

    sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity")
    # The song list and the player first: by the time Home is captured the
    # catalog, its covers and the phone's covers have come in, and a song is
    # playing in the mini player.
    time.sleep(8)
    dump()
    demo_mode(True)
    if tap("کتابخانه") and tap("آهنگ‌ها", wait=4):
        time.sleep(10)  # covers read from the files
        if tap(SONGS[0][0], wait=3, lowest=False):
            # Open the player: tap the song in the mini bar (the lowest
            # match), or drag the bar up when that does not open it.
            tap(SONGS[0][0], wait=3, lowest=True)
            if find("متن ترانه") is None:
                sh("input", "swipe", str(W // 2), str(int(H * 0.82)), str(W // 2), str(int(H * 0.25)), "400")
                time.sleep(3)
            shot("04-now-playing", "Now Playing")
            if tap("متن ترانه", wait=1):
                time.sleep(9)  # a few lines into the synced lyrics
                shot("05-now-playing-lyrics", "Now Playing: lyrics")
            sh("input", "keyevent", "4")
            time.sleep(2)
        shot("03-library-songs", "Library: songs")
        sh("input", "keyevent", "4")
        time.sleep(1.5)

    if tap("خانه", wait=15):
        shot("01-home", "Home")
    if tap("تازه‌ها", wait=8):
        shot("02-new", "New (online songs)")
    if tap("جستجو"):
        shot("06-search", "Search")
    if tap("خانه"):
        if tap("تنظیمات"):
            shot("07-settings", "Settings")
            sh("input", "keyevent", "4")

    demo_mode(False)
    sh("wm", "size", "reset")
    sh("wm", "density", "reset")
    with open(os.path.join(OUT, "screens.json"), "w") as f:
        json.dump(report, f, ensure_ascii=False, indent=1)
    print(json.dumps(report, ensure_ascii=False, indent=1))
    good = [s for s in report["shots"] if (s["width"], s["height"]) == (W, H)]
    if len(good) < 4:
        sys.exit(1)


main()
