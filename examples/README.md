# TileMap examples

Open **this folder** in Android Studio with **File → Open**. Keep `examples/` together if you copy it out of the repository. The Gradle wrapper, settings and demo maps are included. Each row below is a runnable Android app.

1. Select Gradle JDK 21 and install Android SDK Platform 36. Sync once online to download Gradle and dependencies, including TileMap 0.2.0 from Maven Central.
2. Select **quick-start** for OpenStreetMap with loading and retry controls. To start offline, select **showcase** and open Route after Gradle sync. Download [main](https://github.com/sworduck/TileMap/archive/refs/heads/main.zip) for these projects. The [0.2.0 release archive](https://github.com/sworduck/TileMap/archive/refs/tags/v0.2.0.zip) contains the examples available at release time.
3. Choose a device or emulator on API 24 or later and press **Run**.

| Run configuration | What to try | Network at runtime |
| --- | --- | --- |
| [quick-start](quick-start/src/main/kotlin/example/MainActivity.kt) | Open a map with `OsmMap` and no key | OSM |
| [tile-sources](tile-sources/README.md) | Switch OSM, satellite and terrain at the same position. Toggle place labels. [Video](../docs/media/tile-sources.mp4) | OSM, Esri, AWS |
| [showcase](showcase/README.md) | Follow a route, load an archive, edit a line and try your location | Live tab only |
| [markers](markers/src/main/kotlin/example/MapScreen.kt) | Select a pin or cluster and change the zoom | Offline |
| [drag](drag/src/main/kotlin/example/MovePinMap.kt) | Move a marker and keep its new position | Offline |
| [floor-plan](floor-plan/README.md) | Compare one PNG, a grid of 16 files and a two-level plan on a small screen | Offline |
| [place-picker](place-picker/README.md) | Select a place, change floors and retry a failed tile | Offline |
| [roads](roads/src/main/kotlin/example/MapScreen.kt) | Tap a street or search 5,000 segments with the keyboard | Offline |
| [mbtiles](mbtiles/src/main/kotlin/example/MainActivity.kt) | Install a bundled archive and handle opening errors | Offline |
| [simple-editor](simple-editor/src/main/kotlin/example/SimpleScreen.kt) | Edit a line with the built-in controls | Offline |
| [geometry-editor](geometry-editor/README.md) | Edit polygon holes, customize controls and restore a draft | Offline |
| [user-location](user-location/src/main/kotlin/example/MainActivity.kt) | Request foreground location, recenter and follow | OSM |

The Android project uses Gradle 8.14.9 and AGP 8.13.2. No KMP plugin or local library build is required. The offline apps use fictional maps. Use the online demos interactively and respect the [OSM tile policy](https://operations.osmfoundation.org/policies/tiles/).

## Defaults and customizations

For a first OSM map, use `OsmMap()` in a bounded container with `tilemap-ktor`. For your own tiles use `TileMap(tileSource = source)` with `tilemap`. Both remember a camera. Pass `state` when you need a starting position, loading status or camera controls. The examples add features you can copy independently.

| Start with | What the example customizes |
| --- | --- |
| `quick-start` | Shows progress and retries failed tiles. Where coverage is missing, zoom out or return to the starting area. OSM attribution and caching come from `OsmMap`. |
| `markers` and `drag` | Keep a stable ID per marker. The station changes pin color and keyboard focus bounds. Omit the content lambda for a themed pin. The draggable example commits the position on release. |
| `floor-plan` and `mbtiles` | The grid uses the default 256 px tiles. Use `rememberImageTileSource` to fit a single PNG to the screen. The archive example starts at the position stored in its metadata. |
| `place-picker` and `tile-sources` | The picker supplies custom badges and independent retries. The source switcher limits concurrency, keeps a common zoom range and shows credits for the visible sources. |
| `roads` | Open «Меню» → «Весь город», then «Меню» → «Настройки». Tap «Кэш сдвига» to cycle through 48 dp, 12 dp and off. Pan at a constant zoom with at least 2,000 visible segments. |
| `simple-editor` and `geometry-editor` | Start with the built-in controls. Use the larger example for draft storage, custom handles and polygon holes. |
| `user-location` and `showcase` | Request location only after a user action. The dedicated example centers once and lets the user turn on following. River Walk also demonstrates a different location provider. |

The [roads screen](roads/src/main/kotlin/example/RoadCacheMode.kt) lets you compare fixed margins and «авто 8–48 dp» on the same map. Select the adaptive mode to try `RoadPanCache(minPadding = 8.dp)`, then pan at a constant zoom.

When replacing a dataset, change its source ID or revision. Passing another read callback changes how future requests are served. It does not refresh tiles already on screen.

## Kotlin Multiplatform

Open [kmp/](kmp/) separately in Android Studio. Run **app** on Android. [StopsMap.kt](kmp/shared/src/commonMain/kotlin/example/StopsMap.kt) clusters stops in `commonMain` and the [Android activity](kmp/app/src/main/kotlin/example/MainActivity.kt) handles selection. This example uses OSM. The shared module also compiles for Desktop JVM.

## Command line

From this directory, run `./gradlew :quick-start:assembleDebug` or `./gradlew assembleDebug` for all twelve Android apps. On Windows use `.\gradlew.bat`. Run the KMP wrapper from `kmp/` for `:app:assembleDebug :shared:compileKotlinDesktop`.
