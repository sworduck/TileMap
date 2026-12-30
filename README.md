# TileMap

[Русская документация](README.ru.md) · [Android quick start](#android-quick-start) · [Android Studio examples](examples/) · [Examples by task](docs/examples.md) · [API reference 0.2.0 (ZIP)](https://github.com/sworduck/TileMap/releases/download/v0.2.0/TileMap-0.2.0-api.zip) · [API guide](docs/api.md) · [Compare libraries](docs/comparison.md)

Build a raster map in Jetpack Compose or Compose Desktop. Supply XYZ tiles, a floor plan or a local archive. Put your own composables on the map, group nearby markers and let people edit a route. The map renders in Compose without `AndroidView`.

<p align="center">
  <img src="docs/media/river.gif" width="31%" alt="Changing stops on the River Walk route">
  <img src="docs/media/offline.png" width="31%" alt="Offline map from a raster MBTiles archive">
  <img src="docs/media/editor.png" width="31%" alt="Editing route vertices in Compose">
</p>

**[River Walk](examples/showcase/README.md)** demonstrates a clickable route, offline MBTiles and an editable line on a fictional map. The blue dot is simulated. Only the Live tab requests online tiles.

To try a restart with unsaved edits, open [geometry-editor](examples/geometry-editor/README.md) and follow the [recovery walkthrough](examples/geometry-editor/recovery.md). The app saves the draft on the device. For your own map try the [offline floor plan](examples/floor-plan/README.md) with a single PNG or a directory of tiles.

**[Switch tile sources](examples/tile-sources/README.md)** between OpenStreetMap, Esri imagery and shaded terrain without moving the camera. [Watch the 11-second video](https://raw.githubusercontent.com/sworduck/TileMap/main/docs/media/tile-sources.mp4).

To browse the API offline, extract the entire reference ZIP and open `index.html` in your browser. Search and navigation work without a server.

## Android quick start

Use a regular Android app with Compose. **No Kotlin Multiplatform plugin is required.** The tested Android configuration uses `minSdk 24`, `compileSdk 36`, Gradle 8.14.9 and AGP 8.13.2. See the [Kotlin and R8 settings](docs/compatibility.md) for that combination.

[All six modules](#choose-the-modules) · [Run the examples](#run-the-examples)

1. For version `0.2.0` from Maven Central, use `google()` and `mavenCentral()` in `dependencyResolutionManagement.repositories` in your root `settings.gradle.kts`. To use a local build, see [Build from source](#build-from-source).

2. Add this line to `dependencies` in `app/build.gradle.kts` and sync Gradle. It brings in the core module and the Android internet permission.

~~~kotlin
implementation("io.github.sworduck:tilemap-ktor:0.2.0")
~~~

3. Paste the following code after your Kotlin package declaration. Call `MoscowMap()` or `WorldMap()` from `setContent`.

~~~kotlin
// QuickStart.kt
import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.OsmMap

@Composable
fun MoscowMap() = OsmMap(center = GeoPoint(55.7512, 37.6184), zoom = 12.0)

@Composable
fun WorldMap() = OsmMap()
~~~

**Need feedback on a slow connection?** The controls are optional. This version offers a retry for transient failures. The [runnable screen](examples/quick-start/src/main/kotlin/example/MainActivity.kt) also handles missing coverage. For a first run **without internet**, open [River Walk](examples/showcase/README.md) on its Route tab after Gradle sync.

~~~kotlin
// StatusMap.kt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.tilemap.GeoPoint
import dev.tilemap.MapLoadIndicator
import dev.tilemap.MapZoomButtons
import dev.tilemap.OsmMap
import dev.tilemap.TileErrorBanner
import dev.tilemap.rememberTileMapState

@Composable
fun StatusMap() {
    val camera = rememberTileMapState(GeoPoint(55.7512, 37.6184), 12.0)
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        OsmMap(state = camera)
        MapZoomButtons(camera, Modifier.align(Alignment.CenterEnd))
        if (camera.loadState.failed > 0) TileErrorBanner(camera)
        else MapLoadIndicator(camera.loadState)
    }
}
~~~

The standard OpenStreetMap endpoint needs no API key. On Android, `OsmMap` supplies an app-specific User-Agent, a disk cache and visible attribution. Keep the credit visible and follow the [OSM tile policy](https://operations.osmfoundation.org/policies/tiles/). Use an authorized offline dataset for downloadable maps.

## Choose the modules

Choose the rows you need and copy the dependency lines into `app/build.gradle.kts`. Every add-on brings in the core. For OSM alone, use just `tilemap-ktor`. The module links open Maven Central and the feature links open the examples.

| Maven Central | Gradle dependency | Example | Platforms |
| --- | --- | --- | --- |
| [tilemap](https://central.sonatype.com/artifact/io.github.sworduck/tilemap/0.2.0) | `implementation("io.github.sworduck:tilemap:0.2.0")` | [Custom tiles, camera, markers, clusters, lines and shapes](docs/examples.md#local-tiles-and-markers) | Android, Desktop JVM |
| [tilemap-ktor](https://central.sonatype.com/artifact/io.github.sworduck/tilemap-ktor/0.2.0) | `implementation("io.github.sworduck:tilemap-ktor:0.2.0")` | [OSM, HTTPS tiles, caching and retry](docs/examples.md#online-tiles) | Android, Desktop JVM |
| [tilemap-roads](https://central.sonatype.com/artifact/io.github.sworduck/tilemap-roads/0.2.0) | `implementation("io.github.sworduck:tilemap-roads:0.2.0")` | [Road collections and hit testing](docs/examples.md#clickable-roads) | Android, Desktop JVM |
| [tilemap-editor](https://central.sonatype.com/artifact/io.github.sworduck/tilemap-editor/0.2.0) | `implementation("io.github.sworduck:tilemap-editor:0.2.0")` | [Lines and polygons, holes, undo and redo](docs/examples.md#edit-geometry) | Android, Desktop JVM |
| [tilemap-mbtiles](https://central.sonatype.com/artifact/io.github.sworduck/tilemap-mbtiles/0.2.0) | `implementation("io.github.sworduck:tilemap-mbtiles:0.2.0")` | [Read raster MBTiles offline](docs/examples.md#offline-archives) | Android |
| [tilemap-location](https://central.sonatype.com/artifact/io.github.sworduck/tilemap-location/0.2.0) | `implementation("io.github.sworduck:tilemap-location:0.2.0")` | [Foreground location updates](docs/examples.md#foreground-location) | Android |

In a Kotlin Multiplatform app targeting Android and Desktop JVM, add the shared artifacts to `commonMain.dependencies` and Android adapters to `androidMain.dependencies`. A plain Android app puts all dependencies in `app`. [Compatibility matrix](docs/compatibility.md) · [Desktop projects](desktop-only/README.md)

## Clickable markers

Pass a list of places. The stable ID preserves the selection across list updates. The selected name is ordinary Compose UI outside the map.

~~~kotlin
// PlacesMap.kt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.GeoPoint
import dev.tilemap.OsmMap

data class PlacePin(val id: Long, val name: String, val point: GeoPoint)

@Composable
fun PlacesMap(places: List<PlacePin>) {
    val selected = remember { mutableStateOf<Long?>(null) }
    Box {
        OsmMap(center = GeoPoint(55.7512, 37.6184), zoom = 12.0) {
            markers(
                items = places,
                key = { "place:" + it.id },
                position = { it.point },
                contentDescription = { it.name },
                onClick = { selected.value = it.id }
            )
        }
        places.firstOrNull { it.id == selected.value }?.let {
            BasicText(it.name, Modifier.background(Color.White).padding(12.dp))
        }
    }
}
~~~

For dense datasets see [clustering](docs/examples.md#cluster-markers) and [zoom visibility](docs/examples.md#show-objects-by-zoom). For a complete offline route, see [Routes.kt](examples/showcase/src/main/kotlin/example/Routes.kt).

## Run the examples

1. Clone the repository or download [the main branch ZIP](https://github.com/sworduck/TileMap/archive/refs/heads/main.zip) and extract it. For this release you can also use the [0.2.0 source archive](https://github.com/sworduck/TileMap/archive/refs/tags/v0.2.0.zip).
2. In Android Studio choose **File → Open** and select [examples/](examples/). Set Gradle JDK 21, install Android SDK Platform 36 and sync online.
3. Select **quick-start** for OpenStreetMap, **showcase** for River Walk or any of the [twelve Android apps](examples/README.md). Press **Run** on API 24 or later.

The project uses Gradle 8 and AGP 8. It downloads TileMap 0.2.0 from Maven Central. All the offline maps are included. Copy the whole `examples/` directory if you want to keep it separately.

[Separate KMP project](examples/kmp/) · [Examples by task](docs/examples.md) · [Desktop JVM](desktop-only/README.md)

## Build from source

For library development, use JDK 21 and [the SDK packages used in CI](.github/workflows/verify.yml). See [Contributing](CONTRIBUTING.md) for the local Maven build, API checks and CI fixtures.

## AI agent skill

The [TileMap skill](skills/tilemap/SKILL.md) includes tested recipes for the six modules and an offline Kotlin signature index. Copy the entire [tilemap folder](skills/tilemap) to your agent's skills directory. For Codex, use `$CODEX_HOME/skills/tilemap` or `~/.codex/skills/tilemap` and start a new session. The skill does not change your application's dependencies on installation.

> $tilemap Add an OSM map with clustered, clickable places to my Android Compose app. Keep the existing Gradle setup and check the release build.

The [installation guide](skills/tilemap/references/setup.md) covers candidate and development coordinates.

## Project

[Release rehearsal](tools/release/README.md) · [Changes](CHANGELOG.md) · [Roadmap](ROADMAP.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)

Original TileMap code uses the [MIT License](LICENSE). TileMap includes a [modified MapComposeMP engine](ENGINE.md) and adapted third-party code. Keep the [notices](NOTICE) and [Apache 2.0 terms](LICENSES/Apache-2.0.txt) with redistributions. [Dependency inventory](docs/dependencies.csv)
