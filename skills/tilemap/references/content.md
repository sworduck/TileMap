# Camera and map content

## List selection and clustering

A cluster groups nearby items on screen. This is independent of the tile provider. Keep the input list immutable between changes and replace it on updates. Give each item a unique string key that survives reorder, renaming and movement. Store the selected ID in the caller and derive the current item from the latest list.

~~~kotlin
// Stops.kt
import androidx.compose.runtime.Composable
import dev.tilemap.*

data class Stop(val id: String, val name: String, val point: GeoPoint)

@Composable
fun StopMap(stops: List<Stop>, select: (String) -> Unit) {
    val camera = rememberTileMapState(GeoPoint(51.5074, -0.1278), 12.0)
    val pins = rememberMarkerClusters(
        camera, stops, key = Stop::id, position = Stop::point,
        contentDescription = Stop::name,
        onItemClick = { select(it.id) }
    )
    OsmMap(state = camera) {
        clusteredMarkers(pins)
    }
}
~~~

`OsmMap` requires `tilemap-ktor`. The same cluster calls work with core and `TileMap(source, state = camera)`. For custom buttons use Compose outside the map in a bounded `Box`. Keep attribution clear of controls and insets.

- For a short ungrouped list use `markers(items = stops, key = Stop::id, position = Stop::point, contentDescription = Stop::name, onClick = { select(it.id) })` inside the map. For dense datasets prefer clustering. `ClusterOptions` controls radius, minimum size and disable zoom. The default interaction can disambiguate coincident markers. An explicit `onClusterClick` replaces both default zoom and chooser. For observation or a custom chooser use the `ClusterInteraction` overload.
- To hide objects until zoom 14 wrap their scene calls in `visibleAtZoom(minZoom = 14.0) { … }`. The maximum bound is exclusive. To avoid preparing a hidden cluster layer, branch on `rememberZoomVisibility(camera, minZoom = 14.0).value` before the scene, keeping the map itself composed.
- For a movable point use `draggableMarker` with a label and commit the new position from `onDragEnd`. For a fixed reticle use `locationPicker(onConfirm = …)`. Neither requires a location permission.

## Camera lifetime and clicks

Initial values seed a remembered camera. Passing `state` to `OsmMap` takes precedence over `center` and `zoom`. After the map is ready, use a coroutine from a click or a keyed effect for `camera.animateTo(point, zoom)`. A new list, fresh fix or recomposition should not continually undo map gestures. `onViewportIdle` reports the settled camera including the initial viewport. Tile loading may continue.

~~~kotlin
// ServiceArea.kt
import androidx.compose.runtime.Composable
import dev.tilemap.*

@Composable
fun ServiceArea(
    source: TileSource<GeoPoint>, center: GeoPoint, select: () -> Unit
) {
    val camera = rememberTileMapState(center, 13.0)
    TileMap(source, state = camera) {
        circle("area", center, radiusMeters = 500.0,
            action = MapAction("Select service area") { select() })
        visibleAtZoom(minZoom = 14.0) {
            marker("entrance", center, contentDescription = "Entrance", onClick = select)
        }
    }
}
~~~

Use `polygon` for a supplied boundary and holes, `polyline` for a route. A meaningful `MapAction` label makes a clickable shape accessible. Use a per-source camera via `rememberTileMapState(source)` for a non-geographic grid. When reusing a screen in a scrolling parent consider `TileGestureMode.TwoFinger`.
