@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.internal.scene.buildScene
import kotlin.test.*

private val floor = TileSource("floor", PixelSpace("plan",2048,2048,4)) { null }
private val start = PixelPoint(1024.0, 1024.0)
private val quick = TileMapBehavior(idleMillis = 30)
private fun ImageComposeScene.redAt(x: Int, y: Int) = frame { it.getColor(x, y) == Color.Red.toArgb() }

class LocationPickerTest {
    @Test fun defaultButtonsAreExplicitAndReticleDoesNotStealPanOrClicks() = ui {
        val state = TileMapState(start,3.0)
        val confirmed = mutableListOf<PixelPoint>()
        var canceled = 0
        var taps = 0
        var navigations = 0
        withScene(content = {
            TileMap(floor, state = state, behavior = quick, style = flat,
                onGestureStart = { navigations++ }, onMapClick = { taps++ }) {
                locationPicker(confirmLabel = "Y", cancelLabel = "N", onCancel = { canceled++ }) {
                    confirmed += it
                }
            }
        }) {
            until("settled") { state.isViewportSettled }
            frames(3)
            assertTrue(confirmed.isEmpty())
            touch(128,128)
            assertEquals(1, taps)
            sendPointerEvent(PointerEventType.Press, Offset(128f,128f), type = PointerType.Touch)
            repeat(6) {
                frames(2)
                sendPointerEvent(PointerEventType.Move, Offset(116f - it * 12f,128f), type = PointerType.Touch)
            }
            sendPointerEvent(PointerEventType.Release, Offset(56f,128f), type = PointerType.Touch)
            until("panned") { state.isViewportSettled && state.center.x > 1040 }
            frames(4)
            assertEquals(1,navigations)
            assertTrue(confirmed.isEmpty())
            touch(100,196)
            assertEquals(1,canceled)
            assertTrue(confirmed.isEmpty())
            touch(156,196)
            assertEquals(listOf(state.center), confirmed)
            assertEquals(1,taps)
        }
    }

