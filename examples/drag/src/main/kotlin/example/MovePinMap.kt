package example

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.tilemap.GeoPoint
import dev.tilemap.TileMap
import dev.tilemap.TileSource
import dev.tilemap.draggableMarker
import dev.tilemap.rememberTileMapState

@Composable
fun MovePinMap(source: TileSource<GeoPoint>, initial: GeoPoint) {
    val point = remember(initial) { mutableStateOf(initial) }
    val state = rememberTileMapState(center = initial, zoom = 2.0)
    TileMap(tileSource = source, state = state) {
        draggableMarker(
            id = "stop",
            position = point.value,
            contentDescription = "Место встречи",
            onDragEnd = { point.value = it }
        )
    }
}
