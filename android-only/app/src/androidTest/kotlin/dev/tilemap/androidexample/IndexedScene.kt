package dev.tilemap.androidexample

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import java.util.concurrent.atomic.AtomicInteger

/** Exercises the published Android artifact with several batches of actionable markers. */
fun showIndexedScene(activity: MainActivity, result: AtomicInteger) {
    val source = TileSource("local", PixelSpace("page", 8192, 8192, 6)) { null }
    val center = PixelPoint(4096.0, 4096.0)
    val ids = (0..255).toList()
    activity.setContent {
        val state = rememberTileMapState(center, 5.0)
        TileMap(source, state = state, onMapClick = { result.addAndGet(1000) }) {
            markers(ids, key = { "pin-$it" },
                position = { PixelPoint(it * 8.0, 256.0) },
                contentDescription = { "Far $it" }, onClick = { result.addAndGet(100) })
            marker("target", center, Offset(.5f, .5f), contentDescription = "Target",
                onClick = { result.incrementAndGet() }) {
                Box(Modifier.size(32.dp).background(Color.Blue))
            }
        }
    }
}
