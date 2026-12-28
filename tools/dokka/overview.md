# Module TileMap

Raster maps for Jetpack Compose and Compose Desktop. Start with [dev.tilemap.OsmMap] for a connected map or [dev.tilemap.TileMap] for a custom source.

| Artifact | Entry point | Platforms |
| --- | --- | --- |
| tilemap | [dev.tilemap.TileMap] | Android and Desktop JVM |
| tilemap-ktor | [dev.tilemap.OsmMap] | Android and Desktop JVM |
| tilemap-roads | [dev.tilemap.roads.rememberRoads] | Android and Desktop JVM |
| tilemap-editor | [dev.tilemap.editor.LineEditorMap] | Android and Desktop JVM |
| tilemap-mbtiles | [dev.tilemap.rememberMbTiles] | Android |
| tilemap-location | [dev.tilemap.location.rememberAndroidLocation] | Android |

The core, HTTP sources and MBTiles share the dev.tilemap package. MBTiles and the Android location adapter belong in Android source sets.
