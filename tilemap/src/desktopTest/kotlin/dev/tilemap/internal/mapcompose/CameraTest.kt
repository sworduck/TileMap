@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.*
import dev.tilemap.*
import kotlinx.coroutines.*
import kotlin.test.*

private val mid = PixelPoint(512.0, 512.0)
private val floor = TileSource("floor", PixelSpace("sheet", 1024, 1024, 3)) { null }
private val edge = MapBounds(PixelPoint(460.8, 890.88), PixelPoint(563.2, 1013.76))

class CameraTest {
    @Test fun privateCameraKeepsPositionInCompositionOnly() = ui {
        val registry = SaveableStateRegistry(null) { true }
        val privatePoint = PixelPoint(650.0, 524.0)
        var save by mutableStateOf(false)
        var shown by mutableStateOf(true)
        var initial by mutableStateOf(mid)
        lateinit var camera: TileMapState<PixelPoint>
        withScene(256, content = {
            if (shown) {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    val current = rememberTileMapState(initial, 2.0, saveCamera = save)
                    camera = current
                    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                        TileMap(floor, state = current, behavior = TileMapBehavior(idleMillis = 0))
                    }
                }
            }
        }) {
            until("open") { camera.isViewportSettled }
            val first = camera
            camera.moveTo(privatePoint)
            initial = PixelPoint(500.0, 500.0)
            frames(4)
            assertSame(first, camera)
            assertEquals(privatePoint.x, camera.center.x, 1.0)
            assertTrue(registry.performSave().isEmpty())
            shown = false
            frames(3)
            shown = true
            until("recreated") { camera !== first && camera.isViewportSettled }
            assertEquals(initial.x, camera.center.x, 1.0)
            save = true
            until("save enabled") { camera.isViewportSettled && registry.performSave().isNotEmpty() }
            val public = camera
            save = false
            until("private again") { camera !== public && camera.isViewportSettled }
            assertTrue(registry.performSave().isEmpty())
        }
    }

    @Test fun privateOverviewsDoNotRegisterWithSavedState() = ui {
        val registry = SaveableStateRegistry(null) { true }
        withScene(256, content = {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                rememberTileMapState(saveCamera = false)
                rememberTileMapState(floor, saveCamera = false)
            }
        }) {
            frames(3)
            assertTrue(registry.performSave().isEmpty())
        }
    }

    @Test fun cancelReplaceStopGestureAndDispose() = ui {
        val state = TileMapState(mid, 2.0)
        val events = mutableListOf<PixelPoint>()
        var visible by mutableStateOf(true)
        assertFailsWith<IllegalStateException> { state.zoomIn() }
        state.stop()
        withScene(512, content = {
            if (visible) TileMap(floor, state = state, behavior = TileMapBehavior(idleMillis = 0),
                onViewportIdle = { events.add(it.center) })
        }) {
            until("first idle") { events.size == 1 }
            for (mode in listOf("caller", "stop", "replace", "touch", "leave")) {
                state.moveTo(mid)
                until("reset") { state.isViewportSettled }
                events.clear()
                val move = launch { state.animateTo(PixelPoint(720.0, 512.0)) }
                until("motion") { state.center.x > 516 }
                assertFalse(state.isViewportSettled)
                assertTrue(events.isEmpty())
                assertFailsWith<IllegalArgumentException> { state.moveTo(mid, Double.NaN) }
                assertFailsWith<IllegalArgumentException> { state.fitBounds(MapBounds(mid, PixelPoint(10.0, 512.0))) }
                assertFailsWith<IllegalArgumentException> { state.fitBounds(edge, 256.dp) }
                assertTrue(move.isActive)
                when (mode) {
                    "caller" -> move.cancelAndJoin()
                    "stop" -> { state.stop(); state.stop() }
                    "replace" -> state.moveTo(PixelPoint(384.0, 512.0))
                    "touch" -> {
                        sendPointerEvent(PointerEventType.Press, Offset(220f, 220f), type = PointerType.Touch)
                        frames(2)
                        sendPointerEvent(PointerEventType.Release, Offset(220f, 220f), type = PointerType.Touch)
                    }
                    "leave" -> { visible = false; until("closed") { !state.isReady } }
                }
                until("cancelled by $mode") { move.isCompleted }
                assertTrue(move.isCancelled, mode)
                val point = state.center
                if (mode == "replace") assertEquals(384.0, point.x, 0.01)
                frames(50)
                assertEquals(point, state.center, mode)
                assertEquals(if (visible) listOf(point) else emptyList(), events, mode)
            }
            state.stop()
        }
    }

    @Test fun paddedFitAcrossEdgesResizeAndSave() = ui {
        var shown by mutableStateOf(true)
        var padding by mutableStateOf<PaddingValues>(PaddingValues(bottom = 192.dp))
        var size by mutableIntStateOf(512)
        var rtl by mutableStateOf(false)
        lateinit var state: TileMapState<PixelPoint>
        withScene(512, content = {
            val holder = rememberSaveableStateHolder()
            if (shown) holder.SaveableStateProvider("screen") {
                state = rememberTileMapState(mid, 2.0)
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    TileMap(floor, Modifier.requiredSize(size.dp), state, contentPadding = padding,
                        behavior = TileMapBehavior(idleMillis = 0))
                }
            }
        }) {
            until("padded layout") { state.isViewportSettled }
            assertEquals(Offset(256f, 160f), state.pointToScreen(mid))
            assertEquals(mid, state.screenToPoint(Offset(256f, 160f)))
            assertNull(state.screenToPoint(Offset(-1f, 50f)))
            suspend fun fit(box: MapBounds<PixelPoint>, l: Int, t: Int, r: Int, b: Int) {
                frames(3)
                val job = launch { state.fitBounds(box, 16.dp) }
                until("fit") { job.isCompleted && state.isViewportSettled }
                assertFalse(job.isCancelled)
                for (x in listOf(box.topLeft.x, box.bottomRight.x)) {
                    for (y in listOf(box.topLeft.y, box.bottomRight.y)) {
                        val p = assertNotNull(state.pointToScreen(PixelPoint(x, y)))
                        assertTrue(p.x in l-1f..r+1f && p.y in t-1f..b+1f, p.toString())
                    }
                }
            }
            fit(edge, 16, 16, 496, 304)
            sendPointerEvent(PointerEventType.Press, Offset(256f, 140f), type = PointerType.Touch)
            for (y in 160..240 step 20) {
                sendPointerEvent(PointerEventType.Move, Offset(256f, y.toFloat()), type = PointerType.Touch)
                frames(2)
            }
            frames(12)
            sendPointerEvent(PointerEventType.Release, Offset(256f, 240f), type = PointerType.Touch)
            frames(4)
            assertTrue(state.pointToScreen(edge.bottomRight)!!.y > 304)
            fit(edge, 16, 16, 496, 304)
            val old = state
            shown = false
            until("navigate away") { !old.isReady }
            shown = true
            until("restore") { old !== state && state.isViewportSettled }
            assertTrue(state.pointToScreen(edge.bottomRight)!!.y <= 305)
            size = 480
            frames(6)
            assertTrue(state.pointToScreen(edge.bottomRight)!!.y <= 273)
            size = 512
            padding = PaddingValues(top = 192.dp)
            fit(MapBounds(PixelPoint(460.8, 10.24), PixelPoint(563.2, 133.12)), 16, 208, 496, 496)
            padding = PaddingValues(start = 192.dp)
            rtl = true
            fit(MapBounds(PixelPoint(890.88, 460.8), PixelPoint(1013.76, 563.2)), 16, 16, 304, 496)
            rtl = false
            fit(MapBounds(PixelPoint(10.24, 460.8), PixelPoint(133.12, 563.2)), 208, 16, 496, 496)
        }
    }

    @Test fun pauseAndResumeGridAndPanels() = ui {
        var width by mutableIntStateOf(512)
        var height by mutableIntStateOf(512)
        var bottom by mutableIntStateOf(0)
        var source by mutableStateOf(floor)
        val state = TileMapState(mid, 1.75)
        val events = mutableListOf<MapViewport<PixelPoint>>()
        withScene(512, content = {
            TileMap(source, Modifier.requiredSize(width.dp, height.dp), state,
                PaddingValues(bottom = bottom.dp), behavior = TileMapBehavior(idleMillis = 40),
                onViewportIdle = { events.add(it) })
        }) {
            until("ready") { state.isViewportSettled }
            state.moveTo(PixelPoint(455.0, 465.0))
            until("stable") { state.isViewportSettled }
            val saved = state.center
            for ((w,h) in listOf(0 to 0, 0 to 512, 512 to 0, 512 to 512)) {
                events.clear()
                width = w
                height = h
                if (w == h && w != 0) bottom = 512
                until("paused") { !state.isReady }
                assertNull(state.viewport)
                assertNull(state.visibleBounds)
                assertNull(state.pointToScreen(mid))
                assertFalse(state.isViewportSettled)
                frames(10)
                assertTrue(events.isEmpty())
                width = 512
                height = 512
                bottom = 0
                until("resumed") { events.size == 1 }
                assertEquals(saved.x, state.center.x, 0.01)
                assertEquals(saved.y, state.center.y, 0.01)
            }
            val before = state.pointToScreen(mid)
            bottom = 128
            frames(6)
            assertEquals(before, state.pointToScreen(mid))
            val target = state.center
            source = TileSource("next", PixelSpace("sheet", 1024, 1024, 4)) { null }
            until("new grid") { state.zoom > 2 && state.isViewportSettled }
            assertEquals(2.75, state.zoom, 1e-6)
            assertEquals(target.x, state.center.x, 0.01)
            assertEquals(target.y, state.center.y, 0.01)
        }
    }

    @Test fun idleUsesLatestCallbackAndZoomWithoutDuplicates() = ui {
        val state = TileMapState(mid, 1.25)
        val events = mutableListOf<String>()
        var name by mutableStateOf("old")
        var timeout by mutableLongStateOf(5000)
        withScene(512, content = {
            val label = name
            TileMap(floor, state = state, behavior = TileMapBehavior(idleMillis = timeout, zoomStep = 0.5),
                onViewportIdle = { events.add(label) })
        }) {
            until("ready") { state.isReady }
            name = "current"
            timeout = 20
            until("new timer") { events.size == 1 }
            state.reloadTiles()
            state.moveTo(mid)
            name = "zoom"
            frames(8)
            assertEquals(listOf("current"), events)
            val job = launch { state.zoomIn() }
            until("zoomed") { job.isCompleted && state.isViewportSettled }
            assertEquals(1.75, state.zoom, 1e-5)
            assertEquals(listOf("current", "zoom"), events)
        }
    }

    @Test fun staticAndActiveTapAndBlankArea() = ui {
        val state = TileMapState(mid, 0.0)
        val taps = mutableListOf<PixelPoint>()
        var live by mutableStateOf(true)
        withScene(512, content = {
            TileMap(floor, state = state, behavior = TileMapBehavior(panEnabled = live, zoomEnabled = live),
                onMapClick = { taps.add(it) })
        }) {
            until("ready") { state.isReady }
            for (enabled in listOf(true, false, true)) {
                live = enabled
                frames(4)
                taps.clear()
                for (position in listOf(Offset(10f, 10f), Offset(256f, 256f))) {
                    sendPointerEvent(PointerEventType.Press, position, type = PointerType.Touch)
                    frames(2)
                    sendPointerEvent(PointerEventType.Release, position, type = PointerType.Touch)
                    frames(28)
                }
                assertEquals(listOf(mid), taps)
            }
        }
    }

    @Test fun resizeDuringMotionAndStaticInput() = ui {
        var side by mutableIntStateOf(512)
        val state = TileMapState(mid, 2.0)
        var taps = 0
        withScene(512, content = {
            TileMap(floor, Modifier.requiredSize(side.dp), state,
                behavior = TileMapBehavior(panEnabled = false, zoomEnabled = false, idleMillis = 0),
                onMapClick = { taps++ })
        }) {
            until("ready") { state.isReady }
            val first = launch { state.animateTo(PixelPoint(720.0, 512.0)) }
            until("moving") { state.center.x > 515 }
            side = 448
            until("interrupted") { first.isCancelled && state.isViewportSettled }
            val last = state.center
            frames(40)
            assertEquals(last, state.center)
            val next = launch { state.animateTo(mid, 1.5) }
            until("zooming") { state.zoom < 2 }
            sendPointerEvent(PointerEventType.Press, Offset(240f, 240f), type = PointerType.Touch)
            frames(2)
            sendPointerEvent(PointerEventType.Release, Offset(240f, 240f), type = PointerType.Touch)
            until("static tap and command") { taps == 1 && next.isCompleted }
            assertFalse(next.isCancelled)
            assertEquals(1.5, state.zoom, 1e-5)
            assertEquals(mid.x, state.center.x, 0.01)
        }
    }

    @Test fun worldFitAndRestoreWithDifferentTileSize() = ui {
        var tile by mutableIntStateOf(256)
        val state = TileMapState(GeoPoint(0.0, 0.0), 4.5)
        withScene(512, content = {
            val source = remember(tile) { TileSource("world", WebMercatorSpace(0..6, tile)) { null } }
            TileMap(source, state = state, behavior = TileMapBehavior(idleMillis = 0))
        }) {
            until("ready") { state.isViewportSettled }
            val bounds = state.visibleBounds
            tile = 512
            until("new tile size") { state.zoom < 4 && state.isViewportSettled }
            assertEquals(3.5, state.zoom, 1e-6)
            assertEquals(bounds, state.visibleBounds)
            val world = MapBounds(GeoPoint(90.0, -180.0), GeoPoint(-90.0, 180.0))
            val fit = launch { state.fitBounds(world, 16.dp) }
            until("widest view") { fit.isCompleted && state.isViewportSettled }
            assertEquals(0.0, state.zoom, 1e-5)
            val point = GeoPoint(45.0, 12.0)
            val focus = launch { state.fitBounds(MapBounds(point, point)) }
            until("point fit") { focus.isCompleted && state.isViewportSettled }
            assertEquals(6.0, state.zoom, 1e-5)
            val pixel = assertNotNull(state.pointToScreen(point))
            assertEquals(256f, pixel.x, 1f)
            assertEquals(256f, pixel.y, 1f)
        }
    }

    @Test fun disabledZoomBlocksDoubleTapAndWheelButAllowsCommands() = ui {
        val state = TileMapState(mid, 1.25)
        var behavior by mutableStateOf(TileMapBehavior(zoomEnabled = false))
        withScene(512, content = {
            TileMap(floor, state = state, behavior = behavior)
        }) {
            until("ready") { state.isReady }
            val center = Offset(256f, 256f)
            repeat(2) {
                sendPointerEvent(PointerEventType.Press, center, type = PointerType.Touch)
                frames(2)
                sendPointerEvent(PointerEventType.Release, center, type = PointerType.Touch)
                frames(5)
            }
            frames(32)
            assertEquals(1.25, state.zoom, 1e-6)
            behavior = TileMapBehavior(wheelZoomEnabled = false)
            frames(3)
            sendPointerEvent(PointerEventType.Scroll, center, scrollDelta = Offset(0f, -1f))
            frames(24)
            assertEquals(1.25, state.zoom, 1e-6)
            behavior = TileMapBehavior(panEnabled = false, zoomEnabled = false)
            frames(3)
            val task = launch { state.zoomOut() }
            until("command while static") { task.isCompleted }
            assertEquals(0.25, state.zoom, 1e-6)
        }
    }
}