    @Test fun anchorAndSelectionUseSamePaddedFrameInRtlAndAfterPanelChange() = ui {
        val state = TileMapState(start,3.0)
        var selected: PixelPoint? = null
        var bottom by mutableIntStateOf(64)
        var rtl by mutableStateOf(true)
        var target by mutableStateOf(Offset(.25f,.5f))
        lateinit var picker: LocationPickerState<PixelPoint>
        withScene(content = {
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                TileMap(floor, state = state, style = flat, behavior = quick,
                    contentPadding = PaddingValues(start = 48.dp, top = 16.dp, end = 16.dp, bottom = bottom.dp)) {
                    locationPicker(target = target, anchor = Offset(.5f,1f),
                        reticle = { Box(Modifier.size(20.dp,28.dp).background(Color.Red)) },
                        controls = { SideEffect { picker = it } }
                    ) { selected = it }
                }
            }
        }) {
            until("RTL placement") { state.isViewportSettled && redAt(64,103) }
            assertFalse(redAt(64,105))
            assertTrue(picker.confirm())
            assertEquals(state.screenToPoint(Offset(64f,104f)), selected)
            bottom = 16
            rtl = false
            until("LTR placement") { state.isViewportSettled && redAt(96,127) && picker.canConfirm }
            assertTrue(picker.confirm())
            assertEquals(state.screenToPoint(Offset(96f,128f)),selected)
            target = Offset(.5f,.5f)
            until("center") { redAt(144,127) }
            assertEquals(state.center,picker.position)
            assertEquals(state.screenToPoint(Offset(144f,128f)),picker.position)
        }
    }

    @Test fun idlePreviewValidationAndDisposalKeepLatestCallbacks() = ui {
        val state = TileMapState(start,3.0)
        var enabled by mutableStateOf(true)
        var allowed by mutableStateOf(false)
        var visible by mutableStateOf(true)
        var version by mutableIntStateOf(1)
        var requireIdle by mutableStateOf(true)
        val idle = mutableListOf<Pair<Int,PixelPoint?>>()
        val results = mutableListOf<Pair<Int,PixelPoint>>()
        lateinit var picker: LocationPickerState<PixelPoint>
        withScene(content = {
            val v = version
            TileMap(floor, state = state, style = flat, behavior = TileMapBehavior(idleMillis = 160)) {
                if (visible) locationPicker(
                    enabled = enabled, isAllowed = { allowed }, requireSettled = requireIdle,
                    onPositionIdle = { idle += v to it },
                    controls = { SideEffect { picker = it } }
                ) { results += v to it }
            }
        }) {
            until("initial preview") { idle.isNotEmpty() }
            assertEquals(1,idle.size)
            assertEquals(start,idle.single().second)
            assertFalse(picker.isValid)
            assertFalse(picker.confirm())
            val first = picker
            enabled = false
            version = 2
            allowed = true
            frames(4)
            assertTrue(picker.isValid)
            assertFalse(picker.canConfirm)
            assertFalse(picker.confirm())
            enabled = true
            frames(5)
            assertEquals(1,idle.size)
            assertSame(first,picker)
            state.moveTo(PixelPoint(1040.0,990.0), 3.0)
            assertFalse(picker.isSettled)
            assertFalse(picker.confirm())
            state.moveTo(PixelPoint(1200.0,990.0), 3.0)
            until("new position") { idle.size == 2 }
            assertEquals(2 to state.center, idle.last())
            assertTrue(first.confirm())
            assertEquals(listOf(2 to state.center), results)
            requireIdle = false
            frames(3)
            state.moveTo(start)
            assertFalse(picker.isSettled)
            assertTrue(picker.confirm())
            assertEquals(2 to start,results.last())
            visible = false
            frames(20)
            assertFalse(first.confirm())
            assertNull(first.position)
            assertEquals(2,idle.size)
            assertEquals(2,results.size)
        }
    }

    @Test fun blankMarginsAndFullyCoveredMapCannotConfirm() = ui {
        val small = TileSource("sheet", PixelSpace("sheet",128,128,1)) { null }
        val state = TileMapState(PixelPoint(64.0,64.0),0.0)
        var target by mutableStateOf(Offset(.05f,.5f))
        var covered by mutableStateOf(false)
        val idle = mutableListOf<PixelPoint?>()
        val results = mutableListOf<PixelPoint>()
        lateinit var picker: LocationPickerState<PixelPoint>
        withScene(content = {
            TileMap(small, state = state, style = flat, behavior = quick,
                contentPadding = PaddingValues(bottom = if (covered) 300.dp else 0.dp)) {
                locationPicker(target = target, onPositionIdle = { idle += it },
                    controls = { SideEffect { picker = it } }
                ) { results += it }
            }
        }) {
            until("blank margin") { idle.isNotEmpty() }
            assertNull(idle.single())
            assertNull(picker.position)
            assertFalse(picker.confirm())
            target = Offset(.5f,.5f)
            until("on image") { picker.canConfirm }
            assertTrue(picker.confirm())
            assertEquals(listOf(PixelPoint(64.0,64.0)), results)
            covered = true
            frames(6)
            assertNull(picker.position)
            assertFalse(picker.confirm())
            covered = false
            until("restored") { picker.canConfirm }
            assertEquals(1,results.size)
        }
    }

    @Test fun minimalPickerNeedsNoExplicitCameraOrExtraOverlay() = ui {
        var accepted: PixelPoint? = null
        var ready by mutableStateOf(false)
        withScene(content = {
            TileMap(floor, behavior = quick, style = flat, onViewportIdle = { ready = true }) {
                locationPicker { accepted = it }
            }
        }) {
            until("ready") { ready }
            frames(3)
            touch(128,196)
            assertEquals(start, accepted)
        }
    }

    @Test fun inactiveMapRequiresActivationAndZoomKeepsTargetFixed() = ui {
        val mode = TileGestureMode.TapToActivate()
        val state = TileMapState(start, 3.0)
        val accepted = mutableListOf<PixelPoint>()
        withScene(content = {
            TileMap(floor, state = state, style = flat, behavior = quick, gestureMode = mode) {
                locationPicker(confirmLabel = "Select") { accepted += it }
            }
        }) {
            until("initial") { state.isViewportSettled }
            frames(4)
            touch(128,196)
            assertTrue(mode.active)
            assertTrue(accepted.isEmpty())
            state.moveTo(PixelPoint(1152.0, 980.0), 2.25)
            until("changed zoom") { state.isViewportSettled }
            frames(3)
            frame("location-picker") { bitmap ->
                // The crosshair has a clear center with a colored ring around it.
                assertEquals(WHITE, bitmap.getColor(128,128))
                assertNotEquals(WHITE, bitmap.getColor(137,128))
                // The confirm action must still have a visible surface on a white plan.
                assertNotEquals(WHITE, bitmap.getColor(128,180))
            }
            touch(128,196)
            assertEquals(listOf(state.center),accepted)
        }
    }

    @Test fun closedPickerCannotSubmitEvenAfterReopening() = ui {
        val state = TileMapState(start,3.0)
        var show by mutableStateOf(true)
        lateinit var current: LocationPickerState<PixelPoint>
        var submitted = 0
        withScene(content = {
            TileMap(floor, state = state, style = flat, behavior = quick) {
                if (show) locationPicker(controls = { SideEffect { current = it } }) { submitted++ }
            }
        }) {
            until("settled") { state.isViewportSettled }
            frames(4)
            val stale = current
            show = false
            frames(3)
            show = true
            frames(4)
            assertNotSame(stale,current)
            assertFalse(stale.confirm())
            assertTrue(current.confirm())
            assertEquals(1,submitted)
        }
    }

    @Test fun badFractionsAndDuplicatePickerFailDuringDeclaration() {
        fun declare(target: Offset, anchor: Offset, twice: Boolean = false) {
            buildScene(floor.space, flat) {
                locationPicker(target = target, anchor = anchor) {}
                if (twice) locationPicker {}
            }
        }
        assertFailsWith<IllegalArgumentException> { declare(Offset(-.1f,.5f), Offset.Zero) }
        assertFailsWith<IllegalArgumentException> { declare(Offset.Zero, Offset(0f,1.1f)) }
        assertFailsWith<IllegalArgumentException> { declare(Offset.Zero, Offset.Zero, true) }
    }
}
