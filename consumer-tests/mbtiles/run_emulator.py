"""Install the disposable Release build on a dedicated emulator. Collect only this app's log."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import time

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("kind", choices=["android", "kmp"])
parser.add_argument("project", type=Path)
parser.add_argument("--serial", required=True)
parser.add_argument("--real-files", action="store_true")
args = parser.parse_args()
if not re.fullmatch(r"emulator-[0-9]+", args.serial):
    parser.error("Use a dedicated emulator")
tool = Path(os.environ["ANDROID_HOME"])/"platform-tools"/("adb.exe" if os.name == "nt" else "adb")
package = "dev.tilemap.offlinecheck." + args.kind + ".local"


def adb(*command):
    return subprocess.run([str(tool), "-s", args.serial, *map(str, command)], check=True,
                          timeout=120, capture_output=True, text=True, encoding="utf8",
                          errors="replace").stdout.strip()


apk = args.project/"app/build/outputs/apk/release/app-release.apk"
assert "Success" in adb("install", "--no-streaming", "-r", "-t", apk)
print(args.kind, "API", adb("shell", "getprop", "ro.build.version.sdk"), flush=True)
try:
    adb("shell", "am", "start", "-W", "-S", "-n", package+"/example.MainActivity")
    pid = adb("shell", "pidof", package)
    assert pid.isdigit()
    deadline = time.monotonic() + 110
    while True:
        log = adb("logcat", "--pid="+pid, "-d", "-v", "raw", "ArchiveCheck:I", "AndroidRuntime:E", "*:S")
        if "FAIL " in log or "FATAL EXCEPTION" in log or time.monotonic() > deadline:
            raise RuntimeError(log[:1800])
        if "PASS" in log.splitlines():
            assert "middle-only raster recovery TMS XYZ view bounded exhaustive OK" in log
            assert "corrupt-preserved OK" in log
            assert "scope closed after return and cancellation OK" in log
            assert "compose retry reuse revision switch dispose OK" in log
            assert "100 reopens, 8 active readers, leaked descriptors=0 OK" in log
            if args.real_files:
                assert log.count("map ") == 6 and log.count("overlay z=") == 2 and "failed=2" in log
            print(log)
            break
        time.sleep(.5)
finally:
    adb("shell", "am", "force-stop", package)
