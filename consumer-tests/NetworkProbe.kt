package example

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

private suspend fun awaitState(test: () -> Boolean) {
    snapshotFlow(test).first { it }
}

/** Runs only in a test build against the test server on localhost. */
@Composable
fun NetworkProbe(base: String, get: suspend (String) -> String, report: (String) -> Unit) {
    val a = rememberTileMapState(GeoPoint(0.0, 0.0), 0.0)
    val b = rememberTileMapState(GeoPoint(0.0, 0.0), 0.0)
    var first by remember { mutableStateOf(true) }
    var second by remember { mutableStateOf(true) }
    var path by remember { mutableStateOf("a") }
    var phase by remember { mutableStateOf("start") }
    val errors = remember { mutableListOf<TileError>() }
    val bad = remember { ColorPainter(Color(0xffe44037)) }
    val pending = remember { ColorPainter(Color(0xffdaeae8)) }
    val size = with(LocalDensity.current) { 192.toDp() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(14.dp)) {
        BasicText(phase)
        if (first) {
            OsmMap(url = "$base/$path/{z}/{x}/{y}.png", state = a, attribution = {},
                modifier = Modifier.size(size), onTileError = { errors.add(it) })
        }
        if (second) {
            val source = rememberOsmTileSource("$base/b/{z}/{x}/{y}.png", zoomRange = 0..0,
                userAgent = "TileConsumer/1.0",
                http = TileHttpOptions(maxRetries = 0))
            TileMap(source, state = b, modifier = Modifier.size(size),
                placeholders = TilePlaceholders(loading = pending, error = bad),
                onTileError = { errors.add(it) })
        }
    }
    LaunchedEffect(base) {
        fun step(label: String) {
            phase = label
            report(label)
        }
        try {
            withTimeout(45_000) {
                step("both")
                val parallel = async { get("$base/app") }
                awaitState { a.loadState.loaded == 1 && b.loadState.failed == 1 && b.tileError != null }
                check(b.tileError?.httpStatus == 503 && b.tileError?.retryable == true)
                check(a.tileError == null && parallel.await() == "ok")
                step("cache")
                a.reloadTiles()
                awaitState { a.loadState.loaded == 1 || a.tileError != null }
                check(a.tileError == null)
                step("retry")
                b.reloadTiles()
                check(b.tileError == null)
                awaitState { b.loadState.phase == TileLoadPhase.Complete || b.tileError != null }
                check(b.tileError == null)
                step("change")
                path = "slow"
                while (get("$base/entered") != "yes") delay(100)
                step("disposeA")
                first = false
                awaitState { !a.isReady }
                check(a.loadState == TileLoadState() && a.tileError == null)
                check(get("$base/app") == "ok")
                b.reloadTiles()
                awaitState { b.loadState.loaded == 1 || b.tileError != null }
                check(b.tileError == null)
                step("disposeB")
                second = false
                awaitState { !b.isReady }
                check(get("$base/app") == "ok")
                check(errors.size == 1 && errors.single().httpStatus == 503)
                step("PASS")
            }
        } catch (failure: Throwable) {
            step("FAIL-$phase-${failure::class.simpleName}")
            throw failure
        }
    }
}
