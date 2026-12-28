"""Run installed-APK contracts on one explicitly selected, unlocked test device."""
import argparse
from datetime import datetime
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[1]
SDK = os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT')
ADB = shutil.which("adb") or (str(Path(SDK)/"platform-tools"/("adb.exe" if os.name=="nt" else "adb")) if SDK else None)
PACKAGES = {"app":"dev.tilemap.androidexample", "network":"dev.tilemap.networkexample"}


def main(argv=None, *, lab_project=None, on_folder=None):
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--install",action="store_true",help="Install/update debug sample and test APKs")
    parser.add_argument("--cycles",type=int,default=30,choices=None)
    parser.add_argument("--repeat",type=int,default=1)
    parser.add_argument("--fixture",help="HTTPS test origin serving device/fixture.py, without a trailing slash")
    parser.add_argument("--transfers",type=int,default=0)
    parser.add_argument("--only",choices=["app","network","both"],default="both")
    args = parser.parse_args(argv)
    if lab_project is not None and args.only != "network":
        parser.error("USB fixture is only for the network tests")
    if not ADB:
        parser.error("Set ANDROID_HOME or put adb on PATH")
    if not 1 <= args.cycles <= 1000 or not 1 <= args.repeat <= 100 or not 0 <= args.transfers <= 100000:
        parser.error("cycles 1..1000, repeat 1..100, transfers 0..100000")
    if args.fixture:
        if not re.fullmatch(r"https://[A-Za-z0-9.-]+(?::[0-9]{1,5})?",args.fixture) or args.only=="app":
            parser.error("Expected HTTPS test origin without query, user information or path, and network suite")
        if urlsplit(args.fixture).port == 0:
            parser.error("Invalid port")
    elif args.transfers:
        parser.error("Traffic generator needs an explicit --fixture")
    folder = ROOT/"build/device-runs"/datetime.now().strftime("%Y%m%d-%H%M%S-%f")
    folder.mkdir(parents=True)
    if on_folder is not None:
        on_folder(folder)
    print(f"Results: {folder}",flush=True)

    def adb(*cmd, timeout=180):
        run = subprocess.run([ADB,"-s",args.serial,*cmd],capture_output=True,text=True,encoding="utf-8",
                             errors="replace",timeout=timeout)
        text = run.stdout + run.stderr
        if run.returncode:
            raise SystemExit(text[-1500:])
        return text.strip()

    if adb("get-state") != "device":
        raise SystemExit("Selected device is unavailable")
    meta = [adb("shell","getprop",prop) for prop in ("ro.product.model","ro.build.version.sdk")]
    meta += [adb("shell","wm","size"),adb("shell","wm","density"),
             f"cycles={args.cycles} repeat={args.repeat} transfers={args.transfers}"]
    (folder/"environment.txt").write_text("\n".join(meta)+"\n",encoding="utf8")
    if args.transfers:
        print(f"Planned heavy payload ~{args.transfers*args.repeat*196992/1e6:.1f} MB plus transport.",flush=True)
    failures = []
    for module,pkg in PACKAGES.items():
        if args.only not in ("both",module):
            continue
        if args.install:
            base = (lab_project or ROOT)/module/"build/outputs/apk"
            for file in [base/f"debug/{module}-debug.apk",base/f"androidTest/debug/{module}-debug-androidTest.apk"]:
                if not file.exists():
                    raise SystemExit(f"Build first: missing {file}")
                result = adb("install","-r",str(file))
                if "Success" not in result:
                    raise SystemExit(result)
        suites = ([("DeviceContractTest",["cycles",str(args.cycles)],max(240,args.cycles*3)),
                   ("MarkerAccessibilityTest",[],180)] if module=="app" else
                  [("DeviceNetworkTest#offlineInterceptConnectionErrorAndReturn",[],180)])
        if module=="network" and args.fixture:
            suites += [("DeviceNetworkTest#controlledHttpsMatrix",["fixtureBase",args.fixture],600)]
            if args.transfers:
                suites += [("DeviceNetworkTest#sustainedTrafficOnOwnedFixture",
                            ["fixtureBase",args.fixture,"transfers",str(args.transfers)],120+30*args.transfers)]
        app_id = pkg + ".lab" if lab_project is not None else pkg
        if args.install:
            # Some OEMs defer the first Activity launch while completing an APK installation.
            launch = adb("shell","am","start","-W","-S","-n",app_id+"/"+pkg+".MainActivity")
            if "Status: ok" not in launch:
                raise SystemExit("Test Activity did not start: "+launch[-500:])
            time.sleep(2)
        for n in range(1,args.repeat+1):
            for name,params,limit in suites:
                suffix = f"{module}-{n}-{name.replace('#','-')}"
                extra = [x for i in range(0,len(params),2) for x in ("-e",*params[i:i+2])]
                output = adb("shell","am","instrument","-w","-e","class",pkg+"."+name,*extra,
                             app_id+".test/androidx.test.runner.AndroidJUnitRunner",timeout=limit)
                if args.fixture:
                    output = output.replace(args.fixture,"<fixture>")
                (folder/(suffix+".txt")).write_text(output,encoding="utf8")
                ok = re.search(r"OK \([1-9]\d* tests?\)",output) and "FAILURES" not in output
                print(suffix,"PASS" if ok else "FAIL",flush=True)
                if not ok:
                    failures.append(suffix)
    if failures:
        raise SystemExit("Failed: "+", ".join(failures))
    return folder


if __name__ == "__main__":
    main()
