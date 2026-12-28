@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import dev.tilemap.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class PublicShortcutsTest {
    @Test fun overviewUsesSourceSpaceAndSurvivesTileSwitches() = ui {
        var source by mutableStateOf(TileSource("base", PixelSpace("plan", 1024, 1024, 3)) { null })
        lateinit var state: TileMapState<PixelPoint>
        withScene(512, content = {
            state = rememberTileMapState(source)
            TileMap(source, state = state)
        }) {
            until("overview") { state.isReady && state.zoom == 1.0 }
            val original = state
            assertEquals(PixelPoint(512.0,512.0), state.center)
            val selected = PixelPoint(432.0,448.0)
            state.moveTo(selected,2.0)
            until("zoomed") { state.center == selected }
            source = TileSource("second", PixelSpace("plan", 1024, 1024, 3)) { null }
            frames(8)
            assertSame(original, state)
            assertEquals(selected, state.center)
            source = TileSource("other", PixelSpace("other", 2048, 2048, 4)) { null }
            until("new space") { state !== original && state.isReady }
            assertEquals(PixelPoint(1024.0,1024.0), state.center)
            assertFalse(original.tryReloadTiles())
        }
    }

    @Test fun geographicOverviewRetriesOnlyTheOverlayAndStopsWhenDetached() = ui {
        val base = AtomicInteger()
        val top = AtomicInteger()
        val source = xyzTileSource("base", 0..0) { base.incrementAndGet(); png() }
        val mask = xyzTileSource("mask", 0..0) {
            if (top.incrementAndGet() == 1) byteArrayOf(1,2,3) else png()
        }
        var show by mutableStateOf(true)
        var visible by mutableStateOf(true)
        lateinit var camera: TileMapState<GeoPoint>
        lateinit var overlay: TileOverlayState
        var custom by mutableStateOf(true)
        var clicks = 0
        withScene(512, content = {
            camera = rememberTileMapState()
            overlay = rememberTileOverlayState()
            if (show) TileMap(source, state = camera) {
                tileOverlay("mask", mask, state = overlay, visible = visible)
            }
            if (custom) TileErrorBanner(overlay, retryLabel = "Go", onRetry = { clicks++ })
            else TileErrorBanner(state = overlay)
        }) {
            until("invalid image") { overlay.loadState.failed == 1 && overlay.tileError != null && camera.loadState.loaded == 1 }
            assertEquals(GeoPoint(0.0, 0.0), camera.center)
            frames(3)
            touch(480,32)
            until("custom handler") { clicks == 1 }
            assertEquals(1, top.get())
            custom = false
            frames(6)
            touch(480,32)
            until("default retry") { overlay.loadState.loaded == 1 && overlay.tileError == null }
            assertEquals(1, base.get())
            assertEquals(2, top.get())
            assertTrue(overlay.tryReloadTiles())
            until("overlay reload") { top.get() == 3 }
            visible = false
            until("overlay detached") { !overlay.isAttached }
            assertFalse(overlay.tryReloadTiles())
            assertTrue(camera.tryReloadTiles())
            until("base reload") { base.get() == 2 }
            show = false
            until("map detached") { !camera.isReady }
            assertFalse(camera.tryReloadTiles())
        }
    }
}
