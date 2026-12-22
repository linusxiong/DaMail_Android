#!/usr/bin/env python3
"""Frame times of a scripted interaction on a connected device, from `dumpsys gfxinfo`.

    tools/perf/frames.py [--runs 3] [--label inbox] PACKAGE STEP...

Steps (coordinates in pixels; look them up before, a UI dump during the run would disturb it):
    fling:X1,Y1,X2,Y2,MS[*N]   N swipes with a short pause between them
    tap:X,Y    back    wait:MS

The package has to be in front already; the script stops if it is not. Measure `perf` builds only, a debug build is several
times slower: `tools/gradlew-locked :app:assemblePerf`. Prints one line per run and the median of all runs. "late" are
the frames that missed their deadline, "ui"/"draw" how often the UI thread or the recording of draw commands was slow.
"""
import argparse
import re
import statistics
import subprocess
import sys

FIELDS = {
    "frames": r"Total frames rendered: (\d+)",
    "late": r"Number Frame deadline missed: (\d+)",
    "vsync": r"Number Missed Vsync: (\d+)",
    "ui": r"Number Slow UI thread: (\d+)",
    "draw": r"Number Slow issue draw commands: (\d+)",
    "p50": r"\n50th percentile: (\d+)ms",
    "p90": r"\n90th percentile: (\d+)ms",
    "p95": r"\n95th percentile: (\d+)ms",
    "p99": r"\n99th percentile: (\d+)ms",
    "gpu90": r"90th gpu percentile: (\d+)ms",
}


def shell(command):
    return subprocess.run(["adb", "shell", command], capture_output=True, text=True, check=False).stdout


def in_front(package):
    window = shell("dumpsys window")
    app = (re.findall(r"mFocusedApp=.*? u\d+ ([\w.]+)/", window) or [""])[-1]
    focus = (re.findall(r"mCurrentFocus=(.*)", window) or [""])[-1]
    return app == package and package in focus


def script(package, steps):
    """One shell script for the device: over Wi-Fi a separate adb call per step would add its own pauses. Each input first
    looks whether the package still is in front, so nothing lands in an app its owner has just switched to."""
    ours = f"dumpsys window | grep mCurrentFocus | grep -q ' {package}/' || exit 3"
    out = []
    for step in steps:
        name, _, rest = step.partition(":")
        if name == "fling":
            spec, _, times = rest.partition("*")
            swipe = "input swipe " + spec.replace(",", " ")
            out += [ours, swipe, "sleep 0.3"] * int(times or 1)
        elif name == "tap":
            out += [ours, "input tap " + rest.replace(",", " ")]
        elif name == "back":
            out += [ours, "input keyevent 4"]
        elif name == "wait":
            out.append(f"sleep {int(rest) / 1000}")
        else:
            sys.exit(f"unknown step: {step}")
    return "; ".join(out + ["sleep 0.6"])


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--runs", type=int, default=3)
    p.add_argument("--label", default="run")
    p.add_argument("package")
    p.add_argument("steps", nargs="+")
    a = p.parse_args()
    todo = script(a.package, a.steps)
    rows = []
    for n in range(a.runs):
        if not in_front(a.package):
            sys.exit(f"{a.package} is not in front")
        shell(f"dumpsys gfxinfo {a.package} reset")
        if subprocess.run(["adb", "shell", todo], capture_output=True, check=False).returncode == 3:
            sys.exit(f"{a.package} went to the back, stopped")
        text = shell(f"dumpsys gfxinfo {a.package}")
        row = {k: int((re.search(r, text) or [0, 0])[1]) for k, r in FIELDS.items()}
        rows.append(row)
        print(f"{a.label} #{n + 1}", *(f"{k}={v}" for k, v in row.items()))
    print(f"{a.label} median", *(f"{k}={statistics.median(r[k] for r in rows):g}" for k in FIELDS))


if __name__ == "__main__":
    main()
