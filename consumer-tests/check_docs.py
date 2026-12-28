"""Check KDoc for map entry points, scene declarations and tile sources and optionally the published source JARs."""
import argparse
from pathlib import Path
import re
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent.parent
# Function-valued parameters are formatted one per line. Simple signatures can also be inline.
COMPOSABLE = ("TileMap", "TileMapTheme", "OsmMap", "OsmAttribution", "rememberOsmTileSource",
              "MapReticle", "rememberUrlTileSource", "rememberMarkerClusters", "rememberMbTiles")
SCENE = ("circle", "polygon", "marker", "draggableMarker", "locationPicker", "markers", "polyline", "clusteredMarkers", "tileOverlay", "xyzTileSource", "withMbTiles")
NAMES = "|".join(COMPOSABLE + SCENE)
DECLARATION = rf"^ *(?:suspend )?fun (?P<generic><[^>\n]+> )?(?:MapScope<(?:P|GeoPoint|PixelPoint)>\.)?(?P<name>{NAMES})\("
SIGNATURE = re.compile(DECLARATION + r"(?:\n(?P<params>.*?)^ *\)|(?P<inline>[^\n]+)\):)", re.S | re.M)


def check(path):
    source = path.read_text(encoding="utf8")
    signatures = list(SIGNATURE.finditer(source))
    if not signatures or len(signatures) != len(re.findall(DECLARATION, source, re.M)):
        raise ValueError(f"Unrecognized declaration in {path}")
    for signature in signatures:
        line = source.count("\n", 0, signature.start()) + 1
        before = source[:signature.start()].rsplit("/**", 1)[-1]
        doc, _, annotations = before.partition("*/")
        expected = "@Composable" if signature["name"] in COMPOSABLE else ""
        annotations = re.sub(r"^@OptIn\(.*\)$", "", annotations, flags=re.M)
        if annotations.strip() != expected:
            raise ValueError(f"{path}:{line} missing KDoc on public declaration")
        params = re.findall(r"[<,]\s*(\w+)", signature["generic"] or "")
        # A multiline declaration may group simple parameters on the same line.
        # Keep commas inside generics and function types attached to their parameter.
        arguments = re.split(r",\s*(?=\w+\s*:(?!:))", signature["inline"] or signature["params"])
        for argument in arguments:
            name, sep, _ = argument.strip().partition(":")
            if not sep or not name.isidentifier():
                raise ValueError(f"Check parameter formatting on {path}:{line}")
            params.append(name)
        documented = re.findall(r"^\s*\* @param (\w+) +[^\s]", doc, re.M)
        if params != documented:
            raise ValueError(f"{path}:{line} expected {params}, got {documented}")
        print(f"{path.name}:{line} {len(params)} documented parameters including type parameters")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path)
    args = parser.parse_args()
    declarations = {
        "tilemap": ("api/TileMap.kt", "api/TileMapStyle.kt", "api/TileOverlay.kt", "api/MapScope.kt", "api/DraggableMarker.kt", "api/LocationPicker.kt", "api/MarkerClusters.kt",
                    "api/Shapes.kt", "api/InteractiveLine.kt", "tiles/TileSource.kt"),
        "tilemap-mbtiles": ("MbTiles.kt",),
        "tilemap-ktor": ("UrlTileSource.kt", "OsmMap.kt", "OsmTileSource.kt", "TileDiskCache.kt"),
    }
    for module, files in declarations.items():
        android_only = module == "tilemap-mbtiles"
        common = ROOT / module / ("src/main" if android_only else "src/commonMain")
        for declaration in files:
            check(common / "kotlin/dev/tilemap" / declaration)
        if not args.repo:
            continue
        for suffix in (("",) if android_only else ("", "-android", "-desktop")):
            folder = args.repo / "dev/tilemap" / (module + suffix) / "0.1.0-SNAPSHOT"
            jar, = folder.glob("*-sources.jar")
            with ZipFile(jar) as sources:
                for src in (common / "kotlin/dev/tilemap").rglob("*.kt"):
                    relative = src.relative_to(common / "kotlin")
                    if "internal" in relative.parts:
                        continue
                    published = sources.read(("" if android_only else "commonMain/") + relative.as_posix()).decode("utf8")
                    if published.replace("\r\n", "\n") != src.read_text(encoding="utf8"):
                        raise ValueError(f"{jar.name}: stale file {relative}")
            print(f"{jar.name} matches public sources")


if __name__ == "__main__":
    main()
