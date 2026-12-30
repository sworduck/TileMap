@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.spi.*
import kotlin.test.*

class TapModeTest {
    private val center = PixelPoint(512.0,512.0)
    private val source = TileSource("page", PixelSpace("plan",1024,1024,3)) { null }
    private val route = listOf(PixelPoint(300.0,512.0),PixelPoint(724.0,512.0))
    private val point = Offset(128f,128f)
    private fun ImageComposeScene.event(type: PointerEventType, at: Offset = point) =
        sendPointerEvent(type,at,type=PointerType.Touch)

    private suspend fun ImageComposeScene.release(at: Offset = point) {
        event(PointerEventType.Press,at)
        frames()
        event(PointerEventType.Release,at)
    }

    @Test fun previewAndConfirmationUseReleasePointAndLatestHandler() = ui {
        val state = TileMapState(center,1.0)
        val received = mutableListOf<Pair<String,PixelPoint>>()
        var label by mutableStateOf("first")
        withScene(content = {
            val message = label
            TileMap(source,state=state,style=flat) {
                polyline("line",route,width=4.dp) { received.add(message to it) }
            }
        }) {
            until("settled") { state.isViewportSettled }
            val before = frame { it.getColor(128,117) }
            release()
            frames(2)
            assertEquals(TileTap(center,"line"),state.pendingTap)
            assertNotEquals(before,frame { it.getColor(128,117) })
            assertTrue(received.isEmpty())
            label = "fresh"
            until("confirmed") { received.isNotEmpty() }
            assertNull(state.pendingTap)
            assertEquals(listOf("fresh" to center),received)
            assertEquals(before,frame { it.getColor(128,117) })
        }
    }

    @Test fun doubleTapCancelsPreviewOnSecondDownWithoutDispatch() = ui {
        val state = TileMapState(center,1.0)
        val calls = mutableListOf<String>()
        withScene(content = {
            TileMap(source,state=state,onMapClick={ calls.add("map") }) {
                polyline("line",route) { calls.add("line") }
            }
        }) {
            until("ready") { state.isViewportSettled }
            release()
            frames(6)
            assertEquals("line",state.pendingTap?.lineId)
            event(PointerEventType.Press)
            frames()
            assertNull(state.pendingTap)
            event(PointerEventType.Release)
            until("zoom") { state.zoom > 1.2 }
            frames(30)
            assertTrue(calls.isEmpty())
        }
    }

    @Test fun immediateLinesRetainDoubleTapOnBackground() = ui {
        val state = TileMapState(center,1.0)
        val calls = mutableListOf<String>()
        val background = Offset(64f,65f)
        withScene(content = {
            TileMap(source,state=state,behavior=TileMapBehavior(tapMode=TileTapMode.ImmediateOnLines),
                onMapClick={ calls.add("map") }) {
                polyline("line",route) { calls.add("line") }
            }
        }) {
            until("ready") { state.isViewportSettled }
            release()
            frames(2)
            assertEquals(listOf("line"),calls)
            assertNull(state.pendingTap)
            release(background)
            frames(6)
            assertEquals(TileTap(checkNotNull(state.screenToPoint(background)),null),state.pendingTap)
            release(background)
            until("zoom") { state.zoom > 1.2 }
            assertEquals(listOf("line"),calls)
            assertNull(state.pendingTap)
        }
    }

    @Test fun immediateAndPanOnlyExposeTwoDistinctTapsAndStillPan() = ui {
        for (policy in listOf(TileMapBehavior(tapMode=TileTapMode.Immediate),TileMapBehavior(zoomEnabled=false))) {
            val state = TileMapState(center,1.0)
            var clicks = 0
            withScene(content = { TileMap(source,state=state,behavior=policy,onMapClick={ clicks++ }) }) {
                until("ready") { state.isViewportSettled }
                repeat(2) {
                    release()
                    frames(5)
                    assertEquals(it+1,clicks)
                    assertNull(state.pendingTap)
                }
                event(PointerEventType.Press)
                for (x in 135..191 step 7) { event(PointerEventType.Move,Offset(x.toFloat(),128f)); frames() }
                event(PointerEventType.Release,Offset(191f,128f))
                frames(8)
                assertTrue(state.center.x < center.x - 20)
                assertEquals(2,clicks)
                assertEquals(1.0,state.zoom,1e-5)
            }
        }
    }

