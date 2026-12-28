"""Run the drag and picker checks on an explicitly selected Android emulator."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import time

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("projects", type=Path)
parser.add_argument("--serial", required=True)
parser.add_argument("--kinds", nargs="+", choices=["android", "kmp"], default=["android", "kmp"])
parser.add_argument("--variant", choices=["debug", "release"], default="release")
args = parser.parse_args()
if not re.fullmatch(r"emulator-\d+", args.serial):
    parser.error("Specify a disposable emulator")
adb = Path(os.environ["ANDROID_HOME"]) / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")


def call(*cmd):
    return subprocess.check_output([str(adb), "-s", args.serial, *cmd], text=True, timeout=120).strip()


print("API", call("shell", "getprop", "ro.build.version.sdk"), flush=True)
for kind in args.kinds:
    variant = args.variant
    package = f"dev.tilemap.dragcheck.{kind}.local"
    apk = args.projects / kind / "app/build/outputs/apk" / variant / f"app-{variant}.apk"
    print(kind, variant, call("install", "--no-streaming", "-r", "-t", str(apk)), flush=True)
    try:
        start = call("shell", "am", "start", "-S", "-W", "-n", package + "/example.MainActivity")
        pid = call("shell", "pidof", package)
        if not pid.isdecimal():
            raise RuntimeError(start)
        for _ in range(90):
            time.sleep(1)
            log = call("logcat", "--pid=" + pid, "-d", "-v", "raw", "TileMapDrag:I", "AndroidRuntime:E", "*:S")
            if "FATAL EXCEPTION" in log:
                raise RuntimeError(log[-2400:])
            if re.search(r"^done \d+", log, re.M):
                print(log, flush=True)
                passed = re.findall(r"^(\w+) PASS events=", log, re.M)
                if "FAIL" in log or len(set(passed)) != 17 or "done 17" not in log:
                    raise RuntimeError("Drag or picker checks failed")
                break
        else:
            raise RuntimeError(("Drag or picker checks timed out", start, log))
    finally:
        call("shell", "am", "force-stop", package)
