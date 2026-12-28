"""Compile public API call sites without an included build or a device."""
import argparse
import os
from pathlib import Path
import subprocess
import sys
import xml.etree.ElementTree as ET

here = Path(__file__).resolve().parent
modules = ["tilemap", "tilemap-ktor", "tilemap-roads", "tilemap-editor", "tilemap-mbtiles"]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("output", type=Path)
parser.add_argument("--repo", type=Path, required=True)
parser.add_argument("--offline", action="store_true")
parser.add_argument("--release", action="store_true", help="Also shrink the three combined applications with R8")
args = parser.parse_args()
args.output.mkdir(parents=True, exist_ok=False)
for case in modules + ["tilemap-location", "android","kmp","legacy"]:
    isolated = case in modules or case == "tilemap-location"
    directory = (args.output / case).resolve()
    generator = "isolated.py" if isolated else "prepare.py"
    subprocess.run([sys.executable,"-B",str(here/generator),case,str(directory),"--repo",str(args.repo.resolve()),
                    *([] if isolated else ["--with-location"])],check=True)
    tasks = [":app:assembleDebug", ":app:checkConsumer" if isolated else ":app:checkFive"]
    if not isolated and args.release:
        tasks.append(":app:assembleRelease")
    if case in ("kmp","legacy"):
        tasks.append(":shared:compileKotlinDesktop")
    wrapper = directory / ("gradlew.bat" if os.name=="nt" else "gradlew")
    subprocess.run([str(wrapper),"-p",str(directory),*tasks,"--dependency-verification=strict",
        "--no-configuration-cache","--max-workers=2",*(["--offline"] if args.offline else [])],check=True)
    for graph in ("debugRuntimeClasspath","releaseRuntimeClasspath"):
        rows = (directory/f"app/build/graphs/{graph}.txt").read_text(encoding="utf8").splitlines()
        actual = {row.split(":")[1] for row in rows if row.startswith("dev.tilemap:")}
        expected = {"tilemap","tilemap-android"}
        for name in [case] if isolated else modules + ["tilemap-location"]:
            expected.add(name)
            if name not in ("tilemap-mbtiles", "tilemap-location"):
                expected.add(name+"-android")
        if actual != expected:
            raise RuntimeError((case, graph, actual, expected))
        if isolated and case != "tilemap-ktor" and any(row.startswith(("io.ktor:", "com.squareup.okhttp3:")) for row in rows):
            raise RuntimeError((case, graph, "unexpected network dependencies"))
        if case == "tilemap-location" and any(row.startswith("com.google.android.gms:") for row in rows):
            raise RuntimeError((case, graph, "unexpected Play Services dependency"))
    if case == "tilemap-location":
        manifests = list((directory / "app/build/intermediates").glob("merged_manifest*/debug/**/AndroidManifest.xml"))
        if not manifests:
            raise RuntimeError("Missing merged Android manifest for the isolated location app")
        for manifest in manifests:
            for element in ET.parse(manifest).getroot():
                if not element.tag.startswith("uses-permission"):
                    continue
                permission = element.get("{http://schemas.android.com/apk/res/android}name", "")
                if permission in {"android.permission.INTERNET", "android.permission.ACCESS_COARSE_LOCATION",
                                  "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION"}:
                    raise RuntimeError((case, "permission must be declared by the app", permission))
    print("PASS", case, flush=True)
