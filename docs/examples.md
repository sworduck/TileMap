# Examples by task

[Quick start](../README.md#android-quick-start) · [API reference](api.md) · [Русский справочник](../README.ru.md)

## Run River Walk in Android Studio

Run `python -B examples/showcase/prepare.py build/river-walk` at the repository root. Open `build/river-walk` with JDK 21 and SDK 36 and run the app. The [standalone project](../README.md#run-the-examples) resolves TileMap from Maven Central. It includes all six modules. The first three tabs share a fictional town and work offline from the first launch. Try the app on an emulator before granting any permissions.

| Try this | Expected result | Source |
| --- | --- | --- |
| Tap **Next stop**, a numbered pin or a highlighted road | The selected stop and camera change. **Overview** returns to the full route. | [RouteScreen](../examples/showcase/Routes.kt) |
| Switch to **Offline** in airplane mode | The same town opens from a local archive with the park outlined in green. | [ArchiveScreen](../examples/showcase/Screens.kt) |
| Open **Edit**, drag a numbered vertex and use **Undo**, then **Redo** | The route follows the edit. Tap a plus to insert a vertex. | [EditScreen](../examples/showcase/Screens.kt) |
| Go online and open **Live** | OSM opens over London. Denying location leaves the map usable. | [LiveScreen](../examples/showcase/Screens.kt) |

The app's [dependency list](../examples/showcase/app.gradle.kts) is a regular Android Gradle script. To copy the examples into your project, start with the features below. The layout helpers and navigation are in [MainActivity.kt](../examples/showcase/MainActivity.kt).

## Local tiles and markers

**`tilemap`** · [Load assets and draw markers](../examples/showcase/Routes.kt) · [Cluster a list](../README.ru.md#кластеры) · [Pick a point](../README.ru.md#выбор-точки-прицелом)

Use `xyzTileSource` when the files follow a Web Mercator XYZ pyramid. In River Walk, `town` converts design pixels on the fictional world into `GeoPoint` values. For a floor plan with its own coordinate system, start with the [local plan example](../README.ru.md#локальные-тайлы). Keep IDs stable when filtering or reordering markers. Give actions accessible labels.

## Online tiles

**`tilemap-ktor`** · [OSM without a key](../README.md#android-quick-start) · [Custom server and overlay](../README.ru.md#свой-сервер-и-накладка) · [Layer status and retry](../README.ru.md#камера-и-ошибки-слоёв)

Use `OsmMap` for an interactive preview. For a different provider, pass an HTTPS template to `rememberUrlTileSource`, supply the provider's attribution and set a separate cache namespace for each dataset or account. Observe `state.loadState` and call `state.retryFailedTiles()` to retry failed visible tiles. [Loading controls](loading.md)

## Clickable roads

**`tilemap-roads`** · [Select a route segment](../examples/showcase/Routes.kt) · [Show roads by zoom level](../consumer-tests/ZoomRoads.kt)

Pass line data with stable keys to `rememberRoads` and draw the returned layer with `roads`. The example uses each leg's destination to select the next stop. Supply separate feature data for picking. Streets already painted into raster tiles have no separate geometry to select or hide.

## Edit geometry

**`tilemap-editor`** · [Editable line](../examples/showcase/Screens.kt) · [Simple editor](../examples/geometry-editor/SimpleScreen.kt) · [Polygons with holes](../examples/geometry-editor/PolygonScreen.kt) · [Draft storage](../examples/geometry-editor/LIFECYCLE.md)

Use `LineEditorMap` for a dedicated screen. To share a map with other overlays, bind `rememberLineEditor` to the source's space, pass the camera to `rememberLineEditing` and call `lineEditor` in the map content. River Walk discards a draft when you leave the Edit tab. In a real app, persist the draft separately from camera state.

## Offline archives

**`tilemap-mbtiles`** · Android · [Copy and open an asset](../examples/showcase/Screens.kt) · [Archive controls](../consumer-tests/mbtiles/MapScreen.kt)

Give `rememberMbTiles` a local file and handle Loading, Failed and Ready. The [project generator](../examples/showcase/prepare.py) builds a raster SQLite archive from bundled synthetic PNGs and converts XYZ row numbers to TMS. The adapter handles the row conversion on read. Vector PBF payloads require a separate renderer.

## Foreground location

**`tilemap-location`** · Android · [Approximate location](../examples/showcase/Screens.kt) · [Recenter and follow](../examples/user-location/MainActivity.kt)

The core can draw a `UserLocation` from your own feed on both platforms. Add the Android adapter if the app needs device readings. Declare the appropriate permission in the app, request it in context and pass the grant state to `rememberAndroidLocation`. River Walk keeps the camera over London to avoid fetching online tiles near the device automatically. The overview labels the age of the last approximate fix and accepts up to 12 minutes to accommodate infrequent coarse updates. The library default remains 30 seconds. Use a shorter limit for navigation. On Android 12 or later **Try fused** selects the platform fused provider. After a fix arrives, **Center on me** moves the viewport to the dot. This requests tiles for the surrounding area.

## Generate a standalone project

Use a new output directory for each command. The generated projects use JDK 21, compileSdk 36, Gradle 8 and AGP 8. Choose `android` for a regular app or `kmp` for an Android app with shared code. River Walk is Android-only.

~~~sh
python -B examples/geometry-editor/prepare.py android build/editor --variant simple
python -B examples/geometry-editor/prepare.py kmp build/polygon --polygon
python -B examples/place-picker/prepare.py android build/picker
python -B examples/user-location/prepare.py android build/location
python -B consumer-tests/prepare.py kmp build/roads --agp8 --local --roads
python -B consumer-tests/mbtiles/prepare.py android build/archive
python -B consumer-tests/drag/prepare.py android build/drag
~~~

The roads example uses `--local` for offline tiles. All commands use Maven Central unless you explicitly supply `--repo PATH` for a [local library build](../README.md#build-from-source).

## Other projects

- [Local and network Android apps](../android-only/README.md) separate a core-only dependency from HTTP.
- [Editor variants](../examples/geometry-editor/README.md) cover Android and KMP integration.
- [Consumer builds](../consumer-tests/README.md) compile the README snippets from Maven Central.
- [Desktop JVM](../desktop-only/README.md) covers the desktop setup.
