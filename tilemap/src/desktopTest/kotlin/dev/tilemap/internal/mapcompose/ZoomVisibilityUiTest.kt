@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class ZoomVisibilityUiTest {
    private val center = GeoPoint(0.0, 0.0)
    private val base = xyzTileSource("base", 0..16) { null }

    @Test fun cameraGatesWorkOnBothSidesOfComposition() = ui {
        var inside = 0
        var outside = 0
        var prepared = false
        var mounted = false
        val calls = AtomicInteger()
        val cancelled = CompletableDeferred<Unit>()
        val detail = xyzTileSource("detail", 0..16) {
            calls.incrementAndGet()
            try { awaitCancellation() } finally { cancelled.complete(Unit) }
        }
        lateinit var state: TileMapState<GeoPoint>
        lateinit var overlay: TileOverlayState
        withScene(content = {
            state = rememberTileMapState(center, 12.99)
            overlay = rememberTileOverlayState()
            val visible by rememberZoomVisibility(state, 13.0, 14.0)
            if (visible) DisposableEffect(Unit) {
                prepared = true
                onDispose { prepared = false }
            }
            SideEffect { outside++ }
            TileMap(base, state = state) {
                inside++
                visibleAtZoom(13.0, 14.0) {
                    tileOverlay("tile", detail, state = overlay)
                    marker("pin", center, contentDescription = "Pin", onClick = {}) {
                        DisposableEffect(Unit) {
                            mounted = true
                            onDispose { mounted = false }
                        }
                        Box(Modifier.size(20.dp))
                    }
                }
            }
        }) {
            until("camera") { state.isReady }
            frames(4)
            assertFalse(prepared || mounted || overlay.isAttached)
            assertEquals(0, calls.get())
            state.moveTo(center, 13.0)
            until("at lower bound") { prepared && mounted && overlay.isAttached && calls.get() > 0 }
            frames(4)
            val stable = inside to outside
            for (zoom in listOf(13.01, 13.75, 13.25, 13.99)) {
                state.moveTo(center, zoom)
                frames(3)
            }
            assertEquals(stable, inside to outside)
            state.moveTo(center, 14.0)
            until("upper bound") { !prepared && !mounted && !overlay.isAttached && cancelled.isCompleted }
            state.moveTo(center, 13.0)
            until("return") { mounted && prepared && overlay.isAttached }
            state.moveTo(center, 12.99)
            until("back out") { !mounted && !prepared && !overlay.isAttached }
        }
    }

    @Test fun implicitCameraAndChangingBounds() = ui {
        var threshold by mutableDoubleStateOf(0.0)
        lateinit var overlay: TileOverlayState
        val source = xyzTileSource("overview", 0..0) { null }
        withScene(content = {
            overlay = rememberTileOverlayState()
            TileMap(source) {
                visibleAtZoom(threshold) { tileOverlay("details", base, state = overlay) }
            }
        }) {
            until("implicit camera") { overlay.isAttached }
            threshold = 0.25
            until("hidden") { !overlay.isAttached }
            threshold = -1.0
            until("back") { overlay.isAttached }
        }
    }

    @Test fun helperRebindsWhenCameraChanges() = ui {
        var replacement by mutableStateOf(false)
        var visible = false
        withScene(content = {
            val first = rememberTileMapState(center, 12.99)
            val second = rememberTileMapState(center, 13.0)
            val enabled by rememberZoomVisibility(if (replacement) second else first, 13.0)
            visible = enabled
        }) {
            frames(3)
            assertFalse(visible)
            replacement = true
            until("second camera") { visible }
            replacement = false
            until("first camera") { !visible }
        }
    }

    @Test fun restoredViewportAndReplacementSourceReevaluateVisibility() = ui {
        var shown by mutableStateOf(true)
        var limited by mutableStateOf(false)
        val overview = xyzTileSource("overview", 0..12) { null }
        val details = xyzTileSource("labels", 0..16) { null }
        lateinit var state: TileMapState<GeoPoint>
        lateinit var overlay: TileOverlayState
        var prepared = false
        withScene(content = {
            val holder = rememberSaveableStateHolder()
            if (shown) holder.SaveableStateProvider("map") {
                state = rememberTileMapState(center, 10.0)
                overlay = rememberTileOverlayState()
                val show by rememberZoomVisibility(state, 13.0)
                prepared = show
                TileMap(if (limited) overview else base, state = state) {
                    visibleAtZoom(13.0) { tileOverlay("labels", details, state = overlay) }
                }
            }
        }) {
            until("initial viewport") { state.isViewportSettled }
            assertFalse(prepared || overlay.isAttached)
            state.moveTo(center, 14.0)
            until("details") { state.isViewportSettled && prepared && overlay.isAttached }
            val old = state
            shown = false
            until("dispose") { !old.isReady && !overlay.isAttached }
            shown = true
            until("restored") { state !== old && state.isViewportSettled && prepared && overlay.isAttached }
            assertEquals(14.0, state.zoom, 0.001)
            limited = true
            until("lower source ceiling") { state.isViewportSettled && !prepared && !overlay.isAttached }
            assertEquals(12.0, state.zoom, 0.001)
        }
    }
}
