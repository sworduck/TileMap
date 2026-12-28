@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import dev.tilemap.*
import dev.tilemap.internal.scene.buildScene
import kotlinx.coroutines.*
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class RasterOverlayTest {
    private val origin = GeoPoint(0.0, 0.0)
    private val base = xyzTileSource("base", 0..0) { png() }

    @Test fun slowLayerDoesNotBlockBaseAndHidingCancels() = ui {
        for (limit in listOf(1, 4)) {
            val baseCalls = AtomicInteger()
            val source = xyzTileSource("base", 0..0) { baseCalls.incrementAndGet(); png() }
            val started = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val blocked = xyzTileSource("slow", 0..0) {
                started.complete(Unit)
                try { awaitCancellation() } finally { stopped.complete(Unit) }
            }
            var show by mutableStateOf(true)
            lateinit var state: TileOverlayState
            withScene(workers = limit, content = {
                state = rememberTileOverlayState()
                TileMap(source, style = flat) { tileOverlay("weather", blocked, state = state, visible = show) }
            }) {
                until("base behind pending overlay") { pixel() == MINT && started.isCompleted && state.loadState.pending == 1 }
                show = false
                until("removed overlay") { !state.isAttached && stopped.isCompleted }
                assertEquals(MINT, pixel())
                assertEquals(1, baseCalls.get())
                assertEquals(TileLoadState(), state.loadState)
            }
        }
    }

    @Test fun opacityOrderAndReloadAreLocal() = ui {
        val calls = List(3) { AtomicInteger() }
        val a = xyzTileSource("base", 0..0) { calls[0].incrementAndGet(); png() }
        val b = xyzTileSource("road", 0..0) { calls[1].incrementAndGet(); png("B/0/0/0") }
        val c = xyzTileSource("rain", 0..0) { calls[2].incrementAndGet(); png() }
        var z by mutableFloatStateOf(0f)
        var opacity by mutableFloatStateOf(1f)
        lateinit var roads: TileOverlayState
        withScene(content = {
            roads = rememberTileOverlayState()
            TileMap(a, style = flat) {
                tileOverlay("b", b, opacity = opacity, zIndex = z, state = roads)
                tileOverlay("c", c)
            }
        }) {
            until("declaration order") { calls.all { it.get() == 1 } && roads.loadState.loaded == 1 && pixel() == MINT }
            z = 1f
            until("reordered") { pixel() == PEACH }
            opacity = 0.5f
            until("mixed pixels") { ((pixel() shr 16) and 255) in 211..215 }
            opacity = 0f
            until("fully transparent") { pixel() == MINT }
            assertEquals(listOf(1, 1, 1), calls.map { it.get() })
            roads.reloadTiles()
            until("targeted reload") { calls[1].get() == 2 && roads.loadState.loaded == 1 }
            assertEquals(listOf(1, 2, 1), calls.map { it.get() })
        }
        assertFalse(roads.isAttached)
    }

    @Test fun missingBaseAndOverlayFailuresAreIndependent() = ui {
        val source = xyzTileSource("none", 0..0) { null }
        val broken = xyzTileSource("bad", 0..0) { byteArrayOf(1, 2) }
        val errors = mutableListOf<TileError>()
        val main = Thread.currentThread()
        var good by mutableStateOf(false)
        lateinit var overlay: TileOverlayState
        lateinit var camera: TileMapState<GeoPoint>
        withScene(content = {
            overlay = rememberTileOverlayState()
            camera = rememberTileMapState(origin, 0.0)
            TileMap(source, state = camera, style = flat, placeholders = TilePlaceholders(ColorPainter(Color.Red)),
                onTileError = { fail("wrong error recipient") }) {
                tileOverlay("ink", if (good) base else broken, state = overlay) {
                    assertSame(main, Thread.currentThread())
                    errors.add(it)
                }
            }
        }) {
            until("overlay reports bad PNG") {
                overlay.loadState.failed == 1 && errors.size == 1 && camera.loadState.missing == 1
            }
            assertEquals(TileErrorKind.INVALID_IMAGE, overlay.tileError?.kind)
            assertEquals(0xffff0000.toInt(), pixel())
            assertNull(camera.tileError)
            overlay.dismissTileError()
            assertNull(overlay.tileError)
            good = true
            until("overlay independently rendered over a missing base") { pixel() == MINT && overlay.loadState.loaded == 1 }
            assertEquals(1, camera.loadState.missing)
        }
    }

    @Test fun zoomUsesAbsoluteAddressesAndDropsUnavailableLevels() = ui {
        val ids = CopyOnWriteArrayList<TileId>()
        val a = xyzTileSource("a", 0..2) { png() }
        val b = xyzTileSource("b", 1..1, tileSize = 512) { ids.add(it); png("B/0/0/0") }
        lateinit var camera: TileMapState<GeoPoint>
        lateinit var overlay: TileOverlayState
        withScene(content = {
            camera = rememberTileMapState(origin, 0.0)
            overlay = rememberTileOverlayState()
            TileMap(a, state = camera, style = flat) { tileOverlay("b", b, state = overlay) }
        }) {
            until("out of range") { overlay.isAttached && pixel() == MINT }
            assertTrue(ids.isEmpty())
            camera.moveTo(origin, 1.0)
            until("overlay 2x2") { overlay.loadState.loaded == 4 && pixel() == PEACH }
            assertEquals(setOf(TileId(1,0,0), TileId(1,1,0), TileId(1,0,1), TileId(1,1,1)), ids.toSet())
            camera.moveTo(origin, 2.0)
            until("base alone") { overlay.loadState.visible == 0 && pixel() == MINT }
            assertEquals(4, ids.size)
        }
    }

    @Test fun sharedRequestLimitAndPixelSpace() = ui {
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val space = PixelSpace("floor", 512, 512, 1)
        fun layer(name: String) = TileSource(name, space) {
            peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
            try { delay(55); png() } finally { active.decrementAndGet() }
        }
        val layers = List(4) { layer("source$it") }
        val states = List(3) { TileOverlayState() }
        withScene(side = 512, workers = 2, content = {
            TileMap(layers.first(), style = flat) {
                states.forEachIndexed { i, state -> tileOverlay("layer$i", layers[i+1], state = state) }
            }
        }) {
            until("four independent grids") { states.all { it.loadState.loaded == 4 } }
            assertEquals(2, peak.get())
        }
    }

    @Test fun revisionReplacementRejectsLateFailuresAndReloadUsesLatestLoader() = ui {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val late = CompletableDeferred<Unit>()
        var version by mutableStateOf("old")
        var recover by mutableStateOf(false)
        val errors = mutableListOf<TileError>()
        val calls = AtomicInteger()
        lateinit var layer: TileOverlayState
        try {
            withScene(content = {
                layer = rememberTileOverlayState()
                val revision = version
                val ready = recover
                val source = xyzTileSource("service", 0..0, revision = revision) {
                    calls.incrementAndGet()
                    if (revision == "old") {
                        started.complete(Unit)
                        withContext(NonCancellable) { withTimeout(5000) { release.await() } }
                        late.complete(Unit)
                        error("late error")
                    }
                    if (!ready) error("server")
                    png("B/0/0/0")
                }
                TileMap(base, style = flat) {
                    tileOverlay("o", source, state = layer) { errors.add(it) }
                }
            }) {
                until("old revision starts") { started.isCompleted }
                version = "new"
                until("new revision failed") { errors.size == 1 && layer.loadState.failed == 1 }
                assertEquals(TileErrorKind.PROVIDER, layer.tileError?.kind)
                recover = true
                frames(3)
                assertEquals(2, calls.get())
                layer.reloadTiles()
                until("latest loader") { pixel() == PEACH && layer.loadState.loaded == 1 }
                release.complete(Unit)
                until("old request returned") { late.isCompleted }
                frames(5)
                assertNull(layer.tileError)
                assertEquals(1, errors.size)
                assertEquals(PEACH, pixel())
                assertEquals(3, calls.get())
            }
        } finally { release.complete(Unit) }
    }

    @Test fun panningRetainsOverlappingTilesAndReleasesTheRest() = ui {
        val space = PixelSpace("site", 1024, 256, 1)
        val source = TileSource("floor", space) { png() }
        val ids = CopyOnWriteArrayList<Int>()
        val equipment = TileSource("devices", space) {
            ids.add(it.x)
            if (it.x == 1) null else png("B/0/0/0")
        }
        lateinit var camera: TileMapState<PixelPoint>
        lateinit var layer: TileOverlayState
        withScene(content = {
            camera = rememberTileMapState(PixelPoint(240.0, 128.0), 0.0)
            layer = rememberTileOverlayState()
            TileMap(source, state = camera, style = flat, placeholders = TilePlaceholders(ColorPainter(Color.Red))) {
                tileOverlay("devices", equipment, state = layer)
            }
        }) {
            until("first two columns") { layer.loadState == TileLoadState(2, 1, 1) && pixel() == PEACH }
            camera.moveTo(PixelPoint(496.0, 128.0))
            until("unobscured base through missing tile") { 2 in ids && pixel() == MINT && layer.loadState.loaded == 1 }
            assertEquals(listOf(0, 1, 2), ids.sorted())
        }
    }

    @Test fun invalidDeclarationsRejectedBeforeIO() {
        val floor = PixelSpace("x", 512, 512, 1)
        val source = TileSource("a", floor) { error("no requests") }
        val state = TileOverlayState()
        fun invalid(block: MapScope<PixelPoint>.() -> Unit) {
            assertFailsWith<IllegalArgumentException> { buildScene(floor, TileMapStyle(), content = block) }
        }
        invalid { tileOverlay("a", source); tileOverlay("a", source) }
        invalid { tileOverlay("a", source, state = state); tileOverlay("b", source, state = state) }
        invalid { tileOverlay("a", source, opacity = Float.NaN) }
        invalid { tileOverlay("a", source, zIndex = Float.POSITIVE_INFINITY) }
        invalid { tileOverlay("a", TileSource("b", PixelSpace("x", 511, 512, 1)) { null }) }
        invalid { tileOverlay("a", TileSource("b", PixelSpace("other", 512, 512, 1)) { null }) }
    }
}
