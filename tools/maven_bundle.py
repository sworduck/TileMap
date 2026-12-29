"""Export a local Maven repository, the README examples and their offline tiles."""
import argparse
import runpy
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

root = Path(__file__).resolve().parents[1]
android = root / "android-only"
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--repo", type=Path, default=android / "repository")
parser.add_argument("--output", type=Path, default=root / "build/distributions/TileMap-local-maven.zip")
args = parser.parse_args()
output = args.output
output.parent.mkdir(parents=True, exist_ok=True)
maven = args.repo / "dev/tilemap"
examples = runpy.run_path(str(root / "tools/readme_examples.py"))["examples"]()
with ZipFile(output, "w", ZIP_DEFLATED) as archive:
    install = (root / "docs/local-install.md").read_text(encoding="utf8")
    archive.writestr("README.md", install.replace("../consumer-tests/mbtiles/", "").replace("../examples/geometry-editor/API.md", "editor.md"))
    for filename in ("LICENSE", "LICENSES/Apache-2.0.txt", "NOTICE"):
        archive.write(root / filename, filename)
    editor = root / "examples/geometry-editor"
    archive.write(editor / "API.md", "editor.md")
    archive.write(root / "examples/simple-editor/src/main/kotlin/example/SimpleScreen.kt", "SimpleScreen.kt")
    archive.write(editor / "src/main/kotlin/example/CustomTrack.kt", "CustomTrack.kt")
    archive.write(root / "consumer-tests/RoadScreen.kt", "RoadScreen.kt")
    archive.write(root / "consumer-tests/ZoomRoads.kt", "ZoomRoads.kt")
    archive.write(root / "consumer-tests/mbtiles/OfflineMap.kt", "OfflineMap.kt")
    archive.write(root / "docs/mbtiles.md", "mbtiles.md")
    archive.write(root / "docs/location-picker.md", "location-picker.md")
    location = (root / "docs/user-location.md").read_text(encoding="utf8")
    archive.writestr("user-location.md", location.replace("../examples/user-location/src/main/kotlin/example/", "location/").replace("local-install.md", "README.md").split("## Сборка примера из исходников")[0])
    for file in ("MainActivity.kt", "LocationMap.kt"):
        archive.write(root / "examples/user-location/src/main/kotlin/example" / file, "location/" + file)
    drag = (root / "docs/draggable-markers.md").read_text(encoding="utf8")
    drag = drag.replace("../README.ru.md#перенос-маркера", "MovePinMap.kt")
    archive.writestr("draggable-markers.md", drag.split("[Стенд проверки Android")[0])
    archive.write(root / "consumer-tests/RoadMap.kt", "RoadMap.kt")
    for name, code in examples.items():
        archive.writestr(name, code)
    for doc, section, name in (("docs/features.md", "## OSM", "Places.kt"),
                               ("docs/features.md", "## Выбор совпадающих маркеров", "StationMap.kt"),
                               ("docs/features.md", "## Круги и полигоны", "DeliveryMap.kt")):
        snippet = (root / doc).read_text(encoding="utf8").split(section)[1].split("~~~kotlin")[1].split("~~~")[0]
        archive.writestr(name, "package example.readme\n" + snippet)
    for path in sorted((android / "notices").glob("*")):
        if path.is_file() and path.suffix in {".md", ".csv", ".txt"}:
            archive.write(path, "notices/" + path.name)
    plan = root / "sample/fixtures/city"
    for path in sorted(plan.glob("*/*/*.png")):
        archive.write(path, "editor-city/" + path.relative_to(plan).as_posix())
    assets = root / "sample/fixtures/A"
    for path in sorted(assets.glob("*/*/*.png")):
        archive.write(path, "city/" + path.relative_to(assets).as_posix())
    for module in ("tilemap", "tilemap-ktor", "tilemap-roads", "tilemap-editor", "tilemap-mbtiles", "tilemap-location"):
        android_only = module in ("tilemap-mbtiles", "tilemap-location")
        for suffix in (("",) if android_only else ("", "-android", "-desktop")):
            folder = maven / (module + suffix) / "0.1.0-SNAPSHOT"
            stem = folder / (folder.parent.name + "-" + folder.name)
            for ext in (".pom", ".module", "-sources.jar", ".aar" if android_only or suffix == "-android" else ".jar"):
                if not Path(str(stem) + ext).is_file():
                    raise SystemExit(f"Publish {folder.parent.name} before packaging")
            for path in sorted([folder.parent / "maven-metadata-local.xml", *folder.iterdir()]):
                if path.suffix in {".aar", ".jar", ".module", ".pom", ".json", ".xml"}:
                    archive.write(path, Path("repository") / path.relative_to(args.repo))
with ZipFile(output) as archive:
    if archive.testzip() is not None:
        raise SystemExit("Corrupt ZIP")
print(output)
