package dev.tilemap.networkexample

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
private fun publicApiCalls(url: String, cache: TileDiskCache, state: TileMapState<GeoPoint>, point: GeoPoint) {
    TileMap(url)
    TileMap(url, Modifier, state) { marker("one", point) }
    TileMap(url, TileLoading(1), Modifier, state)
    TileMap(url, loading = TileLoading(2)) { marker("two", point) }
    TileMap(
        url, state = state, contentPadding = PaddingValues(12.dp),
        loading = TileLoading(3, TileLoadOrder.From(.5f, .8f)),
        diskCache = cache, placeholders = TilePlaceholders(),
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
