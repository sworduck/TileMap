@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import dev.tilemap.*
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class TileMapLoadTest {
    @Test fun immediateSourcesExposeTheFirstCompletedFrame() = ui {
        val bytes = png()
        val floor = PixelSpace("instant", 512, 512, 1)
        val source = TileSource("instant", floor) { bytes }
        repeat(12) { pass ->
            val state = TileMapState(PixelPoint(256.0, 256.0), 0.0)
            val overlay = TileOverlayState()
            val withLayer = pass % 2 == 0
            withScene(512, workers = 4, content = {
                TileMap(source, state = state, style = flat) {
                    if (withLayer) tileOverlay("coverage", source, state = overlay)
                }
            }) {
                until("warm source $pass, without any camera changes") {
                    state.loadState.loaded == 4 && (!withLayer || overlay.loadState.loaded == 4)
                }
                assertEquals(TileLoadPhase.Complete, state.loadState.phase)
            }
        }
    }

    @Test fun t1TimeoutAndHealthyTiles() = ui {
        val main = Thread.currentThread()
        for (workers in listOf(1, 4)) {
            val side = if (workers == 1) 512 else 1024
            val count = (side / 256) * (side / 256)
            val calls = AtomicInteger()
            val timedOut = ConcurrentHashMap.newKeySet<TileId>()
            val errors = mutableListOf<TileError>()
            val source = TileSource("sheet", PixelSpace("floor", side, side, 1)) { tile ->
                if (calls.incrementAndGet() <= workers) {
                    timedOut.add(tile)
                    withTimeout(30) { awaitCancellation() }
                }
                png()
            }
            withScene(side, workers, content = {
                TileMap(source, style = flat, onTileError = {
                    assertSame(main, Thread.currentThread())
                    errors.add(it)
                })
            }) {
                until("all $count requests, healthy images and timeout events") {
                    errors.size == workers && calls.get() == count && frame { bmp ->
                        (0 until count).all { i ->
                            val x = i % (side / 256)
                            val y = i / (side / 256)
                            val color = if (TileId(0, x, y) in timedOut) WHITE else MINT
                            bmp.getColor(x * 256 + 70, y * 256 + 70) == color
                        }
                    }
                }
                assertEquals(timedOut.toSet(), errors.map { it.tile }.toSet())
                assertTrue(errors.all { it.kind == TileErrorKind.TIMEOUT && it.retryable })
                frame("t1-$workers") {}
            }
        }
    }

    @Test fun t1OwnerCancellation() = ui {
        val calls = AtomicInteger()
        val cancelled = CompletableDeferred<Unit>()
        val errors = mutableListOf<TileError>()
        val source = xyzTileSource("waiting", 0..0) {
            calls.incrementAndGet()
            try { awaitCancellation() } finally {
                if (!currentCoroutineContext().isActive) cancelled.complete(Unit)
            }
        }
        var mounted by mutableStateOf(true)
        lateinit var state: TileMapState<GeoPoint>
        withScene(workers = 1, content = {
            state = rememberTileMapState(GeoPoint(0.0, 0.0), 0.0)
            if (mounted) TileMap(source, state = state, onTileError = { errors.add(it) })
        }) {
            until("waiting owner") { calls.get() == 1 && state.isReady }
            withContext(Dispatchers.Default) {
                assertFailsWith<IllegalStateException> { state.reloadTiles() }
            }
            mounted = false
            until("shutdown") { cancelled.isCompleted && !state.isReady }
            assertFailsWith<IllegalStateException> { state.reloadTiles() }
            frames(24)
            assertEquals(1, calls.get())
            assertTrue(errors.isEmpty())
        }
    }

    @Test fun t2ReloadDuringLoad() = ui {
        for (throwLate in listOf(false, true)) {
            val calls = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val errors = mutableListOf<TileError>()
            val source = xyzTileSource("local", 0..0) {
                if (calls.incrementAndGet() == 1) {
                    started.complete(Unit)
                    withContext(NonCancellable) { withTimeout(6000) { release.await() } }
                    if (throwLate) error("old backend")
                    png()
                } else png("B/0/0/0")
            }
            lateinit var state: TileMapState<GeoPoint>
            try {
                withScene(workers = 1, content = {
                    state = rememberTileMapState(GeoPoint(0.0, 0.0), 0.0)
                    TileMap(source, state = state, style = flat, onTileError = { errors.add(it) })
                }) {
                    until("first request") { started.isCompleted && state.isReady }
                    val before = state.center to state.zoom
                    state.reloadTiles()
                    frames(3)
                    release.complete(Unit)
                    until("reloaded bytes") { pixel() == PEACH }
                    frames(10)
                    assertEquals(PEACH, pixel())
                    assertEquals(2, calls.get())
                    assertEquals(before, state.center to state.zoom)
                    assertTrue(errors.isEmpty())
                }
            } finally { release.complete(Unit) }
            assertFalse(state.isReady)
        }
    }

    @Test fun t2SameIdNewLoaderCallbackAndRevision() = ui {
        val calls = AtomicInteger()
        val old = mutableListOf<TileError>()
        val fresh = mutableListOf<TileError>()
        var revision by mutableStateOf("1")
        var changed by mutableStateOf(false)
        lateinit var state: TileMapState<GeoPoint>
        withScene(content = {
            state = rememberTileMapState(GeoPoint(0.0, 0.0), 0.0)
            val update = changed
            val rev = revision
            val source = xyzTileSource("tiles", 0..0, revision = rev) {
                calls.incrementAndGet()
                when {
                    rev == "2" -> png("B/0/0/0")
                    update -> error("secret token")
                    else -> png()
                }
            }
            TileMap(source, state = state, style = flat.copy(filterTiles = !update),
                behavior = TileMapBehavior(panEnabled = !update),
                onTileError = { if (update) fresh.add(it) else old.add(it) })
        }) {
            until("initial bytes") { pixel() == MINT }
            changed = true
            frames(12)
            assertEquals(1, calls.get())
            state.reloadTiles()
            until("new loader") { fresh.isNotEmpty() }
            assertEquals(TileError("tiles", TileId(0, 0, 0), TileErrorKind.PROVIDER), fresh.single())
            assertTrue(old.isEmpty())
            revision = "2"
            until("revision 2") { pixel() == PEACH }
            assertEquals(3, calls.get())
        }
    }

    @Test fun badBytesAndNullDoNotBlockLaterTiles() = ui {
        val errors = mutableListOf<TileError>()
        val calls = AtomicInteger()
        val plan = TileSource("image", PixelSpace("floor", 512, 512, 1)) {
            when (calls.incrementAndGet()) {
                1 -> null
                2 -> byteArrayOf()
                3 -> byteArrayOf(0x01, 0x02)
                else -> png()
            }
        }
        withScene(512, 1, content = { TileMap(plan, style = flat, onTileError = { errors.add(it) }) }) {
            until("valid image after a corrupt image") {
                calls.get() == 4 && errors.size >= 2 && frame { bmp ->
                    listOf(70, 326).any { x -> listOf(70, 326).any { y -> bmp.getColor(x, y) == MINT } }
                }
            }
            // Empty bytes and non-empty undecodable bytes are distinct failures. A null is a miss.
            assertEquals(2, errors.size)
            assertEquals(2, errors.map { it.tile }.distinct().size)
            assertTrue(errors.all { it.kind == TileErrorKind.INVALID_IMAGE })
        }
    }
}
