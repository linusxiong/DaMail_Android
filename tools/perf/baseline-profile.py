#!/usr/bin/env python3
"""Records the Baseline Profile and the Startup Profile on a connected device (Android 13 or later, no root).

    tools/perf/baseline-profile.py [--no-build] [PACKAGE] [STEP...]

Builds the `perf` variant without R8, so that the names are those of the source, and installs it over the one on the device:
the account stays. Records a cold start, then the journeys: the STEPs (same syntax and same safety stop as frames.py), or, without
any, whatever is done by hand until Enter is pressed. Writes

    app/src/main/baselineProfiles/startup-prof.txt   the cold start; R8 puts this code first in the APK
    app/src/main/baselineProfiles/baseline-prof.txt  everything; Android compiles this code ahead of time

The Android Gradle Plugin picks both up in every build and renames them with R8; no plugin, no dependency. Use the local test
instance: the files hold class and method names only, but the journeys touch mail. Install the normal perf build again afterwards
(docs/spec/release.md).

This is what androidx.benchmark's BaselineProfileRule does, without its test module: the same broadcasts to profileinstaller, which
is in the app already, and `pm dump-profiles`.
"""
import argparse
import pathlib
import re
import subprocess
import sys
import time

sys.dont_write_bytecode = True  # no __pycache__ next to the scripts

import frames  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "app/src/main/baselineProfiles"
APK = ROOT / "app/build/outputs/apk/perf/app-perf.apk"
RECEIVER = "androidx.profileinstaller.ProfileInstallReceiver"
RULE = re.compile(r"^(?P<flags>[HSP]*)(?P<name>L[^;+]+;(?:->[^+\s]+)?)")


def run(*command):
    subprocess.run(command, cwd=ROOT, check=True)


def broadcast(package, action, expected, extras=""):
    """profileinstaller answers with a result code; 0 means nobody received it."""
    out = frames.shell(f"am broadcast -a androidx.profileinstaller.action.{action} {extras} {package}/{RECEIVER}")
    if f"result={expected}" not in out:
        sys.exit(f"{action}: expected result {expected}, got: {out.strip()}")


def rules(text):
    """Method and class rules. Dropped: inline caches (the part after '+') and array classes, which older Android cannot read.
    Every method counts as hot: Android compiles only hot ones, and one recording is too short to tell."""
    found = set()
    for line in text.splitlines():
        m = RULE.match(line.strip())
        if m:
            found.add(("HSP" if "->" in m["name"] else "") + m["name"])
    return found


def dump(package):
    broadcast(package, "SAVE_PROFILE", 12)
    time.sleep(3)
    file = f"/data/misc/profman/{package}-primary.prof.txt"
    said = frames.shell(f"pm dump-profiles --dump-classes-and-methods {package}")
    found = rules(frames.shell(f"cat {file}; rm -f {file}"))
    if not found:
        sys.exit(f"no profile: {said.strip()}")
    return found


def write(name, found):
    OUT.mkdir(parents=True, exist_ok=True)
    ordered = sorted(found, key=lambda r: (r[r.index("L"):], r))
    (OUT / name).write_text("\n".join(ordered) + "\n")
    ours = sum("Lapp/damail/" in r for r in ordered)
    print(f"{name}: {len(ordered)} rules, {ours} of the app itself")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--no-build", action="store_true", help="the unminified perf build is installed already")
    p.add_argument("package", nargs="?", default="app.damail.android.debug.perf")
    p.add_argument("steps", nargs="*")
    a = p.parse_args()
    if not a.package.endswith(".perf"):
        sys.exit("perf builds only")
    if int(frames.shell("getprop ro.build.version.sdk").strip() or 0) < 33:
        sys.exit("needs Android 13 or later")
    todo = frames.script(a.package, a.steps) if a.steps else None

    if not a.no_build:
        run("tools/gradlew-locked", ":app:assemblePerf", "-Pdamail.unminified=true")
        run("adb", "install", "-r", str(APK))

    # Without the skip file, profileinstaller would add the profiles of the libraries to the recording.
    broadcast(a.package, "SKIP_FILE", 10, "-e EXTRA_SKIP_FILE_OPERATION WRITE_SKIP_FILE")
    try:
        frames.shell(f"am force-stop {a.package}; cmd package compile --reset {a.package}")
        frames.shell(f"am start -W -n {a.package}/app.damail.android.MainActivity")
        time.sleep(6)
        if not frames.in_front(a.package):
            sys.exit(f"{a.package} is not in front")
        startup = dump(a.package)

        if todo:
            if subprocess.run(["adb", "shell", todo], capture_output=True, check=False).returncode == 3:
                sys.exit(f"{a.package} went to the back, stopped")
        else:
            input("Use the app now: every kind of page, scrolling, opening, going back. Then press Enter. ")
        time.sleep(5)
        everything = dump(a.package)
    finally:
        broadcast(a.package, "SKIP_FILE", 11, "-e EXTRA_SKIP_FILE_OPERATION DELETE_SKIP_FILE")
    write("startup-prof.txt", startup)
    write("baseline-prof.txt", startup | everything)


if __name__ == "__main__":
    main()
