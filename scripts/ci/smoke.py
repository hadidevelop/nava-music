#!/usr/bin/env python3
"""Emulator smoke test: installs the debug APK, adds a few generated songs,
opens every main screen through the accessibility tree, plays a song, opens
and drags the player, and fails on any crash or ANR of the app.

usage: smoke.py <apk> <out-dir>
"""
import math
import os
import re
import struct
import subprocess
import sys
import time
import wave
import xml.etree.ElementTree as ET

PKG = "com.navamusic.app"
APK, OUT = sys.argv[1], sys.argv[2]
os.makedirs(OUT, exist_ok=True)
failures = []


def adb(*args, check=True, capture=True, timeout=60):
    try:
        r = subprocess.run(["adb", *args], capture_output=capture, text=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        print("adb timed out:", args)
        return ""
    if check and r.returncode != 0:
        print("adb", args, r.stdout, r.stderr)
    return r.stdout if capture else ""


def shot(name):
    try:
        png = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=30).stdout
    except subprocess.TimeoutExpired:
        return
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        f.write(png)


def raw_dump():
    for _ in range(3):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
        xml = adb("shell", "cat", "/sdcard/ui.xml", check=False)
        if xml.strip().startswith("<?xml"):
            return ET.fromstring(xml[xml.index("<"):])
        time.sleep(1)
    return None


# A slow emulator sometimes shows a system "isn't responding" dialog for
# another app (seen: "Pixel Launcher isn't responding" during boot). It covers
# the screen, so the dump holds only the dialog and every label is "missing".
# Such a dialog is answered with Wait; one about this app is a failure.
APP_LABELS = ("Aviko Beat", "اویکو بیت")


