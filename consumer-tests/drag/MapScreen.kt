package example

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

private val cases = listOf("click", "hold", "fast", "cancel", "static", "disabled", "pan", "geo", "snap", "removed")
private class Events {
    var starts = 0
    var moves = 0
    var ends = 0
    var cancels = 0
    var taps = 0
    var background = 0
    var navigation = 0
}

@Composable
fun DragChecks(report: (String) -> Unit, send: (Int, Offset) -> Unit) {
    var index by remember { mutableIntStateOf(0) }
    if (index == cases.size) {
        PickerChecks(cases.size, report, send)
        return
    }
    val mode = cases[index]
    key(mode) {
        val finish: (String) -> Unit = { report("$mode $it"); index++ }
        if (mode == "geo") {
            val source = remember { xyzTileSource("empty", 0..18) { null } }
            Screen(source, GeoPoint(55.7512, 37.6184), 15.0, mode, finish, send)
        } else {
            val source = remember { TileSource("local", PixelSpace("plan",4096,4096,4)) { null } }
            Screen(source, PixelPoint(2048.0,2048.0), 3.0, mode, finish, send)
        }
    }
}

@Composable
private fun <P : Any> Screen(
    source: TileSource<P>, initial: P, zoom: Double, mode: String,
    finish: (String) -> Unit, send: (Int, Offset) -> Unit
) {
    val state = rememberTileMapState(initial, zoom)
    var position by remember { mutableStateOf(initial) }
    var preview by remember { mutableStateOf<P?>(null) }
    var visible by remember { mutableStateOf(true) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val events = remember { Events() }
    val hold = mode == "hold" || mode == "pan" || mode == "cancel"
    val fixed = mode == "static"
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        TileMap(source, state = state, contentPadding = PaddingValues(bottom = 40.dp),
            behavior = TileMapBehavior(panEnabled = !fixed, zoomEnabled = !fixed),
            onMapClick = { events.background++ }, onMapLongClick = { events.background++ },
            onGestureStart = { events.navigation++ }
        ) {
            val vertex = preview ?: position
            if (source.space is PixelSpace) {
                // Preview in the application must survive unrelated recompositions.
                val far = state.screenToPoint(Offset(240f, 400f))
                if (far != null) polyline("link", listOf(vertex, far))
            }
            marker("lower", initial, anchor = Offset(.5f,.5f), contentDescription = "Below",
                onClick = { events.background++ }) { Box(Modifier.size(48.dp)) }
            if (visible) draggableMarker(
                id = "point", position = position, contentDescription = "Move stop",
                onDragEnd = { events.ends++; preview = null; position = it },
                anchor = Offset(.5f,.5f), zIndex = 2f, dragEnabled = mode != "disabled",
                dragStart = if (hold) MarkerDragStart.LongPress else MarkerDragStart.AfterSlop,
                constrainPosition = if (mode == "snap") ({ point ->
                    val candidate = checkNotNull(state.pointToScreen(point))
                    val start = checkNotNull(state.pointToScreen(initial))
                    state.screenToPoint(Offset(candidate.x, start.y))
                }) else null,
                onDragStart = { events.starts++ }, onDrag = { events.moves++; preview = it },
                onDragCancel = { events.cancels++; preview = null }, onClick = { events.taps++ }
            ) {
                Box(Modifier.size(48.dp).background(Color.Red))
            }
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.isViewportSettled }.first { it }
        delay(200)
        val start = checkNotNull(state.pointToScreen(initial))
        val down = origin + start + Offset(12f, -8f)
        val delta = Offset(144f, -72f)
        val click = mode == "click"
        send(0, down)
        delay(if (hold && mode != "pan") 720 else 50)
        if (!click) repeat(12) { n ->
            send(2, down + delta * ((n+1)/12f))
            if (mode == "removed" && n == 5) visible = false
            delay(28)
        }
        send(if (mode == "cancel") 3 else 1, if (click) down else down + delta)
        delay(440)
        val old = checkNotNull(state.pointToScreen(initial))
        val distance = checkNotNull(state.pointToScreen(position)) - old
        val panned = mode == "pan" || mode == "disabled"
        val canceled = mode == "cancel" || mode == "removed"
        val dropped = !click && !panned && !canceled
        fun count(flag: Boolean) = if (flag) 1 else 0
        val expected = if (!dropped) Offset.Zero else if (mode == "snap") Offset(delta.x,0f) else delta
        val camera = (start - old).getDistance()
        val passed = events.starts == count(dropped || canceled) && events.ends == count(dropped) &&
            events.cancels == count(canceled) && events.taps == count(click) && events.background == 0 &&
            (events.navigation > 0) == panned && (if (panned) camera > 10 else camera < 1) &&
            (distance - expected).getDistance() < 1 && preview == null &&
            (events.moves > 0) == (dropped || canceled)
        val counts = with(events) { "$starts,$moves,$ends,$cancels,$taps,$background,$navigation" }
        finish("${if (passed) "PASS" else "FAIL"} events=$counts delta=${distance.x.roundToInt()},${distance.y.roundToInt()} camera=${camera.roundToInt()}")
    }
}
