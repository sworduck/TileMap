"""Create a standalone consumer with an optional Android location adapter. Shared code never references the Android archive API."""
import argparse
from pathlib import Path
import runpy
import shutil
import sqlite3

here = Path(__file__).resolve().parent
root = here.parents[1]
consumer = runpy.run_path(str(root / "consumer-tests/prepare.py"))
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("kind", choices=["android", "kmp", "legacy"])
parser.add_argument("output", type=Path)
consumer["repository_arg"](parser)
parser.add_argument("--agp9", action="store_true", help="Use the repository toolchain with built-in Android Kotlin")
parser.add_argument("--diagnostics", action="store_true")
parser.add_argument("--with-location", action="store_true", help="Also compile the Android location adapter")
args = parser.parse_args()
out, repo = args.output.resolve(), consumer["resolve_repo"](args)
kmp = args.kind != "android"
consumer["generate"](out, repo, kmp, network=True, roads=True, editor=True,
                     agp8=not args.agp9, legacy_kmp=args.kind == "legacy", project_only=True)
if repo:
    module = Path("dev/tilemap/tilemap-mbtiles")
    shutil.copytree(repo / module, out / "repository" / module)
    if args.with_location:
        adapter = Path("dev/tilemap/tilemap-location")
        shutil.copytree(repo / adapter, out / "repository" / adapter)
    consumer["write_verification"](out)
app = out / "app/src/main"
ui = out / "shared/src/commonMain" if kmp else app
for folder, package, file in [(app, "example", "MainActivity.kt"), (ui, "audit", "Screen.kt")]:
    target = folder / "kotlin" / package / file
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(here / file, target)
build = out / "app/build.gradle.kts"
source = build.read_text(encoding="utf8").replace('namespace = "dev.tilemap.check.', 'namespace = "dev.tilemap.audit7.')
source = source.replace("dependencies {", 'dependencies {\n    ' + consumer["dependency"](repo, "tilemap-mbtiles"), 1)
source += """
tasks.register("checkFive") {
    dependsOn("checkConsumer")
    doLast {
        for (graph in listOf("debugRuntimeClasspath", "releaseRuntimeClasspath")) {
            val modules = layout.buildDirectory.file("graphs/$graph.txt").get().asFile.readLines()
            for (name in listOf("tilemap-android","tilemap-ktor-android","tilemap-roads-android",
                                "tilemap-editor-android","tilemap-mbtiles")) {
                check(modules.count { it.startsWith("@group:$name:") } == 1)
            }
        }
    }
}
"""
if args.with_location:
    source = source.replace("dependencies {", 'dependencies {\n    ' + consumer["dependency"](repo, "tilemap-location"), 1)
    source = source.replace('"tilemap-editor-android","tilemap-mbtiles"))',
                            '"tilemap-editor-android","tilemap-mbtiles","tilemap-location"))')
    activity = app / "kotlin/example/MainActivity.kt"
    activity.write_text(activity.read_text(encoding="utf8").replace("            val source = if (show) {",
        "            dev.tilemap.location.rememberAndroidLocation(enabled = false)\n            val source = if (show) {"), encoding="utf8")
build.write_text(source.replace("@group", consumer["coordinates"](repo)[0]), encoding="utf8")
city = app / "assets/city"
shutil.copytree(root / "sample/fixtures/A", city)
db = sqlite3.connect(app / "assets/plan.mbtiles")
try:
    with db:
        db.execute("CREATE TABLE metadata(name TEXT, value TEXT)")
        db.executemany("INSERT INTO metadata VALUES (?,?)", [("name","Audit"),("format","png"),("minzoom","0"),("maxzoom","2")])
        db.execute("CREATE TABLE tiles(zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB, PRIMARY KEY(zoom_level,tile_column,tile_row))")
        for image in sorted(city.glob("*/*/*.png")):
            z, x, y = map(int, image.relative_to(city).with_suffix("").parts)
            db.execute("INSERT INTO tiles VALUES (?,?,?,?)", (z,x,2**z-1-y,image.read_bytes()))
finally:
    db.close()

if args.diagnostics:
    shutil.copy2(here / "Diagnostics.kt", app / "kotlin/example/MainActivity.kt")
    mixed = app / "assets/mixed.mbtiles"
    shutil.copy2(app / "assets/plan.mbtiles", mixed)
    db = sqlite3.connect(mixed)
    try:
        with db:
            db.execute("UPDATE metadata SET value='3' WHERE name='maxzoom'")
            db.execute("UPDATE tiles SET tile_data=?", (b"broken",))
            png = (city / "0/0/0.png").read_bytes()
            db.executemany("INSERT INTO tiles VALUES (3,?,?,?)", [(x,y,png) for x in range(8) for y in range(8)])
    finally:
        db.close()