def system_dialog(root):
    texts = [n.get("text") or "" for n in root.iter("node") if n.get("package") == "android"]
    title = next((t for t in texts if "isn't responding" in t or "keeps stopping" in t or "has stopped" in t), None)
    if title is None:
        return None
    btn = None
    for n in root.iter("node"):
        if n.get("package") == "android" and (n.get("text") in ("Wait", "Close app", "OK")):
            m = re.findall(r"\d+", n.get("bounds", ""))
            if len(m) == 4 and (btn is None or n.get("text") == "Wait"):
                x1, y1, x2, y2 = map(int, m)
                btn = (n.get("text"), (x1 + x2) // 2, (y1 + y2) // 2)
    return title, btn


def dump():
    for _ in range(4):
        root = raw_dump()
        if root is None:
            return None
        d = system_dialog(root)
        if d is None:
            return root
        title, btn = d
        print("system dialog:", title)
        if any(a in title for a in APP_LABELS):
            failures.append(f"system dialog about the app: {title}")
        if btn is None:
            adb("shell", "input", "keyevent", "4")
        else:
            adb("shell", "input", "tap", str(btn[1]), str(btn[2]))
        time.sleep(1.5)
    return raw_dump()


def find(label):
    root = dump()
    if root is None:
        return None
    best = None
    for n in root.iter("node"):
        if n.get("text") == label or n.get("content-desc") == label:
            m = re.findall(r"\d+", n.get("bounds", ""))
            if len(m) == 4:
                x1, y1, x2, y2 = map(int, m)
                c = ((x1 + x2) // 2, (y1 + y2) // 2)
                # The lowest match: tab labels sit at the bottom.
                if best is None or c[1] > best[1]:
                    best = c
    return best


def tap(label, name, required=True):
    p = find(label)
    if p is None:
        if required:
            failures.append(f"not found on screen: {label}")
        print("missing", label)
        shot(name + "-missing")
        adb("pull", "/sdcard/ui.xml", os.path.join(OUT, name + "-missing.xml"), check=False)
        return False
    adb("shell", "input", "tap", str(p[0]), str(p[1]))
    time.sleep(2.5)
    shot(name)
    alive(name)
    return True


def online():
    return adb("get-state", check=False).strip() == "device"


def alive(step):
    if not online():
        try:
            subprocess.run(["adb", "wait-for-device"], timeout=120)
        except subprocess.TimeoutExpired:
            pass
        if not online():
            failures.append(f"emulator went offline after: {step}")
            finish()
            return
    pid = adb("shell", "pidof", PKG, check=False).strip()
    if not pid:
        failures.append(f"app not running after: {step}")


def back(name):
    adb("shell", "input", "keyevent", "4")
    time.sleep(1.5)
    alive(name)


def make_song(path, seconds=35, freq=440):
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(8000)
        frames = b"".join(struct.pack("<h", int(3000 * math.sin(2 * math.pi * freq * i / 8000))) for i in range(8000 * seconds))
        w.writeframes(frames)


def main():
    adb("install", "-r", "-g", APK)
    names = ["Ebi - Kish", "Mohsen Yeganeh - Rage Khab", "Shadmehr Aghili - Taghdir", "Sami Beigi - Bala Ba Tohi"]
    adb("shell", "mkdir", "-p", "/sdcard/Music/smoke")
    for i, n in enumerate(names):
        local = f"/tmp/{i}.wav"
        make_song(local, freq=300 + 60 * i)
        adb("push", local, f"/sdcard/Music/smoke/{n}.wav")
    adb("shell", "content", "call", "--method", "scan_volume", "--uri", "content://media", "--arg", "external_primary", check=False)
    for n in names:
        adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
            "-d", f"file:///sdcard/Music/smoke/{n}.wav", check=False)
    time.sleep(3)
    for perm in ["android.permission.READ_MEDIA_AUDIO", "android.permission.READ_EXTERNAL_STORAGE", "android.permission.POST_NOTIFICATIONS"]:
        adb("shell", "pm", "grant", PKG, perm, check=False)
    # Past the first-run screens.
    prefs = '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map>\n<boolean name="onboarded" value="true" />\n</map>\n'
    with open("/tmp/nava.xml", "w") as f:
        f.write(prefs)
    adb("push", "/tmp/nava.xml", "/data/local/tmp/nava.xml")
    adb("shell", "chmod", "644", "/data/local/tmp/nava.xml")
    adb("shell", "run-as", PKG, "mkdir", "-p", "shared_prefs", check=False)
    adb("shell", "run-as", PKG, "cp", "/data/local/tmp/nava.xml", "shared_prefs/nava.xml", check=False)
    adb("logcat", "-c")
    live = open(os.path.join(OUT, "logcat-live.txt"), "w")
    subprocess.Popen(["adb", "logcat", "-v", "time"], stdout=live, stderr=subprocess.STDOUT)

    # Any dialog left from boot (see system_dialog) goes away before the start.
    adb("shell", "am", "broadcast", "-a", "android.intent.action.CLOSE_SYSTEM_DIALOGS", check=False)
    dump()
    t0 = time.time()
    print(adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"))
    print("launch took", round(time.time() - t0, 1), "s")
    time.sleep(4)
    shot("01-home")
    alive("launch")

    tap("تازه‌ها", "02-new")
    tap("کتابخانه", "03-library")
    for i, (label, name) in enumerate([("آهنگ‌ها", "songs"), ("آلبوم‌ها", "albums"), ("هنرمندان", "artists"), ("دانلودها", "downloads"), ("پلی‌لیست‌ها", "playlists")]):
        if tap(label, f"04-{i}-{name}"):
            if name == "songs":
                # Play the first song, open the player, drag it halfway and let go.
                if tap("Kish", "05-playing", required=False):
                    alive("before player drag")
                    size = (re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size", check=False)) or [("1080", "2280")])[-1]
                    w, h = int(size[0]), int(size[1])
                    adb("shell", "input", "swipe", str(w // 2), str(int(h * 0.80)), str(w // 2), str(int(h * 0.25)), "400")
                    time.sleep(2)
                    shot("06-player-open")
                    adb("shell", "input", "swipe", str(w // 2), str(int(h * 0.30)), str(w // 2), str(int(h * 0.55)), "900")
                    time.sleep(2)
                    shot("07-player-released-halfway")
                    alive("player drag")
                    # A sheet let go short of halfway stays open; back closes
                    # the player before back leaves the songs list.
                    if find("کوچک کردن پخش‌کننده") is not None:
                        back("close player")
                        if find("کوچک کردن پخش‌کننده") is not None:
                            failures.append("player did not close on back")
            back(name)
    tap("جستجو", "08-search")
    tap("خانه", "09-home")
    if tap("تنظیمات", "10-settings", required=False):
        # The end of Settings (the footer).
        size = (re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size", check=False)) or [("1080", "2280")])[-1]
        w, h = int(size[0]), int(size[1])
        for _ in range(6):
            adb("shell", "input", "swipe", str(w // 2), str(int(h * 0.80)), str(w // 2), str(int(h * 0.20)), "250")
            time.sleep(0.6)
        time.sleep(1)
        shot("11-settings-end")
    back("settings")

    finish()


def finish():
    log = ""
    if online():
        log = adb("logcat", "-d", "-b", "crash", check=False) + adb("logcat", "-d", "*:E", check=False)
        with open(os.path.join(OUT, "logcat.txt"), "w") as f:
            f.write(adb("logcat", "-d", check=False))
    else:
        # The emulator is gone: the live log is all there is.
        try:
            log = open(os.path.join(OUT, "logcat-live.txt"), errors="replace").read()
        except OSError:
            pass
        print("last log lines before the emulator went away:")
        print("\n".join(log.splitlines()[-60:]))
    if re.search(r"FATAL EXCEPTION[\s\S]{0,400}" + re.escape(PKG), log) or ("ANR in " + PKG) in log:
        failures.append("crash or ANR in logcat (see logcat.txt)")
    if failures:
        print("SMOKE FAILURES:\n" + "\n".join(failures))
        sys.exit(1)
    print("smoke test passed")


main()