    @Test fun discardedTargetsNeverBecomeMapTapsAndDoNotRetainCallbacks() = ui {
        val state = TileMapState(center,1.0)
        var visible by mutableStateOf(true)
        var path by mutableStateOf(route)
        var behavior by mutableStateOf(TileMapBehavior(showTapFeedback=false))
        var sourceVersion by mutableStateOf("A")
        var clicks = 0
        withScene(content = {
            if (visible) TileMap(TileSource(sourceVersion,source.space) { null },state=state,
                behavior=behavior,style=flat,onMapClick={ clicks++ }) {
                if (path.isNotEmpty()) polyline("same",path,Color.Red) { clicks++ }
            }
        }) {
            until("ready") { state.isViewportSettled }
            for (reason in listOf("remove","move","source","camera","policy","detach")) {
                val before = frame { it.getColor(128,117) }
                release()
                frames(3)
                assertEquals("same",state.pendingTap?.lineId,reason)
                assertEquals(before,frame { it.getColor(128,117) })
                when (reason) {
                    "remove" -> path = emptyList()
                    "move" -> path = route.reversed()
                    "source" -> sourceVersion = "B"
                    "camera" -> state.moveTo(PixelPoint(524.0,512.0))
                    "policy" -> behavior = behavior.copy(tapMode=TileTapMode.Immediate)
                    "detach" -> visible = false
                }
                frames(4)
                assertNull(state.pendingTap,reason)
                path = route
                behavior = TileMapBehavior(showTapFeedback=false)
                frames(26)
                assertEquals(0,clicks,reason)
            }
        }
    }

    @Test fun longPressAndMultiTouchDoNotFireSingleTap() = ui {
        for (mode in listOf(TileTapMode.Confirmed,TileTapMode.Immediate)) {
            val state = TileMapState(center,1.0)
            var taps = 0
            var holds = 0
            withScene(content = {
                TileMap(source,state=state,behavior=TileMapBehavior(tapMode=mode),
                    onMapClick={ taps++ },onMapLongClick={ holds++ })
            }) {
                until("ready") { state.isViewportSettled }
                event(PointerEventType.Press)
                assertEquals(0, holds, "Press alone must not trigger a hold in $mode")
                // Dispatch and the platform's long-press threshold both vary. Keep the
                // pointer down until recognition, with the scene's bounded timeout.
                until("long press before release in $mode") { holds > 0 }
                assertEquals(1, holds)
                assertEquals(0, taps)
                assertNull(state.pendingTap)
                event(PointerEventType.Release)
                frames(2)
                assertEquals(1,holds)
                assertNull(state.pendingTap)
                fun finger(id: Long, x: Float, down: Boolean) =
                    ComposeScenePointer(PointerId(id),Offset(x,128f),down,PointerType.Touch)
                fun send(type: PointerEventType, vararg fingers: ComposeScenePointer) =
                    sendPointerEvent(type,fingers.toList())
                send(PointerEventType.Press, finger(1,100f,true))
                send(PointerEventType.Press, finger(1,100f,true),finger(2,156f,true))
                frames(2)
                send(PointerEventType.Move, finger(1,50f,true),finger(2,206f,true))
                frames(3)
                send(PointerEventType.Release, finger(1,50f,false),finger(2,206f,true))
                send(PointerEventType.Release, finger(2,206f,false))
                frames(30)
                assertTrue(state.zoom > 1.1)
                assertNull(state.pendingTap)
                assertEquals(1, holds, "Pinch must not trigger a second hold in $mode")
                assertEquals(0,taps)
            }
        }
    }

    @Test fun stationaryTwoFingersAndUnclaimedDragsCannotBecomeClicks() = ui {
        val policies = listOf(
            TileMapBehavior(panEnabled=false,zoomEnabled=false),
            TileMapBehavior(tapMode=TileTapMode.Immediate),
            TileMapBehavior()
        )
        for (policy in policies) {
            val state = TileMapState(center,1.0)
            var taps = 0
            withScene(content = {
                TileMap(source,state=state,behavior=policy,onMapClick={ taps++ })
            }) {
                until("ready") { state.isViewportSettled }
                fun finger(id: Long, down: Boolean) = ComposeScenePointer(PointerId(id),
                    Offset(80f + 30f*id,128f),down,PointerType.Touch)
                sendPointerEvent(PointerEventType.Press,listOf(finger(1,true)))
                sendPointerEvent(PointerEventType.Press,listOf(finger(1,true),finger(2,true)))
                frames(2)
                sendPointerEvent(PointerEventType.Release,listOf(finger(1,false),finger(2,true)))
                sendPointerEvent(PointerEventType.Release,listOf(finger(2,false)))
                frames(30)
                assertEquals(0,taps,"Two fingers $policy")
                event(PointerEventType.Press)
                event(PointerEventType.Move, Offset(180f,128f))
                event(PointerEventType.Release, Offset(180f,128f))
                frames(30)
                assertEquals(0,taps,"Drag $policy")
            }
        }
    }

    @OptIn(ExperimentalLineRendering::class)
    @Test fun feedbackAloneDoesNotRedrawTheBatchedLines() = ui {
        val state = TileMapState(center,1.0)
        var draws = 0
        val factory = { LineBatchRenderer { _,_,_,_,_ -> draws++ } }
        var clicks = 0
        withScene(content = {
            TileMap(source,state=state,style=flat) {
                useLineRenderer(factory)
                polyline("road",route) { clicks++ }
            }
        }) {
            until("ready") { state.isViewportSettled && draws > 0 }
            frames(4)
            val initial = draws
            release()
            frames(3)
            assertEquals("road", state.pendingTap?.lineId)
            assertEquals(initial,draws)
            until("confirmed") { clicks == 1 }
            frames(2)
            assertEquals(initial,draws)
            state.moveTo(PixelPoint(540.0,512.0))
            until("move redraws lines") { draws > initial }
        }
    }
}
