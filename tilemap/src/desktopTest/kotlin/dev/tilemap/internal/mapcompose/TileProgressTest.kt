@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import dev.tilemap.*
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.*

class TileProgressTest {
    @Test fun cameraAndTileReadinessAreIndependentAndReloadDropsOldCounts() = ui {
        val gate = CompletableDeferred<Unit>()
        val state = TileMapState(PixelPoint(256.0,256.0), 1.0)
        val bytes = png()
        var source by mutableStateOf(TileSource("first", PixelSpace("floor",512,512,2)) { id ->
            when {
                id.x == 0 && id.y == 0 -> bytes
                id.x == 0 -> null
                id.y == 0 -> error("offline")
                else -> { gate.await(); byteArrayOf(1,2,3) }
            }
        })
        val errors = mutableSetOf<TileErrorKind>()
        var observed = TileLoadState()
        withScene(512, content = {
            TileMap(source, state = state, onTileError = { errors.add(it.kind) })
            val load = state.loadState
            SideEffect { observed = load }
        }) {
            until("partial") { state.isViewportSettled && observed == TileLoadState(4,1,1,1) }
            assertEquals(TileLoadPhase.Partial, observed.phase)
            assertEquals(.75f, observed.progress)
            gate.complete(Unit)
            until("finished with misses") { observed == TileLoadState(4,1,1,2) && errors.size == 2 }
            assertEquals(TileLoadPhase.Incomplete, observed.phase)
            assertEquals(setOf(TileErrorKind.PROVIDER, TileErrorKind.INVALID_IMAGE), errors)
            source = TileSource("second", source.space) { bytes }
            until("healthy") { observed.phase == TileLoadPhase.Complete }
            state.reloadTiles()
            assertEquals(TileLoadPhase.Preparing, state.loadState.phase)
            until("loaded again") { state.loadState.loaded == 4 }
        }
        assertEquals(TileLoadState(), state.loadState)
    }
}
