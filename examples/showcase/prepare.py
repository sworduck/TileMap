"""Generate the River Walk Android Studio project with a local copy of all six modules."""
import argparse
from pathlib import Path
import shutil
import sqlite3
import subprocess
import sys

here = Path(__file__).resolve().parent
root = here.parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("output", type=Path)
parser.add_argument("--repo", type=Path, required=True)
args = parser.parse_args()
dest = args.output.resolve()
if dest.exists():
    parser.error("Choose a new project directory")
subprocess.run([sys.executable, "-B", root / "consumer-tests/contracts/prepare.py", "android", dest,
                "--repo", args.repo.resolve(), "--with-location"], check=True)
app = dest / "app"
main = app / "src/main"
# Only replace files just generated in the new project.
(main / "kotlin/audit/Screen.kt").unlink()
for name in ("MainActivity.kt", "Routes.kt", "Screens.kt"):
    shutil.copy2(here / name, main / "kotlin/example" / name)
shutil.copy2(here / "README.md", dest / "README.md")
manifest = main / "AndroidManifest.xml"
xml = manifest.read_text(encoding="utf8").replace('android:label="TileMap"', 'android:label="TileMap Walk"')
xml = xml.replace("<application ", '<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />\n    <application ')
manifest.write_text(xml, encoding="utf8")
shutil.copy2(here / "app.gradle.kts", app / "build.gradle.kts")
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
