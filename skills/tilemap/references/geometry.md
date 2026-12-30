# Geometry and editing

## Supplied road features

In 0.2.0 or later, add `prepareAtZoom = 13.0` next to `visibleAt` for a likely next zoom band. This reads hidden keys and paths ahead of display. Use cheap pure selectors and immutable lists. Omit the argument for on-demand loading or Maven Central 0.1.1.

Use core `polyline` for a few paths. For high counts use `tilemap-roads` and import `dev.tilemap.roads` functions. This layer needs point lists from the app. A raster road image is a tile overlay. Streets baked into a raster basemap cannot be picked or filtered individually. This release has no MVT decoder.

~~~kotlin
// Streets.kt
import androidx.compose.runtime.Composable
import dev.tilemap.*
import dev.tilemap.roads.rememberRoads
import dev.tilemap.roads.roads

data class Street(val id: String, val points: List<GeoPoint>, val firstZoom: Double)

@Composable
fun Streets(
    base: TileSource<GeoPoint>, streets: List<Street>,
    onStreet: (Street, GeoPoint) -> Unit
) {
    val camera = rememberTileMapState(base)
    val layer = rememberRoads(camera, streets, Street::id, Street::points,
        visibleAt = { ZoomRange(minZoom = it.firstZoom) })
    TileMap(base, state = camera) {
        roads(layer, onClick = onStreet)
    }
}
~~~

For large road layers, leave the pan cache disabled unless profiling shows a benefit. With `RoadPanCache()`, the entire padding must fit. In 0.2.0 or later, `RoadPanCache(minPadding = 8.dp)` allows the margin to shrink under the per-layer image budget. Keep the minimum positive and no larger than `padding`. Version 0.1.1 accepts fixed padding only. Test at a constant zoom and check antialiasing during motion.

Use immutable geometry and stable IDs. Check the zoom threshold and tap position. Use optional `RoadGrouping`, `RoadPanCache` or `RoadSimplification` only when profiling and visual requirements justify them. Keep click accuracy and translucent overlaps in the test set.

## Edit a document

Use `tilemap-editor` for undo, cancellation and validation. Start with a self-contained editor and pass a stable document identity as `sessionKey`. Preserve holes. Commit to the host only on acceptance.

~~~kotlin
// Parcel.kt
import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.TileSource
import dev.tilemap.editor.PolygonEditorMap

@Composable
fun Parcel(
    id: String, source: TileSource<GeoPoint>,
    outer: List<GeoPoint>, holes: List<List<GeoPoint>>,
    cancel: () -> Unit,
    save: (List<GeoPoint>, List<List<GeoPoint>>) -> Unit
) {
    PolygonEditorMap(source, outer, holes, sessionKey = id,
        onCancel = cancel, onDone = save)
}
~~~

For a simple line, use `LineEditorMap(source, points, sessionKey = id, onDone = saveLine)`. For dynamic polygon fill use the `layer` slot with `polygonEditor(it, fillPreview = PolygonFillPreview.Dynamic)`.

For a custom editor keep `rememberLineEditor` or `rememberPolygonEditor` above any loading or basemap switch. Pass the applicable coordinate space for validation. Bind the document and the current camera with `rememberLineEditing` or `rememberPolygonEditing` before the map. Inside use `lineEditor` or `polygonEditor`. Put `EditorToolbar` alongside the map. Keep the draft while switching compatible sources, and explicitly resolve incompatible grids or changed server revisions. Test drag, undo, redo, cancel, invalid geometry and re-entry.
