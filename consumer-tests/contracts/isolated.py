"""Generate an ordinary Android project with just one direct TileMap dependency."""
import argparse
from pathlib import Path
import runpy
import shutil

here = Path(__file__).resolve().parent
root = here.parents[1]
consumer = runpy.run_path(str(root / "consumer-tests/prepare.py"))
cases = {
    "tilemap": """val camera = rememberTileMapState(source)
            val overlay = rememberTileOverlayState()
            TileMap(source, state = camera) { tileOverlay("top", source, state = overlay) }
            TileErrorBanner(overlay, onRetry = { overlay.tryReloadTiles() })
            TileErrorBanner(camera, onRetry = { camera.tryReloadTiles() })""",
    "tilemap-location": """val reading = dev.tilemap.location.rememberAndroidLocation(enabled = false)
            TileMap(source) { userLocation(reading.location) }""",
    "tilemap-ktor": "OsmMap(state = rememberTileMapState())",
    "tilemap-editor": "dev.tilemap.editor.LineEditorMap(source) {}",
    "tilemap-mbtiles": """val file = java.io.File(filesDir, "map.mbtiles")
            val open = rememberMbTiles(file)
            if (open is MbTilesState.Ready) TileMap(open.archive.source)""",
    "tilemap-roads": """val state = rememberTileMapState(GeoPoint(0.0,0.0), 1.0)
            val layer = rememberRoads(state, listOf("a"), { it }, { path },
                panCache = RoadPanCache(minPadding = 8.dp))
            TileMap(source, state = state) { roads(layer) }"""
}
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("module", choices=cases)
parser.add_argument("output", type=Path)
parser.add_argument("--repo", type=Path, required=True)
parser.add_argument("--sdk35", action="store_true", help="Expected negative metadata check")
parser.add_argument("--pin-http", action="store_true", help="Strictly select OkHttp 4.12.0 for a separate build")
args = parser.parse_args()
out, repo = args.output.resolve(), args.repo.resolve()
m = args.module
consumer["generate"](out, repo, False, network=m=="tilemap-ktor", roads=m=="tilemap-roads",
                     editor=m=="tilemap-editor", agp8=True, project_only=True)
build = out / "app/build.gradle.kts"
gradle = build.read_text(encoding="utf8")
# No direct OkHttp dependency, even for the network variant.
gradle = "\n".join(line for line in gradle.splitlines() if 'implementation("com.squareup.okhttp3:' not in line)
if m in ("tilemap-mbtiles", "tilemap-location"):
    relative = Path("dev/tilemap") / m
    shutil.copytree(repo / relative, out / "repository" / relative)
    consumer["write_verification"](out)
    gradle = gradle.replace('implementation("dev.tilemap:tilemap:', f'implementation("dev.tilemap:{m}:')
if args.sdk35:
    gradle = gradle.replace('compileSdk = 36', 'compileSdk = 35').replace('targetSdk = 36', 'targetSdk = 35')
if args.pin_http:
    if m != "tilemap-ktor":
        parser.error("--pin-http needs tilemap-ktor")
    gradle += '\ndependencies { implementation("com.squareup.okhttp3:okhttp") { version { strictly("4.12.0") } } }\n'
assert gradle.count('implementation("dev.tilemap:') == 1
assert f'implementation("dev.tilemap:{m}:' in gradle
build.write_text(gradle + "\n", encoding="utf8")
imports = "import androidx.compose.ui.unit.dp\nimport dev.tilemap.roads.*" if m == "tilemap-roads" else ""
code = """package example

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.tilemap.*
@imports

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val path = listOf(GeoPoint(0.0,0.0), GeoPoint(1.0,1.0))
            val source = xyzTileSource("local") { null }
            @body
        }
    }
}
"""
target = out / "app/src/main/kotlin/example/MainActivity.kt"
target.parent.mkdir(parents=True, exist_ok=True)
target.write_text(code.replace("@imports", imports).replace("@body", cases[m]), encoding="utf8")

if args.pin_http:
    # Compared byte for byte with Maven Central. Only this throwaway Gradle 8 fixture
    # needs these two Kotlin stubs from the constrained OkHttp 4 dependency graph.
    xml = out / "gradle/verification-metadata.xml"
    text = xml.read_text(encoding="utf8")
    for jdk, sha in [
        (7, "33d148db0e11debd0d90677d28242bced907f9c77730000fd597867089039d86"),
        (8, "3db752a30074f06ee6c57984aa6f27da44f4d2bbc7f5442651f6988f1cb2b7d7"),
    ]:
        key = f'<component group="org.jetbrains.kotlin" name="kotlin-stdlib-jdk{jdk}" version="1.8.21">'
        jar = f'kotlin-stdlib-jdk{jdk}-1.8.21.jar'
        artifact = f'<artifact name="{jar}"><sha256 value="{sha}" origin="Maven Central"/></artifact>'
        if jar not in text:
            assert text.count(key) == 1
            text = text.replace(key, key + artifact)
    xml.write_text(text, encoding="utf8")
