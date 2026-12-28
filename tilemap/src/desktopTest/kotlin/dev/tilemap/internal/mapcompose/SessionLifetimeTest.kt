@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import dev.tilemap.*
import dev.tilemap.internal.LocalMapMetrics
import dev.tilemap.internal.MapMetrics
import kotlinx.coroutines.*
import kotlin.test.*

class SessionLifetimeTest {
    @Test fun remountWithPendingReadsAndReuseStateWithoutLateCallbacks() = ui {
        val metrics = MapMetrics()
        val state = TileMapState(PixelPoint(300.0, 300.0), 2.0)
        val space = PixelSpace("floor", 1024, 1024, 3)
        var show by mutableStateOf(false)
        var policy by mutableStateOf(TileLoading(1))
        var style by mutableStateOf(flat)
        var generation by mutableIntStateOf(0)
        val stale = mutableListOf<Int>()
        val blocked = TileSource("blocked", space) { awaitCancellation() }
        withScene(content = {
            CompositionLocalProvider(LocalMapMetrics provides metrics) {
                if (show) {
                    val owner = generation
                    TileMap(blocked, loading = policy, style = style, state = state,
                        onViewportIdle = { if (!show || generation != owner) stale.add(owner) },
                        onTileError = { stale.add(owner) })
                }
            }
        }) {
            repeat(24) { round ->
                generation = round
                val before = metrics.opened
                show = true
                until("in-flight read $round") { state.isReady && metrics.loads.active > 0 }
                assertEquals(1, metrics.sessions)
                assertEquals(before + 1, metrics.opened)
                val target = PixelPoint(400.0 + round, 450.0)
                state.moveTo(target)
                val placed = state.center
                style = style.copy(filterTiles = !style.filterTiles)
                frames(2)
                assertEquals(before + 1, metrics.opened)
                val started = metrics.loads.started
                policy = TileLoading(if (policy.parallelism == 1) 3 else 1)
                until("new engine $round") {
                    state.isReady && metrics.opened == before + 2 && metrics.loads.started > started
                }
                assertEquals(placed.x, state.center.x, 0.01)
                assertEquals(placed.y, state.center.y, 0.01)
                val animation = launch { state.animateTo(PixelPoint(750.0, 730.0)) }
                frames(2)
                show = false
                until("shutdown $round") {
                    !state.isReady && metrics.sessions == 0 && metrics.loads.active == 0 && animation.isCompleted
                }
                assertTrue(animation.isCancelled)
                assertNull(state.viewport)
                assertNull(state.tileError)
                assertFalse(state.isViewportSettled)
                assertEquals(TileLoadState(), state.loadState)
                assertEquals(0, metrics.writers)
                assertEquals(0, metrics.queued)
            }
            frames(27)
            assertTrue(stale.isEmpty(), "Late callbacks from $stale")
            assertEquals(48, metrics.opened)
            assertEquals(metrics.loads.started, metrics.loads.cancelled)
        }
    }
}
