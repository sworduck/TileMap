@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlin.test.*

private val sheet = TileSource("paper", PixelSpace("page", 256, 256, 1)) { null }
private val middle = PixelPoint(128.0, 128.0)
private val centered = Offset(.5f, .5f)

internal suspend fun ImageComposeScene.touch(x: Int, y: Int) {
    val point = Offset(x.toFloat(), y.toFloat())
    sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
    frames(2)
    sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
    frames(28)
}

class MarkerUiTest {
    @Test fun filterPartiallyMountedSceneAndDispose() = ui {
        val metrics = dev.tilemap.internal.MapMetrics()
        val live = mutableSetOf<Int>()
        val all = (1..800).toList()
        var items by mutableStateOf(all)
        var shown by mutableStateOf(true)
        withScene(content = {
            if (shown) CompositionLocalProvider(dev.tilemap.internal.LocalMapMetrics provides metrics) {
              TileMap(sheet, style = flat) {
                markers(items, { "id-$it" }, { middle }) { id ->
                    DisposableEffect(id) {
                        check(live.add(id))
                        onDispose { live.remove(id) }
                    }
                    Box(Modifier.size(4.dp).background(Color.Red))
                }
              }
            }
        }) {
            until("first batch") { live.isNotEmpty() }
            assertTrue(live.size < all.size)
            items = listOf(1, 799, 800)
            until("filtered scene") { live == items.toSet() }
            frames(6)
            assertEquals(items.toSet(), live)
            items = all
            until("more markers") { live.size > 3 }
            shown = false
            frames(6)
            assertTrue(live.isEmpty())
            assertEquals(0, metrics.queued)
            assertEquals(0, metrics.sessions)
            assertEquals(0, metrics.writers)
            assertTrue(metrics.discarded > 0)
        }
    }

    @Test fun overlapLatestModelAndStableSlotAcrossModes() = ui {
        data class Pin(val id: String, val name: String, val z: Float)
        var items by mutableStateOf(listOf(Pin("a", "bottom", 0f), Pin("b", "top", 1f)))
        var gestures by mutableStateOf(true)
        val log = mutableListOf<String>()
        val entries = mutableListOf<String>()
        withScene(content = {
            TileMap(sheet, style = flat, behavior = TileMapBehavior(panEnabled = gestures, zoomEnabled = gestures),
                onMapClick = { log.add("map") }) {
                markers(items, { it.id }, { middle }, centered, { it.z }, { it.name }, { log.add(it.name) }) {
                    remember { entries.add(it.id) }
                    Box(Modifier.size(44.dp).background(if (it.id == "b") Color.Blue else Color.Red))
                }
            }
        }) {
            until("top icon") { frame { it.getColor(128, 128) } == 0xff0000ff.toInt() }
            touch(128, 128)
            assertEquals(listOf("top"), log)
            items = listOf(Pin("b", "new", 1f), Pin("a", "bottom", 0f))
            frames(4)
            touch(128, 128)
            gestures = false
            frames(5)
            touch(128, 128)
            touch(32, 32)
            items = listOf(Pin("b", "new", 1f), Pin("a", "raised", 2f))
            frames(12)
            val top = frame("marker-priority") { it.getColor(128, 128) }
            assertEquals(0xffff0000.toInt(), top, "Top pixel: ${top.toUInt().toString(16)}, events: $log")
            touch(128, 128)
            gestures = true
            frames(4)
            touch(128, 128)
            assertEquals(listOf("top", "new", "new", "map", "raised", "raised"), log)
            assertEquals(listOf("a","b"), entries.sorted())
        }
    }

    @Test fun anchorMoveColorAndRemoval() = ui {
        var pin by mutableStateOf(true)
        var point by mutableStateOf(middle)
        var anchor by mutableStateOf(Offset(.5f, 1f))
        var color by mutableStateOf(Color.Magenta)
        var action by mutableStateOf(false)
        val log = mutableListOf<String>()
        withScene(content = {
            TileMap(sheet, style = flat.copy(markerColor = color), onMapClick = { log.add("map") }) {
                if (pin) marker("pin", point, anchor, contentDescription = "pin",
                    onClick = if (action) ({ log.add("pin") }) else null)
            }
        }) {
            until("default pin") { frame { it.getColor(128, 96) } == 0xffff00ff.toInt() }
            touch(128, 96)
            action = true
            anchor = Offset.Zero
            point = PixelPoint(72.0, 128.0)
            color = Color.Blue
            until("moved pin") { frame { it.getColor(88, 136) } == 0xff0000ff.toInt() }
            frame("marker-anchor") { assertEquals(WHITE, it.getColor(128, 96)) }
            touch(88, 136)
            pin = false
            until("removed") { frame { it.getColor(88, 136) } == WHITE }
            touch(88, 136)
            assertEquals(listOf("map", "pin", "map"), log)
        }
    }

    @Test fun cancelPressOnModeOrInstanceChange() = ui {
        var live by mutableStateOf(true)
        var shown by mutableStateOf(true)
        val hits = mutableListOf<String>()
        withScene(content = {
            TileMap(sheet, behavior = TileMapBehavior(panEnabled = live, zoomEnabled = live),
                onMapClick = { hits.add("map") }) {
                if (shown) marker("a", middle, centered, contentDescription = "a", onClick = { hits.add("a") }) {
                    Box(Modifier.size(48.dp).background(Color.Red))
                }
            }
        }) {
            until("marker") { frame { it.getColor(128, 128) } == 0xffff0000.toInt() }
            for (mode in listOf("off", "on", "reuse")) {
                val center = Offset(128f,128f)
                sendPointerEvent(PointerEventType.Press, center, type = PointerType.Touch)
                frames(2)
                if (mode == "reuse") {
                    shown = false
                    frames(5)
                    shown = true
                } else live = !live
                frames(5)
                sendPointerEvent(PointerEventType.Release, center, type = PointerType.Touch)
                frames(28)
                assertTrue(hits.isEmpty(), "$mode: $hits")
            }
            touch(128,128)
            assertEquals(listOf("a"), hits)
        }
    }

    @Test fun staticNeighborsAllowParentScroll() = ui {
        val hits = mutableListOf<Int>()
        lateinit var list: androidx.compose.foundation.lazy.LazyListState
        withScene(content = {
            list = rememberLazyListState()
            LazyColumn(state = list) {
                item {
                    TileMap(sheet, Modifier.height(256.dp), behavior = TileMapBehavior(panEnabled = false, zoomEnabled = false),
                        onMapClick = { hits.add(0) }) {
                        for (x in listOf(118,138)) marker("p$x", PixelPoint(x.toDouble(),128.0), centered,
                            contentDescription = "pin $x", onClick = { hits.add(x) }) {
                            Box(Modifier.size(16.dp).background(Color.Blue))
                        }
                    }
                }
                item { Spacer(Modifier.height(512.dp)) }
            }
        }) {
            until("neighbors") { frame { it.getColor(118, 128) } == 0xff0000ff.toInt() }
            touch(118,128)
            touch(138,128)
            sendPointerEvent(PointerEventType.Press, Offset(118f,128f), type = PointerType.Touch)
            for (y in 118 downTo 28 step 10) {
                sendPointerEvent(PointerEventType.Move, Offset(118f,y.toFloat()), type = PointerType.Touch)
                frames(2)
            }
            sendPointerEvent(PointerEventType.Release, Offset(118f,28f), type = PointerType.Touch)
            frames(8)
            assertTrue(list.firstVisibleItemScrollOffset > 0 || list.firstVisibleItemIndex > 0)
            assertEquals(listOf(118,138), hits)
        }
    }
}
