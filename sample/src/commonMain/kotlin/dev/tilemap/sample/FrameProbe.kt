package dev.tilemap.sample

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import kotlinx.io.Buffer
import ovh.plrapps.mapcompose.api.*
import ovh.plrapps.mapcompose.core.TileStreamProvider
import ovh.plrapps.mapcompose.ui.MapUI
import ovh.plrapps.mapcompose.ui.layout.Forced
import ovh.plrapps.mapcompose.ui.state.MapState
import kotlin.math.sin
import kotlin.time.TimeSource

/** Fixed local workload for the external Android benchmark application. */
@Composable
fun FrameProbe(case: String, tile: ByteArray, report: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        if (width > 0 && height > 0) key(case, width, height) {
            FrameScene(case, tile, width, height, report)
        }
    }
}

@Composable
private fun FrameScene(case: String, tile: ByteArray, width: Int, height: Int, report: (String) -> Unit) {
    val wrapped = case.startsWith("map-")
    val kind = case.substringAfter('-')
    val actionable = kind.startsWith("actions")
    val standard = actionable || kind.startsWith("standard")
    val count = if (kind == "track") 0 else
        kind.removePrefix("standard").removePrefix("actions").toInt().also {
            require(it in listOf(0, 100, 1000, 7000))
        }
    val tileRequested = remember { MutableStateFlow(false) }
    // Keep the original scene on large phones. Avoid waiting for offscreen IDs on smaller windows.
    val spanX = minOf(790.0, width * .8)
    val spanY = minOf(1580.0, height * .8)
    val midpoint = PixelPoint(4096.0,4096.0)
    val grid = remember { PixelSpace("probe",8192,8192,6) }
    val positions = remember {
        List(count) { i ->
            val cols = if (count == 100) 10 else if (count == 1000) 40 else 100
            PixelPoint(4095 + spanX * ((i % cols).toDouble() / cols - .5),
                4090 + spanY * ((i / cols).toDouble() / (count / cols) - .5))
        }
    }
    val track = remember {
        if (kind != "track") emptyList() else List(10000) {
            PixelPoint(3700 + it * .078, 4096 + 520 * sin(it / 440.0) + 22 * sin(it / 12.0))
        }
    }
    val ids = remember { positions.indices.toList() }
    val seen = remember { mutableSetOf<Int>() }
    var show by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    val icon: @Composable (Int) -> Unit = remember {
        { i ->
            if (standard) Box(Modifier.drawWithContent { drawContent(); seen.add(i) }) {
                DefaultMapMarker()
            } else Box(Modifier.size(3.dp).drawBehind { drawCircle(Color.Blue); seen.add(i) })
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (wrapped) {
            val source = remember { TileSource("probe", grid) { tileRequested.value = true; tile } }
            val state = rememberTileMapState(midpoint, 5.0)
            TileMap(source, state = state, style = TileMapStyle(fadeInMillis = 0, background = Color.White)) {
                if (show) {
                    markers(ids, key = { it.toString() }, position = { positions[it] },
                        anchor = Offset(.5f,.5f), contentDescription = { if (actionable) "Pin $it" else null },
                        onClick = if (actionable) ({ _: Int -> }) else null, content = icon)
                    if (track.isNotEmpty()) polyline("track",track,Color.Red,4.dp)
                }
            }
        } else {
            val map = remember {
                MapState(6,8192,8192,256,4) {
                    minimumScaleMode(Forced(.03125)); maxScale(1.0); scale(1.0); scroll(.5,.5)
                }.apply {
                    disableRotation(); disableFadeIn(); setMapBackground(Color.White)
                    if (actionable) onMarkerClick { _, _, _ -> }
                    addLayer(TileStreamProvider { _, _, _ -> tileRequested.value = true; Buffer().apply { write(tile) } })
                }
            }
            DisposableEffect(map) { onDispose { map.shutdown() } }
            MapUI(Modifier.fillMaxSize(), map)
            if (show) DisposableEffect(map) {
                for (i in ids) {
                    val p = grid.project(positions[i])
                    map.addMarker(i.toString(), p.x, p.y, relativeOffset = Offset(-.5f,-.5f),
                        clickable = actionable) { icon(i) }
                }
                if (track.isNotEmpty()) map.addPath("track", color = Color.Red, width = 4.dp,
                    simplify = if (case.startsWith("default-")) null else 0f) {
                    for (p in track) addPoint(p.x / 8192, p.y / 8192)
                }
                onDispose { }
            }
        }
        if (ready) Box(Modifier.size(12.dp).semantics { contentDescription = "Ready-$case" })
    }
    LaunchedEffect(Unit) {
        withTimeout(15000L) { tileRequested.first { it } }
        delay(700)
        val start = TimeSource.Monotonic.markNow()
        show = true
        while (seen.size < count && start.elapsedNow().inWholeSeconds < 110) withFrameNanos { }
        report("size=$count, drawn=${seen.size}, elapsedMs=${start.elapsedNow().inWholeMilliseconds}, window=${width}x$height, case=$case")
        repeat(6) { withFrameNanos { } }
        ready = seen.size == count
    }
}
