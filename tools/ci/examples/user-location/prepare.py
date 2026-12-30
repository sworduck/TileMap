"""Generate a standalone Android or KMP sample using Maven Central by default."""
import argparse
from pathlib import Path
import runpy
import shutil

root = Path(__file__).resolve().parents[4]
here = root / "examples/user-location"
src = here / "src/main/kotlin/example"
tools = runpy.run_path(str(root / "consumer-tests/prepare.py"))
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("kind", choices=["android", "kmp", "legacy"])
parser.add_argument("output", type=Path)
tools["repository_arg"](parser)
parser.add_argument("--fixture", action="store_true", help="One local test PNG, no network permission")
args = parser.parse_args()
out, repo = args.output.resolve(), tools["resolve_repo"](args)
shared = args.kind != "android"
tools["generate"](out, repo, shared, True, agp8=True, legacy_kmp=args.kind == "legacy", project_only=True)
if repo:
    rel = Path("dev/tilemap/tilemap-location")
    shutil.copytree(repo / rel, out / "repository" / rel)
    tools["write_verification"](out)
app = out / "app/src/main"
activity = app / "kotlin/example/MainActivity.kt"
ui = (out / "shared/src/commonMain" if shared else app) / "kotlin/example"
activity.parent.mkdir(parents=True, exist_ok=True)
ui.mkdir(parents=True, exist_ok=True)
shutil.copy2(src / "LocationMap.kt", ui / "LocationMap.kt")
code = (src / "MainActivity.kt").read_text(encoding="utf8")
gradle = out / "app/build.gradle.kts"
build = gradle.read_text(encoding="utf8").replace("dependencies {",
    'dependencies {\n    ' + tools["dependency"](repo, "tilemap-location"), 1)
build = build.replace("dev.tilemap.check.", "dev.tilemap.position.")
gradle.write_text(build, encoding="utf8")
manifest = app / "AndroidManifest.xml"
xml = manifest.read_text(encoding="utf8").replace("    <application", """    <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
    <application""").replace('android:label="TileMap"', 'android:label="TileMap Position"')
if args.fixture:
    xml = xml.replace('<manifest ', '<manifest xmlns:tools="http://schemas.android.com/tools" ', 1)
    xml = xml.replace('android.permission.INTERNET" />', 'android.permission.INTERNET" tools:node="remove" />')
    (app / "assets").mkdir(exist_ok=True)
    shutil.copy2(root / "sample/fixtures/A/0/0/0.png", app / "assets/plan.png")
    # Only the offline test build injects tiles. The public activity uses OsmMap defaults.
    call = "LocationMap(reading.location, enabled = enabled)"
    if code.count(call) != 1:
        raise ValueError("Cannot inject the offline location fixture")
    code = code.replace(call, """LocationMap(reading.location, enabled = enabled, source = remember {
                    val tile by lazy { assets.open("plan.png").use { it.readBytes() } }
                    xyzTileSource("local", 0..16) { tile }
                })""")
activity.write_text(code, encoding="utf8")
manifest.write_text(xml, encoding="utf8")
print(out)
