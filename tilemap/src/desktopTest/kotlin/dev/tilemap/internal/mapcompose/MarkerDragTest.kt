@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.internal.scene.buildScene
import kotlin.test.*

private val plan = TileSource("plan", PixelSpace("floor", 1024, 1024, 3)) { null }
private val here = PixelPoint(512.0, 512.0)
private val middle = Offset(.5f, .5f)
private fun ImageComposeScene.point(type: PointerEventType, x: Int, y: Int = 128) =
    sendPointerEvent(type, Offset(x.toFloat(), y.toFloat()), type = PointerType.Touch)
private fun ImageComposeScene.red(x: Int = 128, y: Int = 128) =
    frame { it.getColor(x, y) == Color.Red.toArgb() }

@Composable
private fun Handle() = Box(Modifier.size(36.dp).background(Color.Red))

class MarkerDragTest {
    @Test fun fullOffsetLatestCallbacksAndReleaseInBothCameraModes() = ui {
        for (interactive in listOf(true, false)) {
            val state = TileMapState(here, 2.0)
            val log = mutableListOf<String>()
            var position by mutableStateOf(here)
            var version by mutableIntStateOf(1)
            var preview by mutableStateOf<PixelPoint?>(null)
            val behavior = TileMapBehavior(panEnabled = interactive, zoomEnabled = interactive)
            withScene(content = {
                val number = version
                CompositionLocalProvider(LocalMarkerVirtualization provides MarkerVirtualization(minCount = 1)) {
                    TileMap(plan, state = state, style = flat, behavior = behavior,
                        onMapClick = { log += "map" }, onGestureStart = { log += "pan" }) {
                        marker("under", here, middle, contentDescription = "Under", onClick = { log += "under" }) {
                            Box(Modifier.size(30.dp))
                        }
                        draggableMarker("id", position, "Point", { position = it; log += "end$number" },
                            anchor = middle, zIndex = 1f, dragStart = MarkerDragStart.AfterSlop,
                            onDragStart = { log += "start$number" }, onDrag = { preview = it },
                            onDragCancel = { log += "cancel" }, onClick = { log += "tap" }) { Handle() }
                    }
                }
            }) {
                until("marker") { red() }
                touch(128,128)
                point(PointerEventType.Press, 136, 134)
                point(PointerEventType.Move, 184, 154)
                frames(4)
                assertEquals(PixelPoint(560.0, 532.0), preview, "interactive=$interactive, events=$log")
                assertEquals(here, position)
                assertTrue(red(176,148))
                assertFalse(red())
                version = 2
                frames(4)
                point(PointerEventType.Release, 206, 150)
                frames(6)
                assertEquals(PixelPoint(582.0, 528.0), position)
                assertTrue(red(198,144))
                touch(198,144)
                assertEquals(listOf("tap", "start1", "end2", "tap"), log)
                assertEquals(here, state.center)
            }
        }
    }

    @Test fun holdConsumesMapLongPressAndHonorsSnapAndReject() = ui {
        val state = TileMapState(here, 2.0)
        val events = mutableListOf<String>()
        val changes = mutableListOf<PixelPoint>()
        var result: PixelPoint? = null
        withScene(content = {
            TileMap(plan, state = state, style = flat, onMapLongClick = { events += "map hold" },
                onMapClick = { events += "map" }, onGestureStart = { events += "pan" }) {
                draggableMarker("p", here, "Pin", { result = it; events += "end" },
                    onDragStart = { events += "start" }, onDrag = { changes += it },
                    constrainPosition = { if (it.x > 580) null else PixelPoint(it.x, 512.0) },
                    onDragCancel = { events += "cancel" }) { Handle() }
            }
        }) {
            until("marker") { red(128,112) }
            point(PointerEventType.Press, 132, 108)
            until("long press") { events.isNotEmpty() }
            assertEquals(listOf("start"), events)
            point(PointerEventType.Move,184,136)
            point(PointerEventType.Move,218,152)
            frames(3)
            assertTrue(red(180,112))
            point(PointerEventType.Release,218,152)
            frames(10)
            val snapped = PixelPoint(564.0,512.0)
            assertEquals(listOf(snapped), changes)
            assertEquals(snapped, result)
            assertEquals(listOf("start","end"), events)
            assertEquals(here, state.center)
            assertTrue(red(128,112), "Ignoring the drop must restore the supplied position")
        }
    }

