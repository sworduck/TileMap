package dev.tilemap.sample

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.withTimeout
import ovh.plrapps.mapcompose.api.*
import ovh.plrapps.mapcompose.core.TileStreamProvider
import ovh.plrapps.mapcompose.ui.MapUI
import ovh.plrapps.mapcompose.ui.layout.Forced
import ovh.plrapps.mapcompose.ui.state.MapState
import kotlin.time.TimeSource

private data class Trial(val size: Int, val wrapped: Boolean, val run: Int)
private val trials = buildList {
    for (n in listOf(100, 1000)) for (run in 0..5) {
        add(Trial(n, run % 2 == 1, run))
        add(Trial(n, run % 2 == 0, run))
    }
}

private class Draws(count: Int) {
    private val seen = BooleanArray(count)
    private var start = TimeSource.Monotonic.markNow()
    var count = 0
    var first = 0L
    var last = 0L
    fun begin() { start = TimeSource.Monotonic.markNow() }
    fun record(index: Int) {
        if (seen[index]) return
        seen[index] = true
        last = start.elapsedNow().inWholeMicroseconds
        if (++count == 1) first = last
    }
}

@Composable
private fun Dot(index: Int, draws: Draws) {
    Box(Modifier.size(4.dp).drawBehind {
        drawCircle(Color.Blue)
        draws.record(index)
    })
}

/** Sample-only comparison of a mounted empty map receiving one new list. Run 0 warms up. */
@Composable
fun InsertionProbe(report: (String) -> Unit) {
    var index by remember { mutableIntStateOf(0) }
    val trial = trials.getOrNull(index)
    if (trial == null) {
        LaunchedEffect(Unit) { report("done") }
        return
    }
    key(trial) {
        val draws = remember { Draws(trial.size) }
        val space = remember { PixelSpace("trial", 1024, 1024, 3) }
        val positions = remember {
            val cols = if (trial.size == 100) 10 else 40
            List(trial.size) { i ->
                PixelPoint(300 + 424.0 * (i % cols) / (cols - 1), 300 + 424.0 * (i / cols) / (trial.size / cols - 1))
            }
        }
        val ids = remember { positions.indices.toList() }
        var show by remember { mutableStateOf(false) }
        if (trial.wrapped) {
            val source = remember { TileSource("trial", space) { null } }
            val camera = rememberTileMapState(PixelPoint(512.0, 512.0), 2.0)
            TileMap(source, state = camera, style = TileMapStyle(background = Color.White, fadeInMillis = 0)) {
                if (show) markers(ids, key = { it.toString() }, position = { positions[it] },
                    anchor = Offset(.5f, .5f)) { Dot(it, draws) }
            }
        } else {
            val map = remember {
                MapState(3, 1024, 1024, 256, 4) {
                    minimumScaleMode(Forced(.25))
                    maxScale(1.0)
                    scale(1.0)
                }.apply {
                    disableRotation()
                    disableFadeIn()
                    setMapBackground(Color.White)
                    addLayer(TileStreamProvider { _, _, _ -> null })
                }
            }
            DisposableEffect(map) { onDispose { map.shutdown() } }
            MapUI(Modifier.fillMaxSize(), map)
            if (show) DisposableEffect(map) {
                for (id in ids) {
                    val p = space.project(positions[id])
                    map.addMarker(id.toString(), p.x, p.y, relativeOffset = Offset(-.5f, -.5f),
                        clickable = false) { Dot(id, draws) }
                }
                onDispose { /* Each trial owns a fresh map. */ }
            }
        }
        LaunchedEffect(Unit) {
            repeat(8) { withFrameNanos { } }
            draws.begin()
            show = true
            withTimeout(30000) {
                while (draws.count < trial.size) withFrameNanos { }
            }
            val label = if (trial.wrapped) "TileMap" else "MapUI"
            report("$label,${trial.size},${trial.run},${draws.first},${draws.last},${draws.count}")
            index++
        }
    }
}
