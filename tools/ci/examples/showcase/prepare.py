"""Generate the River Walk Android Studio project with all six modules from Maven Central by default."""
import argparse
from pathlib import Path
import runpy
import shutil
import sqlite3
import subprocess
import sys

root = Path(__file__).resolve().parents[4]
here = root / "examples/showcase"
src = here / "src/main/kotlin/example"
tools = runpy.run_path(str(root / "consumer-tests/prepare.py"))
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("output", type=Path)
tools["repository_arg"](parser)
args = parser.parse_args()
dest = args.output.resolve()
repo = tools["resolve_repo"](args)
if dest.exists():
    parser.error("Choose a new project directory")
subprocess.run([sys.executable, "-B", root / "consumer-tests/contracts/prepare.py", "android", dest,
                "--with-location", *(["--repo", repo] if repo else [])], check=True)
app = dest / "app"
main = app / "src/main"
# Only replace files just generated in the new project.
(main / "kotlin/audit/Screen.kt").unlink()
for name in ("MainActivity.kt", "Routes.kt", "Screens.kt"):
    shutil.copy2(src / name, main / "kotlin/example" / name)
guide = (here / "README.md").read_text(encoding="utf8").split("## Source")[0]
guide = guide.replace("[examples/](../), select **showcase**", "this directory, select **app**")
(dest / "README.md").write_text(guide.rstrip() + "\n", encoding="utf8")
manifest = main / "AndroidManifest.xml"
xml = manifest.read_text(encoding="utf8").replace('android:label="TileMap"', 'android:label="TileMap Walk"')
xml = xml.replace("<application ", '<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />\n    <application ')
manifest.write_text(xml, encoding="utf8")
script = (here / "build.gradle.kts").read_text(encoding="utf8")
# The standalone CI fixture installs its two assets under app/src/main/assets.
script = "".join(line for line in script.splitlines(keepends=True) if ".assets.srcDir(" not in line)
if repo:
    group, version = tools["coordinates"](repo)
    script = script.replace("io.github.sworduck", group).replace(":0.1.0\"", f":{version}\"")
(app / "build.gradle.kts").write_text(script, encoding="utf8")
settings = dest / "settings.gradle.kts"
settings.write_text(settings.read_text(encoding="utf8").replace('"MapAndroid"', '"RiverWalk"'), encoding="utf8")
city = main / "assets/city"
shutil.copytree(root / "sample/fixtures/city", city, dirs_exist_ok=True)
db = sqlite3.connect(main / "assets/plan.mbtiles")
try:
    with db:
        db.execute("DELETE FROM tiles")
        db.execute("DELETE FROM metadata")
        db.executemany("INSERT INTO metadata VALUES (?,?)", [
            ("name", "River Walk"), ("format", "png"), ("minzoom", "0"), ("maxzoom", "3")])
        for file in sorted(city.glob("*/*/*.png")):
            z, x, y = map(int, file.relative_to(city).with_suffix("").parts)
            db.execute("INSERT INTO tiles VALUES (?,?,?,?)", (z, x, 2**z - 1 - y, file.read_bytes()))
finally:
    db.close()
print(dest)
