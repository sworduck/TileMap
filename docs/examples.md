# Examples by task

[Quick start](../README.md#android-quick-start) · [API reference](api.md) · [Русский справочник](../README.ru.md)

## Compare tile providers

Open [tile-sources](../examples/tile-sources/README.md) to switch between OSM, Esri World Imagery and shaded elevation without changing the camera. [Watch the demo](media/tile-sources.mp4).

## Run River Walk in Android Studio

Open the [examples folder](../examples/) in Android Studio with Gradle JDK 21 and SDK 36. Select **showcase** and press **Run**. All six modules come from Maven Central. The first three tabs share a fictional town and work offline from the first launch. See the [list of apps](../examples/README.md) for smaller examples.

| Try this | Expected result | Source |
| --- | --- | --- |
| Tap **Next stop**, a numbered pin or a highlighted road | The selected stop and camera change. **Overview** returns to the full route. | [RouteScreen](../examples/showcase/src/main/kotlin/example/Routes.kt) |
| Switch to **Offline** in airplane mode | The same town opens from a local archive with the park outlined in green. | [ArchiveScreen](../examples/showcase/src/main/kotlin/example/Screens.kt) |
| Open **Edit**, drag a numbered vertex and use **Undo**, then **Redo** | The route follows the edit. Tap a plus to insert a vertex. | [EditScreen](../examples/showcase/src/main/kotlin/example/Screens.kt) |
| Go online and open **Live** | OSM opens over London. Denying location leaves the map usable. | [LiveScreen](../examples/showcase/src/main/kotlin/example/Screens.kt) |

The app's [dependency list](../examples/showcase/build.gradle.kts) is a regular Android Gradle script. To copy the examples into your project, start with the features below. The layout helpers and navigation are in [MainActivity.kt](../examples/showcase/src/main/kotlin/example/MainActivity.kt).

## Local tiles and markers

**`tilemap`** · [Load assets and draw markers](../examples/showcase/src/main/kotlin/example/Routes.kt) · [Cluster a list](#cluster-markers) · [Pick a point](../README.ru.md#выбор-точки-прицелом)

Use `xyzTileSource` when the files follow a Web Mercator XYZ pyramid. In River Walk, `town` converts design pixels on the fictional world into `GeoPoint` values. For a floor plan with its own coordinate system, start with the [PixelSpace floor plan](../examples/place-picker/common/PickerData.kt). Keep IDs stable when filtering or reordering markers. Give actions accessible labels.

### Floor plans

Open the [offline Android demo](../examples/floor-plan/README.md) and compare [two loaders](../examples/floor-plan/src/main/kotlin/example/FloorPlans.kt) using the published 0.2.0 library. Coordinates start at the upper left. The center of this plan is PixelPoint(512.0, 512.0). Give each independent floor its own space ID.

~~~kotlin
// Inside a composable. pngBytes is an immutable 1024 × 1024 PNG already in memory.
val single = rememberImageTileSource("floor-1", widthPx = 1024, revision = revision) { pngBytes }

// Alternatively, read sixteen different 256 px tiles through a stable suspending reader.
val tiled = remember(read, revision) {
    val space = PixelSpace("floor-1", 1024, 1024, levels = 1)
    TileSource("pieces", space, revision) { tile ->
        read("floor/${tile.z}/${tile.x}/${tile.y}.png")
    }
}
TileMap(tileSource = single)
~~~

Choose one source. Change revision when the data changes. Levels count resolutions. With the default 256 px tiles, a 1024 px square has 16 addresses at level zero. The map remembers its own camera when state is omitted. Pass a state to observe or control it. The single image fits down to 1/16 of its size. For tiled sources, `minDisplayZoom = -1.0` allows one step below the first level. Supply an overview level for smaller windows. Pad partial tiles with transparent pixels.

See the [single-image loader](image-source.md) for rectangular plans and a wider overview range.

## Cluster markers

Create [the groups](../examples/kmp/shared/src/commonMain/kotlin/example/StopsMap.kt) with `rememberMarkerClusters` before the map. Pass the same camera to both calls, supply a stable ID per item and use `onItemClick` for selection. Call `clusteredMarkers(groups, clusterDescription = …)` inside the map. Tapping a group normally zooms in. Coincident points can be chosen from a list.

## Show objects by zoom

Use `visibleAtZoom(maxZoom = 14.0)` for a district overview and `visibleAtZoom(minZoom = 14.0)` for its individual stops. At exactly 14 only the stops are visible. For costly preparation outside the map, use `rememberZoomVisibility` first. See [road groups by zoom](../consumer-tests/ZoomRoads.kt).

## Online tiles

**`tilemap-ktor`** · [OSM without a key](../examples/quick-start/src/main/kotlin/example/MainActivity.kt) · [Custom server and overlay](../README.ru.md#свой-сервер-и-накладка) · [Layer status and retry](../README.ru.md#камера-и-ошибки-слоёв)

Use `OsmMap` for an interactive preview. For a different provider, pass an HTTPS template to `rememberUrlTileSource`, supply the provider's attribution and set a separate cache namespace for each dataset or account. Observe `state.loadState` and call `state.retryFailedTiles()` to retry failed visible tiles. [Loading controls](loading.md)

## Clickable roads

In [roads](../examples/roads/src/main/kotlin/example/MapScreen.kt), choose **Список дорог** to browse streets by their middle point in the viewport. Enter a number such as `2525` to search the whole city. Press Tab and Enter to select a result. The list and direct taps use the same selection. **Настройки** opens the drawing options in a scrollable dialog.

**`tilemap-roads`** · [Select a route segment](../examples/showcase/src/main/kotlin/example/Routes.kt) · [Show roads by zoom level](../consumer-tests/ZoomRoads.kt)

Pass line data with stable keys to `rememberRoads` and draw the returned layer with `roads`. The example uses each leg's destination to select the next stop. Supply separate feature data for picking. Streets already painted into raster tiles have no separate geometry to select or hide.

## Edit geometry

**`tilemap-editor`** · [Editable line](../examples/showcase/src/main/kotlin/example/Screens.kt) · [Simple editor](../examples/simple-editor/src/main/kotlin/example/SimpleScreen.kt) · [Polygons with holes](../examples/geometry-editor/src/main/kotlin/example/PolygonScreen.kt) · [Draft storage](../examples/geometry-editor/LIFECYCLE.md)

Use `LineEditorMap` for a dedicated screen. To share a map with other overlays, bind `rememberLineEditor` to the source's space, pass the camera to `rememberLineEditing` and call `lineEditor` in the map content. River Walk keeps its draft above the tabs for the lifetime of the activity. Use **Next vertex** to reveal a point hidden to avoid an overlap. In a real app, persist the draft separately from camera state.

## Offline archives

**`tilemap-mbtiles`** · Android · [Copy and open an asset](../examples/showcase/src/main/kotlin/example/Screens.kt) · [Archive controls](../examples/mbtiles/src/main/kotlin/example/OfflineMap.kt)

Give `rememberMbTiles` a local file and handle Loading, Failed and Ready. The [bundled archive](../examples/archive/plan.mbtiles) contains the same 85 synthetic PNGs as River Walk in TMS row order. The adapter handles the row conversion on read. Vector PBF payloads require a separate renderer.

## Foreground location

**`tilemap-location`** · Android · [Approximate location](../examples/showcase/src/main/kotlin/example/Screens.kt) · [Recenter and follow](../examples/user-location/src/main/kotlin/example/MainActivity.kt)

The core can draw a `UserLocation` from your own feed on both platforms. Add the Android adapter if the app needs device readings. Declare the appropriate permission in the app, request it in context and pass the grant state to `rememberAndroidLocation`. River Walk keeps the camera over London to avoid fetching online tiles near the device automatically. The overview labels the age of the last approximate fix and accepts up to 12 minutes to accommodate infrequent coarse updates. The library default remains 30 seconds. Use a shorter limit for navigation. On Android 12 or later **Try fused** selects the platform fused provider. After a fix arrives, **Center on me** moves the viewport to the dot. This requests tiles for the surrounding area.

## Other run configurations

Select **markers**, **drag**, **place-picker**, **roads**, **simple-editor**, **geometry-editor**, **mbtiles** or **user-location** from the same Android Studio project. To see clustered markers in shared Kotlin, open [examples/kmp](../examples/kmp/) separately and run **app**.

## Other projects

- [Local and network Android apps](../android-only/README.md) separate a core-only dependency from HTTP.
- [Editor variants](../examples/geometry-editor/README.md) show built-in controls and a custom interface.
- [Consumer builds](../consumer-tests/README.md) compile the README snippets from Maven Central.
- [Desktop JVM](../desktop-only/README.md) covers the desktop setup.
