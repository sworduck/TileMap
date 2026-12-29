# TileMap examples

Open **this folder** in Android Studio with **File → Open**. Keep `examples/` together if you copy it out of the repository. The Gradle wrapper, settings and demo maps are included. Each row below is a runnable Android app.

1. Select Gradle JDK 21 and install Android SDK Platform 36. Sync once online to download Gradle and dependencies, including TileMap 0.1.1 from Maven Central.
2. Select **quick-start** for OpenStreetMap with loading and retry controls. To start offline, select **showcase** and open Route after Gradle sync. Download [main](https://github.com/sworduck/TileMap/archive/refs/heads/main.zip) for these projects. The [0.1.1 release archive](https://github.com/sworduck/TileMap/archive/refs/tags/v0.1.1.zip) also includes these projects.
3. Choose a device or emulator on API 24 or later and press **Run**.

| Run configuration | What to try | Network at runtime |
| --- | --- | --- |
| [quick-start](quick-start/src/main/kotlin/example/MainActivity.kt) | Open a map with `OsmMap` and no key | OSM |
| [tile-sources](tile-sources/README.md) | Switch OSM, satellite and terrain at the same position. Toggle place labels. [Video](../docs/media/tile-sources.mp4) | OSM, Esri, AWS |
| [showcase](showcase/README.md) | Follow a route, load an archive, edit a line and try your location | Live tab only |
| [markers](markers/src/main/kotlin/example/MapScreen.kt) | Select a pin or cluster and change the zoom | Offline |
| [drag](drag/src/main/kotlin/example/MovePinMap.kt) | Move a marker and keep its new position | Offline |
| [place-picker](place-picker/README.md) | Select a place, change floors and retry a failed tile | Offline |
| [roads](roads/src/main/kotlin/example/MapScreen.kt) | Tap a street or search 5,000 segments with the keyboard | Offline |
| [mbtiles](mbtiles/src/main/kotlin/example/MainActivity.kt) | Install a bundled archive and handle opening errors | Offline |
| [simple-editor](simple-editor/src/main/kotlin/example/SimpleScreen.kt) | Edit a line with the built-in controls | Offline |
| [geometry-editor](geometry-editor/README.md) | Edit polygon holes, customize controls and restore a draft | Offline |
| [user-location](user-location/src/main/kotlin/example/MainActivity.kt) | Request foreground location, recenter and follow | OSM |

The Android project uses Gradle 8.14.9 and AGP 8.13.2. No KMP plugin or local library build is required. The offline apps use fictional maps. Use the online demos interactively and respect the [OSM tile policy](https://operations.osmfoundation.org/policies/tiles/).

## Kotlin Multiplatform

Open [kmp/](kmp/) separately in Android Studio. Run **app** on Android. [StopsMap.kt](kmp/shared/src/commonMain/kotlin/example/StopsMap.kt) clusters stops in `commonMain` and the [Android activity](kmp/app/src/main/kotlin/example/MainActivity.kt) handles selection. This example uses OSM. The shared module also compiles for Desktop JVM.

## Command line

From this directory, run `./gradlew :quick-start:assembleDebug` or `./gradlew assembleDebug` for all eleven Android apps. On Windows use `.\gradlew.bat`. Run the KMP wrapper from `kmp/` for `:app:assembleDebug :shared:compileKotlinDesktop`.
