"""Package a clean, standalone Android Studio project using Maven Central by default."""
import argparse
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import xml.etree.ElementTree as ET

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--local", action="store_true", help="Include a pinned local publication for -PtilemapLocal")
args = parser.parse_args()

repo = Path(__file__).resolve().parents[1]
root = repo / "android-only"
output = repo / "build/distributions/TileMap-Android-Studio.zip"
output.parent.mkdir(parents=True, exist_ok=True)
paths = {root/name for name in (
    ".gitignore", "README.md", "gradle.properties", "gradlew", "gradlew.bat",
    "gradle/verification-metadata.xml", "settings.gradle.kts", "build.gradle.kts", "app/build.gradle.kts", "network/build.gradle.kts"
)}
for name in ("README.md", "cases.csv", "fixture.py", "run.py", "usb_fixture.py"):
    paths.add(root / "device" / name)
for folder in ("gradle/wrapper", "app/src", "network/src", "notices"):
    paths.update(f for f in (root / folder).rglob("*") if f.is_file())
if args.local:
    maven = root / "repository/dev/tilemap"
    for name in ("tilemap", "tilemap-android", "tilemap-ktor", "tilemap-ktor-android"):
        module = maven / name
        poms = list(module.glob("*/*.pom"))
        if len(poms) != 1:
            raise SystemExit(f"Expected one version of {name}. Publish both libraries into a clean repository.")
        pom = ET.parse(poms[0])
        if pom.findtext("{*}artifactId") != name or pom.findtext("{*}licenses/{*}license/{*}name") != "MIT License":
            raise SystemExit(f"Unexpected publication: {name}")
        paths.update(f for f in module.rglob("*") if f.is_file() and f.suffix in
                     {".jar", ".aar", ".module", ".pom", ".xml", ".json"})
    if sum(p.suffix == ".aar" for p in paths) != 2:
        raise SystemExit("Missing Android AARs")
with ZipFile(output, "w", ZIP_DEFLATED) as archive:
    for filename in ("LICENSE", "LICENSES/Apache-2.0.txt", "NOTICE"):
        archive.write(repo / filename, "TileMapAndroid/" + filename)
    for p in sorted(paths):
        if p.is_symlink() or not p.resolve().is_relative_to(root.resolve()):
            raise SystemExit(f"Unexpected location: {p}")
        if p.suffix.lower() in {".apk", ".aab", ".jks", ".p12", ".key", ".pem", ".keystore", ".env"}:
            raise SystemExit(f"Unexpected input: {p}")
        archive.write(p, Path("TileMapAndroid") / p.relative_to(root))
with ZipFile(output) as archive:
    if archive.testzip() is not None:
        raise SystemExit("Corrupt Android bundle")
print(output)
