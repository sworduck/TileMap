# Choosing a Compose map

[Start with TileMap](../README.md) · [Explore the examples](examples.md)

Choose the data model first. A raster tile is an image. Drawing a line over the image gives the application a selectable feature. Changing the color of a street inside the image requires another tile style or separate geometry.

| Library | How the map is supplied | How to add application data | When to choose it |
| --- | --- | --- | --- |
| **TileMap** | [XYZ, app-defined loaders, plans and Android raster MBTiles](examples.md) | [Compose markers, road picking and geometry editors](examples.md#clickable-roads) | Your app owns the tiles or shapes and needs a Compose UI on Android or Desktop JVM. |
| **MapComposeMP** | A [tile pyramid and a TileStreamProvider](https://github.com/p-lr/MapComposeMP) that reads local or remote data | [MapState layers, markers and paths](https://github.com/p-lr/MapComposeMP#readme) | You want to configure the underlying tile engine directly, for example for a large custom image. |
| **Google Maps Compose** | [Maps SDK for Android](https://developers.google.com/maps/documentation/android-sdk/maps-compose) with a configured Google project and API key | [Markers, polygons and other Compose map components](https://github.com/googlemaps/android-maps-compose) plus [tile overlays](https://developers.google.com/maps/documentation/android-sdk/tileoverlay) | The Android app already uses Google Maps data and SDK features. |
| **MapLibre Compose** | [MapLibre Native and a map style](https://maplibre.org/maplibre-compose/) | [Sources and layers](https://maplibre.org/maplibre-compose/composition/), including a [raster layer](https://maplibre.org/maplibre-compose/api/lib/maplibre-compose/org.maplibre.compose.layers/-raster-layer.html) | You need a style-driven map with individual feature layers, including vector data. |
| [Tilo.Compose](https://github.com/hajma32/Tilo.Compose#readme) | WMS layers and projected map data | Its wmsTileLayer example uses a service and a layer name. | Compare it when WMS and GIS coordinate systems are primary requirements. For TileMap, the application supplies a compatible raster grid and request mapping. |

## Three decisions that matter

- **Offline field app.** With TileMap on Android, distribute a licensed raster archive and keep edits as separate application data. For an existing MapComposeMP app with a working provider, first check whether the provider and current UI already cover the workflow.
- **Show only major streets at low zoom.** If you have line coordinates, use [zoom visibility](../consumer-tests/ZoomRoads.kt). If the dataset is MVT and styling by feature attributes is essential, consider a vector renderer. TileMap has no built-in MVT decoder.
- **Put controls on a marker.** The [route example](../examples/showcase/src/main/kotlin/example/Routes.kt) draws numbered composables and handles selection. Cluster or filter large sets of points. The number of simultaneously visible UI elements matters even when the data is local.

TileMap embeds a [modified MapComposeMP engine](../ENGINE.md). The TileMap public API uses a different state and content model. See [migration notes](integration.md) before replacing an existing map. This table compares documented workflows. It makes no cross-library performance claims.
