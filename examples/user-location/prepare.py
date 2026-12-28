"""Generate a standalone Android or KMP sample from a local Maven repository."""
import argparse
from pathlib import Path
import runpy
import shutil

here = Path(__file__).resolve().parent
root = here.parents[1]
tools = runpy.run_path(str(root / "consumer-tests/prepare.py"))
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("kind", choices=["android", "kmp", "legacy"])
parser.add_argument("output", type=Path)
parser.add_argument("--repo", type=Path, required=True)
parser.add_argument("--fixture", action="store_true", help="One local test PNG, no network permission")
args = parser.parse_args()
out, repo = args.output.resolve(), args.repo.resolve()
shared = args.kind != "android"
tools["generate"](out, repo, shared, True, agp8=True, legacy_kmp=args.kind == "legacy", project_only=True)
rel = Path("dev/tilemap/tilemap-location")
shutil.copytree(repo / rel, out / "repository" / rel)
tools["write_verification"](out)
app = out / "app/src/main"
activity = app / "kotlin/example/MainActivity.kt"
ui = (out / "shared/src/commonMain" if shared else app) / "kotlin/example"
activity.parent.mkdir(parents=True, exist_ok=True)
ui.mkdir(parents=True, exist_ok=True)
shutil.copy2(here / "LocationMap.kt", ui / "LocationMap.kt")
code = (here / "MainActivity.kt").read_text(encoding="utf8")
gradle = out / "app/build.gradle.kts"
build = gradle.read_text(encoding="utf8").replace("dependencies {",
    'dependencies {\n    implementation("dev.tilemap:tilemap-location:0.1.0-SNAPSHOT")', 1)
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
    code = code.replace("val source: TileSource<GeoPoint>? = null", """val source = remember {
                val tile = assets.open("plan.png").use { it.readBytes() }
                xyzTileSource("local", 0..16) { tile }
            }""")
activity.write_text(code, encoding="utf8")
manifest.write_text(xml, encoding="utf8")
print(out)
