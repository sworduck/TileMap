package dev.tilemap.androidexample

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*

/** Compiled against the published Android AAR. The calls are independent usage examples. */
@Suppress("unused")
@Composable
private fun publicApiCalls(source: TileSource<GeoPoint>, state: TileMapState<GeoPoint>, point: GeoPoint) {
    TileMap(source)
    TileMap(source, Modifier, state) { marker("one", point) }
    TileMap(source, TileLoading(1), Modifier, state)
    TileMap(source, loading = TileLoading(2)) { marker("two", point) }
    TileMap(
        source, state = state, contentPadding = PaddingValues(12.dp),
        loading = TileLoading(3, TileLoadOrder.From(.5f, .8f)),
        placeholders = TilePlaceholders(),
        gestureMode = TileGestureMode.TwoFinger,
        onMapClick = {}, onMapLongClick = {}, onGestureStart = {},
        onViewportIdle = {}, onTileError = {}
    ) {
        marker("spot", point) { DefaultMapMarker(Modifier.size(24.dp), Color.Red) }
    }
    MapCenterButton(state, point, 3.0, "Center")
    MapCenterButton(state, point, modifier = Modifier.size(56.dp))
    DefaultMapMarker(Color.Blue)
}
