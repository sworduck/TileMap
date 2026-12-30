---
name: tilemap
license: MIT
description: Integrate or debug sworduck/TileMap (dev.tilemap) raster maps in Jetpack Compose, Kotlin Multiplatform and Compose Desktop. Use for TileMap dependencies, OsmMap, custom tiles, clusters, roads, geometry editing, MBTiles and foreground location. Skip unrelated tile engines, games and other map SDKs unless migrating to TileMap.
---

# TileMap for Compose

Identify the consuming module, targets, Compose setup and existing TileMap version. Keep the user's language, build conventions, source and attribution. Prefer the smallest working change. For a plain Android app, put dependencies in the app's existing `dependencies` block. **No KMP plugin, AndroidView or separate engine dependency is required.**

## Choose the dependency

Match the resolved version. The bundled index tracks this checkout and can include unreleased declarations. All six modules of **0.2.0** are available from Maven Central under `io.github.sworduck`. Kotlin imports use `dev.tilemap`. Development builds use different coordinates. Read [setup](references/setup.md) for repository selection, Android and R8. For existing KMP or JVM projects also read [targets](references/targets.md).

| Need | Artifact | Guide |
| --- | --- | --- |
| Own tile bytes, camera, pins, clusters, shapes or raster overlays | `tilemap` | [Map content](references/content.md) |
| OpenStreetMap, HTTPS XYZ, HTTP cache or retries | `tilemap-ktor` | [Tile sources](references/sources.md) |
| Many selectable polylines with supplied geometry | `tilemap-roads` | [Roads and editing](references/geometry.md) |
| Interactive line and polygon editor | `tilemap-editor` | [Roads and editing](references/geometry.md) |
| Android raster SQLite archives | `tilemap-mbtiles` | [Android adapters](references/android.md) |
| Android foreground fixes | `tilemap-location` | [Android adapters](references/android.md) |

Each add-on includes the core. Combine add-ons only as needed. A supplied `UserLocation?` uses core alone. The Android adapters stay out of common and desktop code.

## Build the screen

- For a first interactive OSM map use `OsmMap()` from `dev.tilemap` with `tilemap-ktor`. Preserve visible attribution. For a supplied source use `TileMap(tileSource = source)`. Give the map bounded dimensions.
- Keep one remembered camera per map. Construct composable sources, clusters, road layers and editing state before the map content lambda. Declare markers and layers inside that lambda. Ordinary Compose controls belong outside it.
- Use stable business keys. Keep camera, selection and draft lifetimes independent of tile refreshes. `GeoPoint` takes latitude then longitude. A floor plan may use a different coordinate type.

- For a single floor plan in 0.2.0 or later use `rememberImageTileSource("floor", widthPx = 1024, heightPx = 640) { png }`. Pass encoded dimensions. For larger plans use a tiled PixelSpace. Levels count resolutions. A 1024 px square grid with 256 px tiles needs 16 files.
- When uncertain, look up actual overloads from this skill directory with `python scripts/api.py rememberMarkerClusters`, `python scripts/api.py TileMapState.animateTo` or `python scripts/api.py --find onViewportIdle`. The [offline index](references/api.tsv) has module, package, owner and tokenized Kotlin signatures. Search it directly if Python is unavailable. For another version prefer its attached sources. Use the index for lookup. Copy executable syntax from the compiled examples.

## Verify the change

Use the host wrapper and the affected variant. Check Debug, and minified Release when relevant. For shared screens compile the other supported target too. Confirm the resolved modules, merged permissions and any real user-visible behavior that can be tested. Distinguish compilation from device results. Use local fixtures for repeated tests. Keep credentials, private locations and real network activity out of examples and automated load tests.
