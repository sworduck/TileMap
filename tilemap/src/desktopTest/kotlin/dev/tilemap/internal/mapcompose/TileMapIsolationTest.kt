@file:OptIn(dev.tilemap.internal.session.TileProviderInternal::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.internal.session.TileFailure
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlinx.coroutines.*

class TileMapIsolationTest {
    @Test fun t2CompatibleSwapAndReturnToA() = ui {
        val callsA = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val errors = mutableListOf<TileError>()
        val a = xyzTileSource("A", 0..0) {
            if (callsA.incrementAndGet() == 1) png() else png("B/0/0/0")
        }
        val b = xyzTileSource("B", 0..0) {
            started.complete(Unit)
            withContext(NonCancellable) { withTimeout(6000) { release.await() } }
            error("late B")
        }
        var source by mutableStateOf(a)
        try {
            withScene(content = { TileMap(source, style = flat, onTileError = { errors.add(it) }) }) {
                until("A visible") { pixel() == MINT }
                source = b
                until("B loading") { started.isCompleted }
                frame("soft-b-waiting") { assertEquals(MINT, it.getColor(70, 70)) }
                source = a
                frames(3)
                release.complete(Unit)
                until("second A") { pixel() == PEACH }
                frames(8)
                assertTrue(errors.isEmpty())
                assertEquals(2, callsA.get())
            }
        } finally { release.complete(Unit) }
    }

    @Test fun t3OwnerChangeIsCleanFromFirstFrame() = ui {
        for (status in listOf(403, 404, 200)) {
            var owner by mutableStateOf(0)
            val errors = mutableListOf<TileError>()
            val ready = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val oldStarted = CompletableDeferred<Unit>()
            val oldGate = CompletableDeferred<Unit>()
            val oldDone = CompletableDeferred<Unit>()
            val a = xyzTileSource("same", 1..1) { tile ->
                if (tile.x == 1 && tile.y == 1) {
                    oldStarted.complete(Unit)
                    try {
                        withContext(NonCancellable) { withTimeout(6000) { oldGate.await() } }
                        error("old owner")
                    } finally { oldDone.complete(Unit) }
                }
                png()
            }
            val b = xyzTileSource("same", 1..1) {
                ready.complete(Unit)
                release.await()
                when (status) {
                    403 -> throw TileFailure(TileErrorKind.HTTP_STATUS, status)
                    404 -> null
                    else -> png("B/0/0/0")
                }
            }
            try {
                withScene(512, content = {
                    key(owner) {
                        val first = owner == 0
                        Box {
                            TileMap(if (first) a else b, style = flat, onTileError = { errors.add(it) })
                            if (first) {
                                // Screen-owned marker, card and banner share the same access key.
                                Box(Modifier.offset(220.dp, 220.dp).size(48.dp).background(Color.Blue))
                                Box(Modifier.offset(30.dp, 330.dp).size(70.dp).background(Color.Black))
                                Box(Modifier.size(100.dp, 20.dp).background(Color.Red))
                            }
                        }
                    }
                }) {
                    until("A and a delayed old request") { oldStarted.isCompleted && pixel() == MINT }
                    frame("owner-a") {
                        assertEquals(0xff0000ff.toInt(), it.getColor(240, 240))
                        assertEquals(0xffff0000.toInt(), it.getColor(10, 10))
                        assertEquals(0xff000000.toInt(), it.getColor(50, 350))
                    }
                    owner = 1
                    fun checkBlank(name: String) = frame(name) { bmp ->
                        for (y in 0..511) for (x in 0..511) {
                            check(bmp.getColor(x, y) == WHITE) { "Old pixel at ($x, $y)" }
                        }
                    }
                    checkBlank("owner-b-first-$status")
                    until("B pending") { ready.isCompleted }
                    oldGate.complete(Unit)
                    until("late A") { oldDone.isCompleted }
                    checkBlank("owner-b-pending-$status")
                    release.complete(Unit)
                    when (status) {
                        403 -> until("safe HTTP errors") { errors.size == 4 }
                        200 -> until("B pixels") { pixel() == PEACH }
                    }
                    frames(12)
                    if (status == 200) assertEquals(PEACH, pixel())
                    else checkBlank("owner-b-final-$status")
                    if (status == 403) assertTrue(errors.all {
                        it.kind == TileErrorKind.HTTP_STATUS && it.httpStatus == 403
                    }) else assertTrue(errors.isEmpty())
                }
            } finally {
                oldGate.complete(Unit)
                release.complete(Unit)
            }
        }
    }

    @Test fun resizeToZeroAndReopen() = ui {
        var side by mutableIntStateOf(0)
        lateinit var state: TileMapState<PixelPoint>
        val calls = AtomicInteger()
        val plan = TileSource("floor", PixelSpace("sheet", 1024, 1024, 1)) {
            calls.incrementAndGet()
            png()
        }
        withScene(512, content = {
            state = rememberTileMapState(PixelPoint(384.0, 384.0), 0.0)
            Box { TileMap(plan, Modifier.requiredSize(side.dp), state, style = flat) }
        }) {
            frames(8)
            assertFalse(state.isReady)
            assertEquals(0, calls.get())
            repeat(2) {
                val before = calls.get()
                side = 512
                // isReady covers camera geometry only. Wait for this session's tiles, not a
                // nonzero counter left over from the previous mount.
                until("reopened") {
                    state.isReady && calls.get() > before && state.loadState.phase == TileLoadPhase.Complete
                }
                assertEquals(PixelPoint(384.0, 384.0), state.center)
                side = 0
                until("zero size") { !state.isReady }
                val after = calls.get()
                frames(8)
                assertEquals(after, calls.get())
            }
        }
    }

    @Test fun zeroSizeCancelsInFlightLoadWithoutStartingTheQueue() = ui {
        var side by mutableIntStateOf(512)
        lateinit var state: TileMapState<PixelPoint>
        val starts = AtomicInteger()
        val cancelled = AtomicInteger()
        val plan = TileSource("floor", PixelSpace("sheet", 1024, 1024, 1)) {
            starts.incrementAndGet()
            try { awaitCancellation() } finally { cancelled.incrementAndGet() }
        }
        // Occupy the only worker. Further tiles must stay queued until this session closes.
        withScene(512, workers = 1, content = {
            state = rememberTileMapState(PixelPoint(384.0, 384.0), 0.0)
            Box { TileMap(plan, Modifier.requiredSize(side.dp), state, style = flat) }
        }) {
            repeat(2) { pass ->
                side = 512
                until("first request") { state.isReady && starts.get() == pass + 1 }
                side = 0
                until("session cancelled") { !state.isReady && cancelled.get() == pass + 1 }
                frames(8)
                assertEquals(pass + 1, starts.get())
            }
        }
    }

    @Test fun overviewAndMinScaleUpdate() = ui {
        val addresses = java.util.concurrent.ConcurrentHashMap.newKeySet<TileId>()
        val source = TileSource("plan", PixelSpace("floor", 1024, 1024, 1)) { t ->
            addresses.add(t)
            png("floor/0/${t.x}/${t.y}")
        }
        var min by mutableDoubleStateOf(-1.0)
        withScene(512, content = {
            TileMap(source, style = flat, behavior = TileMapBehavior(minDisplayZoom = min))
        }) {
            until("overview") { addresses.size == 16 && pixel() == 0xff75c8b6.toInt() }
            min = 0.0
            until("detail") { pixel() != 0xff75c8b6.toInt() && pixel() != WHITE }
            assertTrue(addresses.all { it.z == 0 })
        }
    }
}
