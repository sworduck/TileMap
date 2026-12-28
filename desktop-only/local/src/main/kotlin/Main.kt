package consumer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicInteger

private fun routeBounds(points: List<GeoPoint>): MapBounds<GeoPoint>? {
    if (points.isEmpty()) return null
    return MapBounds(GeoPoint(points.maxOf { it.latitude }, points.minOf { it.longitude }),
        GeoPoint(points.minOf { it.latitude }, points.maxOf { it.longitude }))
}

fun main() = runBlocking(Dispatchers.Main) {
    val loads = AtomicInteger()
    val trail = listOf(GeoPoint(40.0, -12.0), GeoPoint(36.0, 12.0))
    var fitted = false
    show("route", { fitted && loads.get() > 0 }) {
        val source = xyzTileSource(id = "track-map", zoomRange = 0..17) { loads.incrementAndGet(); png }
        val state = rememberTileMapState(trail.first(), 3.0)
        TileMap(tileSource = source, state = state, modifier = Modifier.fillMaxSize()) {
            marker("me", trail.last()) { Box(Modifier.size(12.dp).background(Color.Blue)) }
            polyline("trail", trail, width = 3.dp)
        }
        LaunchedEffect(state.isReady) {
            if (state.isReady) {
                routeBounds(trail)?.let { state.fitBounds(it, padding = 16.dp) }
                fitted = true
            }
        }
    }
    var switched = false
    show("floor", { switched }) {
        var floorId by remember { mutableIntStateOf(1) }
        val source = TileSource("floor-$floorId", PixelSpace("building-a", 8192, 4096, 6)) { png }
        val camera = rememberTileMapState(PixelPoint(4096.0, 2048.0), 2.0)
        key(floorId) {
            TileMap(tileSource = source, state = camera) {
                marker("gate", PixelPoint(128.0, 3072.0)) { Box(Modifier.size(12.dp).background(Color.Red)) }
            }
            LaunchedEffect(camera.isReady) {
                if (camera.isReady) {
                    if (floorId == 1) floorId = 2 else {
                        camera.moveTo(PixelPoint(128.0, 3072.0), 5.0)
                        switched = true
                    }
                }
            }
        }
    }
    check(loads.get() > 0)
}
