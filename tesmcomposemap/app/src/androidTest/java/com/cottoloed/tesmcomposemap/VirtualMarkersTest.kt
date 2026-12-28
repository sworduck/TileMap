package com.cottoloed.tesmcomposemap

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.tilemap.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class VirtualMarkersTest {
    @get:Rule val ui = createComposeRule()

    @Test fun tenThousandPinsReactivateWithLatestClickAndDescription() {
        val png = InstrumentationRegistry.getInstrumentation().targetContext.assets
            .open("city/0/0/0.png").use { it.readBytes() }
        val source = TileSource("floor", PixelSpace("plan",65536,65536,9)) { png }
        fun location(id: Int) = PixelPoint(768.0+(id%100)*640,768.0+(id/100)*640)
        val ids = (0 until 10000).toList()
        var target by mutableIntStateOf(5050)
        var version by mutableIntStateOf(0)
        val live = mutableSetOf<Int>()
        val clicked = mutableListOf<String>()
        ui.setContent {
            val state = rememberTileMapState(location(5050),8.0)
            val current = version
            val destination = target
            LaunchedEffect(state.isReady,destination) {
                if (state.isReady) state.moveTo(location(destination))
            }
            TileMap(source,state = state) {
                markers(ids, Int::toString, ::location, Offset(.5f,.5f),
                    contentDescription = { "$it-$current" },
                    onClick = { clicked.add("$it-$current") }) { i ->
                    DisposableEffect(i) {
                        check(live.add(i))
                        onDispose { live.remove(i) }
                    }
                    ThemedMapMarker()
                }
            }
        }
        fun choose(label: String) {
            ui.waitUntil(15_000) {
                ui.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithContentDescription(label).assertIsDisplayed().performTouchInput { click() }
        }
        choose("5050-0")
        ui.runOnIdle { assertTrue(live.size in 1..128); target = 3030 }
        choose("3030-0")
        ui.runOnIdle {
            assertFalse(5050 in live)
            assertTrue(live.size in 1..128)
            version = 1
        }
        ui.onNodeWithContentDescription("3030-1").assertIsDisplayed()
        ui.runOnIdle { target = 5050 }
        choose("5050-1")
        ui.runOnIdle {
            assertFalse(3030 in live)
            assertEquals(listOf("5050-0","3030-0","5050-1"),clicked)
        }
    }
}
