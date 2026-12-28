@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import dev.tilemap.*
import kotlinx.coroutines.delay
import kotlin.test.*

class SlowPanTest {
    @Test fun crossingSlopAfterLongPressStillPansWithoutClicking() = ui {
        val source = TileSource("paper", PixelSpace("page", 1024, 1024, 3)) { null }
        val start = PixelPoint(512.0, 512.0)
        val state = TileMapState(start, 2.0)
        var clicks = 0
        withScene(content = {
            TileMap(source, state = state, onMapClick = { clicks++ }) {
                marker("m", start, contentDescription = "m", onClick = { clicks++ })
            }
        }) {
            until("ready") { state.isViewportSettled }
            fun event(type: PointerEventType, x: Float) =
                sendPointerEvent(type, Offset(x, 112f), type = PointerType.Touch)
            for (drag in listOf(false, true)) {
                event(PointerEventType.Press, 128f)
                event(PointerEventType.Move, 129f)
                delay(800)
                if (drag) for (x in 130..188 step 2) {
                    event(PointerEventType.Move, x.toFloat())
                    frames()
                }
                event(PointerEventType.Release, if (drag) 188f else 129f)
                frames(30)
                assertEquals(0, clicks)
                if (!drag) assertEquals(start.x, state.center.x, 1.0)
            }
            assertTrue(state.center.x < start.x - 25, "Long drag lost at ${state.center}")
            touch(50, 50)
            assertEquals(1, clicks)
        }
    }
}
