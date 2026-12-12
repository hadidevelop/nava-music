#!/usr/bin/env python3
"""Macrobenchmarks on an emulator: installs the app's benchmark build and the
benchmark test APK, adds a few hundred generated songs, runs the startup and
scrolling benchmarks, then the baseline profile generator. Prints the
results and copies every output file to <out-dir>.

The benchmarks failing fails the job. The profile generator is a tool for
updating app/src/main/baseline-prof.txt by hand, so its failure only warns.

Each instrumentation run empties the benchmark's output folder on the device
when it starts (androidx.benchmark Outputs), so the files are pulled after
every run, each run into its own folder. The generator is called with
includeInStartupProfile = true, which names its file
<Class>_<test>-startup-prof.txt (baseline-prof.txt without it); both are
looked for.

usage: bench.py <app.apk> <benchmark.apk> <out-dir>
"""
import glob
import json
import os
import subprocess
import sys
import time
import wave

APP, TEST, OUT = sys.argv[1], sys.argv[2], sys.argv[3]
PKG = "com.navamusic.app"
TEST_PKG = "com.navamusic.app.benchmark"
RUNNER = f"{TEST_PKG}/androidx.test.runner.AndroidJUnitRunner"
SUPPRESS = "EMULATOR,LOW-BATTERY,UNLOCKED,DEBUGGABLE"
os.makedirs(OUT, exist_ok=True)


def adb(*args, timeout=600, check=False):
    r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
    if check and r.returncode != 0:
        print(r.stdout, r.stderr)
        raise SystemExit(f"adb {' '.join(args)} failed")
    return r.stdout + r.stderr


def make_song(path, seconds=31):
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(1)
        w.setframerate(8000)
        w.writeframes(bytes(128 + (i % 40) for i in range(8000 * seconds)))


MEDIA = f"/sdcard/Android/media/{TEST_PKG}"


def pull(cls):
    dest = os.path.join(OUT, cls)
    os.makedirs(dest, exist_ok=True)
    out = adb("pull", MEDIA, dest, timeout=300).strip().splitlines()
    print(f"pull {cls}:", out[-1] if out else "")


def instrument(cls, timeout):
    t0 = time.time()
    out = adb("shell", "am", "instrument", "-w", "-r",
              "-e", "class", f"{TEST_PKG}.{cls}",
              "-e", "androidx.benchmark.suppressErrors", SUPPRESS,
              RUNNER, timeout=timeout)
    with open(os.path.join(OUT, f"{cls}.txt"), "w") as f:
        f.write(out)
    ok = "FAILURES!!!" not in out and "INSTRUMENTATION_FAILED" not in out and "OK (" in out
    print(f"{cls}: {'ok' if ok else 'FAILED'} in {round(time.time() - t0)} s")
    if not ok:
        print(out[-6000:])
    return ok


def main():
    # Root lets the profile generator read the compiled profile (API 30).
    print(adb("root"))
    time.sleep(3)
    adb("wait-for-device")
    adb("install", "-r", "-g", APP, check=True)
    adb("install", "-r", "-g", "-t", TEST, check=True)

    # A long song list for the scrolling benchmark (paged list).
    make_song("/tmp/song.wav")
    adb("shell", "mkdir", "-p", "/sdcard/Music/bench")
    adb("push", "/tmp/song.wav", "/sdcard/Music/bench/0.wav", check=True)
    adb("shell", "for i in $(seq 1 400); do cp /sdcard/Music/bench/0.wav /sdcard/Music/bench/song-$i.wav; done")
    adb("shell", "content", "call", "--method", "scan_volume", "--uri", "content://media", "--arg", "external_primary")
    time.sleep(5)
    for perm in ["android.permission.READ_EXTERNAL_STORAGE", "android.permission.READ_MEDIA_AUDIO", "android.permission.POST_NOTIFICATIONS"]:
        adb("shell", "pm", "grant", PKG, perm)

    bench_ok = instrument("StartupBenchmark", 2400)
    pull("StartupBenchmark")
    profile_ok = instrument("BaselineProfileGenerator", 1500)
    pull("BaselineProfileGenerator")

    for path in glob.glob(os.path.join(OUT, "**", "*benchmarkData.json"), recursive=True):
        with open(path) as f:
            data = json.load(f)
        print("device:", data.get("context", {}).get("build", {}).get("model"),
              "abi:", data.get("context", {}).get("build", {}).get("supportedAbis") or data.get("context", {}).get("cpuCoreCount"))
        for b in data.get("benchmarks", []):
            for name, m in b.get("metrics", {}).items():
                print(f"  {b['name']}: {name} median {m.get('median'):.1f} min {m.get('minimum'):.1f} max {m.get('maximum'):.1f}")
            for name, m in b.get("sampledMetrics", {}).items():
                print(f"  {b['name']}: {name} P50 {m.get('P50', 0):.1f} P90 {m.get('P90', 0):.1f} P99 {m.get('P99', 0):.1f}")
    profiles = sorted(
        p for pattern in ("*-baseline-prof*.txt", "*-startup-prof*.txt")
        for p in glob.glob(os.path.join(OUT, "**", pattern), recursive=True))
    for p in profiles:
        print("profile:", p, sum(1 for _ in open(p)), "lines")
    if not profile_ok or not profiles:
        print("::warning::The baseline profile generator did not produce a profile")
    abi = adb("shell", "getprop", "ro.product.cpu.abilist").strip()
    print("emulator ABIs:", abi)
    if "64" in abi:
        print("::warning::The emulator is not 32-bit only")
    if not bench_ok:
        raise SystemExit("macrobenchmark failed")


if __name__ == "__main__":
    main()
