"""Check the POM and actual archives of each local publication."""
import argparse
from pathlib import Path
import xml.etree.ElementTree as ET
from zipfile import ZipFile

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("repo", type=Path)
args = parser.parse_args()

mit = ("MIT License", "https://opensource.org/license/mit")
apache = ("Apache License, Version 2.0", "https://www.apache.org/licenses/LICENSE-2.0.txt")
modules = ("tilemap", "tilemap-ktor", "tilemap-roads", "tilemap-editor", "tilemap-mbtiles", "tilemap-location")
for name in modules:
    embedded = name in ("tilemap", "tilemap-ktor")
    licenses = [mit, apache] if embedded else [mit]
    entries = {"MIT.txt": "LICENSE"}
    if embedded:
        entries.update({"Apache-2.0.txt": "LICENSES/Apache-2.0.txt", "NOTICE": "NOTICE"})
    android = name in ("tilemap-mbtiles", "tilemap-location")
    for suffix in (("",) if android else ("", "-android", "-desktop")):
        module = name + suffix
        folder = args.repo / "dev/tilemap" / module / "0.1.0-SNAPSHOT"
        pom, = folder.glob("*.pom")
        actual = [(node.findtext("{*}name"), node.findtext("{*}url"))
                  for node in ET.parse(pom).findall("./{*}licenses/{*}license")]
        if actual != licenses:
            raise SystemExit(f"{module}: unexpected license metadata {actual}")
        for ext in ("-sources.jar", ".aar" if android or suffix == "-android" else ".jar"):
            with ZipFile(pom.with_name(pom.stem + ext)) as z:
                for filename, source in entries.items():
                    path = f"META-INF/dev.tilemap/{name}/{filename}"
                    if z.namelist().count(path) != 1 or z.read(path) != (root / source).read_bytes():
                        raise SystemExit(f"{module}{ext}: missing or stale {filename}")
        print(module, "POM, binary and sources OK")

for directory in ("android-only/notices", "tesmcomposemap/app/src/main/assets/notices"):
    if (root / directory / "TileMap-MIT.txt").read_text(encoding="utf8") != (root / "LICENSE").read_text(encoding="utf8"):
        raise SystemExit(f"Stale copy of the MIT license in {directory}")
