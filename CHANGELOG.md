# Changelog

## 0.2.0

- Add optional `RoadPanCache.minPadding` to fit a smaller margin within the per-layer image budget. Omitting it keeps the full-margin requirement.

- Add an opt-in `prepareAtZoom` overload of `rememberRoads` to prepare one zoom band before it becomes visible. Existing calls still read paths only for eligible roads.

- Build TileMap with Kotlin and Compose compiler 2.5.0. Keep Kotlin 2.3 metadata and the existing standard library dependency for consumers. Check the published Android and Desktop binaries, sources and dependency metadata in CI.
- Use Ktor 3.5.4 in `tilemap-ktor` and keep the Android compile SDK at 36. Close unused HTTP response bodies before streaming tiles so a slow error page cannot mask the server status.
- Clarify network and rate-limit messages. The Android quick start now offers a different view for missing coverage, and the source switcher explains recovery per layer.
- Load a square or rectangular plan with `rememberImageTileSource` in the core module. The single-image overview can zoom out to 1/16. Existing tiled sources keep their limits.
- Compare three local plan sources in [floor-plan](examples/floor-plan/README.md) with Maven Central 0.2.0. Improve the controls for smaller screens and large text in roads and tile-sources.
- Show when a [draft is on disk](examples/geometry-editor/recovery.md). Validate generated API links and prepare a versioned static reference.

Upgrade all TileMap dependencies together. The new cache setting is optional. Recompile apps and any intermediate libraries that construct or copy a `RoadPanCache` before using this release. The [API reference](https://github.com/sworduck/TileMap/releases/download/v0.2.0/TileMap-0.2.0-api.zip) covers all six modules.

## 0.1.1

- Match Compose touch targets for small markers while preserving exact hits, paint order and mouse precision.
- Keep default editor handles legible at larger font scales. Allow selecting overlapping vertices in River Walk.
- Show network failures in quick-start and provide a searchable road list for keyboard users.
- Switch between raster providers and an independent place label overlay in [tile-sources](examples/tile-sources/README.md).
- Retry only visible failures in the place picker and Android demos. Dismissing a tile warning keeps the retry action available.
- [Download the 0.1.1 API reference](docs/api.md) for offline navigation and search across all six modules.
- Open [examples/](examples/) directly in Android Studio to run eleven Android demos. A separate [KMP project](examples/kmp/) shares a clustered map between targets. Both resolve TileMap 0.1.1 from Maven Central.

## 0.1.0

The first release includes six modules. A retry after a rejected cached image refreshes just that tile. Android API 24–28 uses individual paths for roads by default to preserve edge rendering.

### Maps and interaction

- Render local or online raster tiles, plans and independent overlays in Compose on Android and Desktop JVM.
- Control the camera, layer loading, error handling, selective retries and visibility by zoom.
- Add composable markers, clustering, dragging, a fixed location picker, clickable lines, polygons and circles.
- Render large road collections with viewport filtering, indexed picking and optional motion optimizations.

### Optional modules

- `tilemap-ktor` adds HTTPS sources and an OpenStreetMap preset.
- `tilemap-roads` and `tilemap-editor` add line rendering and geometry editing independently. The editor supports stable vertex IDs, holes, validation and history.
- `tilemap-mbtiles` and `tilemap-location` add Android raster archives and foreground location updates. Applications own permission requests.

### Integration

- Added a [release rehearsal](tools/release/README.md) with signed local bundles, publication checks and separate development and release coordinates.
- River Walk shows the age of approximate location readings and offers the platform fused provider on Android 12 or newer.

- Added the [standalone Android showcase](examples/showcase/README.md), [task examples](docs/examples.md) and [Dokka reference generator](docs/api.md).
- Checked [Android and KMP compatibility](docs/compatibility.md) with Gradle 8 and AGP 8, including minified Android builds.
