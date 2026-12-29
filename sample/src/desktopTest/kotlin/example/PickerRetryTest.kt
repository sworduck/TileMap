@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package example

import androidx.compose.foundation.layout.Box
import dev.tilemap.*
import dev.tilemap.sample.frames
import dev.tilemap.sample.onUi
import dev.tilemap.sample.scene
import dev.tilemap.sample.tap
import dev.tilemap.sample.until
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

class PickerRetryTest {
    @Test fun dismissedMessagesDoNotHideRetriesOrCauseFullReloads() = onUi {
        val png = checkNotNull(PickerRetryTest::class.java.getResourceAsStream("/city/0/0/0.png")).use { it.readBytes() }
        val space = PixelSpace("floor", 512, 512, 2)
        lateinit var camera: TileMapState<PixelPoint>
        lateinit var zones: TileOverlayState
        val lab = Lab()
        lab.base.set(Fault.Error)
        lab.zones.set(Fault.Invalid)
        val pending = CompletableDeferred<Unit>()
        val failed = TileId(1, 1, 1)
        val baseCalls = CopyOnWriteArrayList<TileId>()
        val zoneCalls = CopyOnWriteArrayList<TileId>()
        val base = TileSource("floor", space) { id ->
            baseCalls.add(id)
            when {
                id == failed && lab.base.fault == Fault.Error -> error("offline")
                id == TileId(1, 0, 0) -> { pending.await(); png }
                id.x == 0 -> null
                else -> png
            }
        }
        val overlay = TileSource("zones", space) { id ->
            zoneCalls.add(id)
            when {
                id == failed && lab.zones.fault == Fault.Invalid -> byteArrayOf(1, 2, 3)
                id.x == 0 -> null
                else -> png
            }
        }
        val ui = scene {
            camera = rememberTileMapState(PixelPoint(256.0, 256.0), 1.0)
            zones = rememberTileOverlayState()
            Box {
                TileMap(base, state = camera) { tileOverlay("zones", overlay, state = zones) }
                RetryRows(lab, camera, zones, zones = true, listFailed = false, detailsFailed = false)
            }
        }
        try {
            ui.frames()
            ui.until("mixed visible results on both layers") {
                camera.loadState == TileLoadState(4, 1, 1, 1) &&
                    zones.loadState == TileLoadState(4, 1, 2, 1) && baseCalls.size == 4
            }
            camera.dismissTileError()
            zones.dismissTileError()
            ui.frames(3)
            assertNull(camera.tileError)
            assertNull(zones.tileError)

            // The first button retries the base. Only the overlay button remains afterwards.
            ui.tap(24, 24)
            ui.until("base restored with the original request still pending") {
                camera.loadState == TileLoadState(4, 2, 1, 0)
            }
            assertEquals(1, zones.loadState.failed)
            assertEquals(4, zoneCalls.size)
            ui.tap(24, 24)
            ui.until("invalid overlay repaired") { zones.loadState == TileLoadState(4, 2, 2, 0) }
            pending.complete(Unit)
            ui.until("original request finished") { camera.loadState == TileLoadState(4, 3, 1, 0) }
            for (calls in listOf(baseCalls, zoneCalls)) {
                assertEquals(4, calls.take(4).distinct().size)
                assertEquals(listOf(failed), calls.drop(4))
            }
        } finally {
            pending.complete(Unit)
            ui.close()
        }
    }
}
