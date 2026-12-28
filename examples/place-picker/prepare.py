"""Generate a standalone sample consuming only the local library. No public tile requests."""
import argparse
from pathlib import Path
import runpy
import shutil

here = Path(__file__).resolve().parent
root = here.parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("kind", choices=("android", "kmp"))
parser.add_argument("output", type=Path)
parser.add_argument("--repo", type=Path, default=root / "android-only/repository")
args = parser.parse_args()
out = args.output.resolve()
kmp = args.kind == "kmp"
runpy.run_path(str(root / "consumer-tests/prepare.py"))["generate"](out, args.repo.resolve(), kmp, False)
build = out / "app/build.gradle.kts"
build.write_text(build.read_text(encoding="utf8").replace("dev.tilemap.check.", "dev.tilemap.picker."), encoding="utf8")
app = out / "app/src/main/kotlin/example"
ui = out / "shared/src/commonMain/kotlin/example" if kmp else app
(app / "CityMap.kt").unlink(missing_ok=True)
for name in ("MapScreen.kt", "ZoneMap.kt", "CityTiles.kt", "StationMap.kt", "DeliveryMap.kt"):
    (ui / name).unlink(missing_ok=True)
for source in (here / "common").glob("*.kt"):
    shutil.copy2(source, ui / source.name)
shutil.copy2(here / "MainActivity.kt", app / "MainActivity.kt")
assets = out / "app/src/main/assets"
for folder in ("city", "floor", "floor2"):
    shutil.copytree(root / "sample/fixtures" / folder, assets / folder, dirs_exist_ok=True)
guide = (here / "README.md").read_text(encoding="utf8").split("## Как собрать")[0]
(out / "README.md").write_text(guide + "Для Gradle выберите JDK 21. Проект использует compileSdk 36 и minSdk 24. Локальный снимок библиотеки уже включён в каталог repository. На первом запуске Gradle может загрузить зависимости.\n\nЭкран находится в [PlacePicker.kt](" +
    (ui / "PlacePicker.kt").relative_to(out).as_posix() + ").\n", encoding="utf8")