    @Test fun rapidPanBeforeHoldStillMovesCamera() = ui {
        val state = TileMapState(here, 2.0)
        val events = mutableListOf<String>()
        withScene(content = {
            TileMap(plan, state = state, style = flat, onMapLongClick = { events += "hold" },
                onMapClick = { events += "map" }, onGestureStart = { events += "pan" }) {
                draggableMarker("p", here, "Pin", { events += "end" }, anchor = middle,
                    onDragStart = { events += "start" }, onClick = { events += "click" }) { Handle() }
            }
        }) {
            until("marker") { red() }
            point(PointerEventType.Press, 128)
            for (i in 1..6) {
                frames(2)
                point(PointerEventType.Move, 128 - i * 14)
            }
            point(PointerEventType.Release,44)
            frames(30)
            assertTrue(state.center.x > 530)
            assertEquals(listOf("pan"), events)
        }
    }

    @Test fun cancelOnceOnExternalChangesOrInvalidRelease() = ui {
        for (reason in listOf("remove", "disable", "replace", "camera", "outside", "close")) {
            val state = TileMapState(here, 2.0)
            val events = mutableListOf<String>()
            var change by mutableStateOf("")
            withScene(content = {
                if (change != "close") TileMap(plan, state = state, style = flat,
                    onMapClick = { events += "map" }) {
                    if (change != "remove") {
                        val point = if (change == "replace") PixelPoint(488.0, 512.0) else here
                        draggableMarker("id", point, "Move", { events += "end" }, anchor = middle,
                            dragEnabled = change != "disable", dragStart = MarkerDragStart.AfterSlop,
                            onDragStart = { events += "start" }, onDragCancel = { events += "cancel" }) { Handle() }
                    }
                }
            }) {
                until("marker") { red() }
                point(PointerEventType.Press,128)
                point(PointerEventType.Move,184)
                frames(3)
                assertTrue(red(184), reason)
                change = reason
                if (reason == "camera") state.moveTo(PixelPoint(560.0,512.0), 2.0)
                frames(5)
                if (reason == "remove") {
                    change = ""
                    frames(5)
                }
                point(PointerEventType.Release, if (reason == "outside") 280 else 188)
                frames(5)
                assertEquals(listOf("start","cancel"), events, reason)
            }
        }
    }

    @Test fun secondFingerBeforeCaptureZoomsAndAfterCaptureCancels() = ui {
        for (after in listOf(true, false)) {
            val state = TileMapState(here, 1.0)
            val events = mutableListOf<String>()
            withScene(content = {
                TileMap(plan, state = state, style = flat, onMapClick = { events += "map" }) {
                    draggableMarker("id", here, "Move", { events += "end" }, anchor = middle,
                        dragStart = MarkerDragStart.AfterSlop, onDragStart = { events += "start" },
                        onDragCancel = { events += "cancel" }, onClick = { events += "tap" }) { Handle() }
                }
            }) {
                until("marker") { red() }
                fun finger(id: Long, x: Float, pressed: Boolean = true) =
                    ComposeScenePointer(PointerId(id), Offset(x,128f), pressed, PointerType.Touch)
                fun send(type: PointerEventType, vararg pointers: ComposeScenePointer) =
                    sendPointerEvent(type,pointers.toList())
                send(PointerEventType.Press, finger(1,128f))
                if (after) send(PointerEventType.Move, finger(1,82f))
                send(PointerEventType.Press, finger(1,if (after) 82f else 128f), finger(2,166f))
                frames(2)
                send(PointerEventType.Move, finger(1,40f),finger(2,214f))
                frames(3)
                send(PointerEventType.Release, finger(1,40f,false),finger(2,214f))
                send(PointerEventType.Release, finger(2,214f,false))
                frames(6)
                if (after) {
                    assertEquals(listOf("start","cancel"), events)
                    assertEquals(1.0, state.zoom, 0.01)
                } else {
                    assertTrue(events.isEmpty())
                    assertTrue(state.zoom > 1.1)
                }
            }
        }
    }

    @Test fun validationUsesExistingMapScopeRules() {
        fun checkMarker(id: String, label: String, anchor: Offset, twice: Boolean = false) {
            buildScene(plan.space, flat) {
                draggableMarker(id, here, label, {}, anchor)
                if (twice) marker(id, here)
            }
        }
        checkMarker("p"," ",middle)
        assertFailsWith<IllegalArgumentException> { checkMarker("","Move",middle) }
        assertFailsWith<IllegalArgumentException> { checkMarker("p","Move",middle,true) }
        assertFailsWith<IllegalArgumentException> { checkMarker("p","Move",Offset(1.5f,0f)) }
    }
}
