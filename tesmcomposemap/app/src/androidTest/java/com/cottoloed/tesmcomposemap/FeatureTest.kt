package com.cottoloed.tesmcomposemap

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.tilemap.*
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class FeatureTest {
    @get:Rule val ui = createComposeRule()
    private val center = GeoPoint(0.0,0.0)
    private val image = InstrumentationRegistry.getInstrumentation().targetContext.assets
        .open("city/0/0/0.png").use { it.readBytes() }
    private val source = xyzTileSource("local", 0..9) { image }

    @Test fun matchingPositionsOfferAChoiceAndFilteredListReplacesGroup() {
        var selected by mutableStateOf("")
        var items by mutableStateOf((1..200).toList())
        ui.setContent {
            val state = rememberTileMapState(center, 4.0)
            val groups = rememberMarkerClusters(state, items, { it.toString() }, { center },
                contentDescription = { "Place $it" }, onItemClick = { selected = "Place $it" })
            TileMap(source,state = state) {
                clusteredMarkers(groups, clusterDescription = { "Group ${it.items.size}" })
            }
        }
        ui.waitUntil(12_000) { ui.onAllNodesWithContentDescription("Group 200").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Group 200").performTouchInput { click() }
        ui.waitUntil(8_000) { ui.onAllNodesWithText("Place 1").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Place 1").performClick()
        ui.runOnIdle { assertEquals("Place 1", selected); items = listOf(10) }
        ui.waitUntil(8_000) { ui.onAllNodesWithContentDescription("Place 10").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Group 200").assertDoesNotExist()
    }

    @Test fun loadingAndRetryReplaceAFullScreenFailure() {
        val gate = CompletableDeferred<Unit>()
        val attempts = AtomicInteger()
        var fail = true
        val gated = xyzTileSource("loading",0..6) {
            attempts.incrementAndGet()
            gate.await()
            if (fail) throw java.io.IOException("fixture")
            image
        }
        lateinit var camera: TileMapState<GeoPoint>
        ui.setContent {
            camera = rememberTileMapState(center,4.0)
            Box(Modifier.size(225.dp)) {
                TileMap(gated, state = camera, placeholders = TilePlaceholders(ColorPainter(Color.Red)))
                TileMapControls(camera, zoom = {})
            }
        }
        ui.waitUntil(12_000) { attempts.get() > 0 && camera.loadState.pending > 0 }
        gate.complete(Unit)
        ui.waitUntil(12_000) { camera.loadState.phase == TileLoadPhase.Incomplete }
        ui.runOnIdle {
            assertEquals(camera.loadState.visible, camera.loadState.failed)
            fail = false
            camera.reloadTiles()
        }
        ui.waitUntil(12_000) { camera.loadState.phase == TileLoadPhase.Complete }
        ui.runOnIdle { assertNull(camera.tileError); assertEquals(0,camera.loadState.failed) }
    }

    @Test fun oneFingerScrollsListAndTwoFingersZoomMap() {
        lateinit var camera: TileMapState<GeoPoint>
        lateinit var list: LazyListState
        ui.setContent {
            camera = rememberTileMapState(center,4.0)
            list = rememberLazyListState()
            LazyColumn(state = list) {
                item { TileMap(source,Modifier.fillMaxWidth().height(280.dp).testTag("card"),state = camera,
                    gestureMode = TileGestureMode.TwoFinger) }
                item { Spacer(Modifier.height(1400.dp)) }
            }
        }
        ui.waitUntil(10_000) { camera.isReady }
        ui.onNodeWithTag("card").performTouchInput {
            down(0,centerLeft + Offset(width * .4f,0f))
            down(1,centerRight - Offset(width * .4f,0f))
            for (i in 1..10) {
                updatePointerTo(0,centerLeft + Offset(width * (.4f-i*.02f),0f))
                updatePointerTo(1,centerRight - Offset(width * (.4f-i*.02f),0f))
                move(24)
            }
            up(0)
            up(1)
        }
        ui.waitUntil(10_000) { camera.zoom > 4.4 }
        ui.runOnIdle { assertEquals(0,list.firstVisibleItemScrollOffset) }
        ui.onNodeWithTag("card").performTouchInput { swipeUp() }
        ui.waitUntil(8_000) { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 }
    }

    @Test fun activateThenSelectRouteAndUseZoomControls() {
        lateinit var camera: TileMapState<GeoPoint>
        val clicks = AtomicInteger()
        val background = AtomicInteger()
        ui.setContent {
            camera = rememberTileMapState(center,4.0)
            val mode = rememberMapActivation()
            Box(Modifier.fillMaxSize()) {
                TileMap(source,Modifier.testTag("route"),state = camera,gestureMode = mode,
                    onMapClick = { background.incrementAndGet() }) {
                    polyline("route",listOf(GeoPoint(0.0,-30.0),GeoPoint(0.0,30.0))) { clicks.incrementAndGet() }
                }
                TileMapControls(camera, scale = { MapScaleBar(camera) })
            }
        }
        ui.waitUntil(10_000) { camera.isReady }
        ui.onNodeWithContentDescription("Activate map").performClick()
        ui.runOnIdle { assertEquals(0,clicks.get()) }
        ui.onNodeWithTag("route").performTouchInput { click() }
        ui.waitUntil(8_000) { clicks.get() == 1 }
        ui.onNodeWithContentDescription("Zoom in").performClick()
        ui.waitUntil(8_000) { camera.zoom > 4.4 }
        ui.runOnIdle { assertEquals(0,background.get()); assertEquals(1,clicks.get()) }
    }
}
