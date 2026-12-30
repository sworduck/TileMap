@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlin.math.abs
import kotlin.test.*

class ControlsTest {
    @Test fun recoveryHintsRespectTheSourceAndServerStatus() {
        val text = MapStrings()
        val network = TileError("source", TileId(0, 0, 0), TileErrorKind.NETWORK)
        assertEquals("Could not connect to the map source", text.tileError(network))
        assertEquals("Check your connection and try again", text.tileError(network.copy(retryable = true)))
        val limited = network.copy(kind = TileErrorKind.HTTP_STATUS, httpStatus = 429, retryable = true)
        assertEquals("HTTP 429. Try again later", text.tileError(limited))
        assertEquals("HTTP 403", text.tileError(limited.copy(httpStatus = 403, retryable = false)))
    }

    private val source = TileSource("floor", PixelSpace("p",1024,1024,3)) { null }
    private val middle = PixelPoint(512.0,512.0)

    @Test fun builtInModifiersApplyToTheActualPinAndButton() = ui {
        val state = TileMapState(middle, 2.0)
        var pin = IntSize.Zero
        var button = IntSize.Zero
        var standard = IntSize.Zero
        withScene(content = {
            TileMap(source, state = state) {
                marker("pin", middle) {
                    DefaultMapMarker(Modifier.onSizeChanged { pin = it }.size(22.dp, 30.dp))
                }
                marker("plain", middle) {
                    Box(Modifier.onSizeChanged { standard = it }) { DefaultMapMarker() }
                }
            }
            MapCenterButton(state, PixelPoint(600.0, 512.0),
                modifier = Modifier.onSizeChanged { button = it }.size(68.dp))
        }) {
            until("measured controls") { state.isReady && pin.width > 0 && button.width > 0 && standard.width > 0 }
            assertEquals(IntSize(22, 30), pin)
            assertEquals(IntSize(32, 40), standard)
            assertEquals(IntSize(68, 68), button)
            touch(32, 32)
            until("centered") { abs(state.center.x - 600) < 1 }
        }
    }

    @Test fun markerLineAndMapDispatchToOneCurrentHandler() = ui {
        val state = TileMapState(middle,2.0)
        val route = listOf(PixelPoint(300.0,512.0), PixelPoint(724.0,512.0))
        val hits = mutableListOf<String>()
        var top by mutableStateOf("first")
        withScene(content = {
            val name = top
            TileMap(source,state = state,onMapClick = { hits.add("map") },onMapLongClick = { hits.add("hold") }) {
                polyline("low",route,onClick = { hits.add("low") })
                if (name.isNotBlank()) polyline("high",route,zIndex = 3f) { hits.add(name) }
                marker("pin",middle,Offset(.5f,.5f),contentDescription = "pin", onClick = { hits.add("pin") }) {
                    Box(Modifier.size(36.dp))
                }
            }
            TileMapControls(state,zoom = {})
        }) {
            until("ready") { state.isReady }
            frames(20)
            touch(128,128)
            touch(69,132)
            top = "second"
            frames(6)
            touch(69,132)
            top = ""
            frames(6)
            touch(69,132)
            touch(69,201)
            val point = Offset(69f,200f)
            sendPointerEvent(PointerEventType.Press,point,type = PointerType.Touch)
            frames(62)
            sendPointerEvent(PointerEventType.Release,point,type = PointerType.Touch)
            frames(28)
            assertEquals(listOf("pin","first","second","low","map","hold"), hits)
        }
    }

    @Test fun manualDragPausesFollowAndResumeUsesLatestPosition() = ui {
        val state = TileMapState(middle,2.0)
        val follow = MapFollowState()
        var target by mutableStateOf(PixelPoint(570.0,512.0))
        var gestures = 0
        withScene(content = {
            TileMap(source,state = state,onGestureStart = { gestures++ })
            MapFollowEffect(state,target,follow,animated = false)
        }) {
            until("initial follow") { abs(state.center.x - 570) < 1 }
            fun event(type: PointerEventType, x: Int) =
                sendPointerEvent(type, Offset(x.toFloat(),128f), type = PointerType.Touch)
            event(PointerEventType.Press,70)
            for (x in 80..150 step 10) { event(PointerEventType.Move,x); frames(2) }
            frames(15)
            event(PointerEventType.Release,150)
            until("follow paused") { !follow.enabled }
            assertEquals(1,gestures)
            target = PixelPoint(620.0,512.0)
            frames(10)
            assertTrue(state.center.x < 570)
            follow.resume()
            until("follow resumed") { abs(state.center.x - 620) < 1 }
        }
    }
}
