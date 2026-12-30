@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlin.math.roundToInt
import kotlin.test.*

class MarkerOverlayTest {
    @Test fun touchPaddingUsesNearestIconWithoutStealingExactHitsOrMouseClicks() = ui {
        for (font in listOf(1f, 1.5f, 2f)) checkHitOrder(font)
    }

    private suspend fun checkHitOrder(font: Float) {
        val camera = TileMapState(PixelPoint(512.0, 512.0), 2.0)
        val tiles = TileSource("touch", PixelSpace("touch", 1024, 1024, 3)) { null }
        val events = mutableListOf<String>()
        var count by mutableIntStateOf(2)
        withScene(content = {
            CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
                TileMap(tiles, state = camera, style = flat, onMapClick = { events += "map" }) {
                    repeat(count - 2) { i ->
                        marker("other-$i", PixelPoint(412.0, 414.0), contentDescription = "other",
                            onClick = { events += "other" }) { Box(Modifier.size(4.dp)) }
                    }
                    marker("left", PixelPoint(512.0, 512.0), Offset(.5f, .5f),
                        contentDescription = "left", onClick = { events += "left" }) { Box(Modifier.size(12.dp)) }
                    marker("right", PixelPoint(536.0, 512.0), Offset(.5f, .5f), zIndex = 1f,
                        contentDescription = "right", onClick = { events += "right" }) { Box(Modifier.size(12.dp)) }
                }
            }
        }) {
            until("ready") { camera.isReady }
            for (amount in listOf(2, 128)) {
                count = amount
                frames(6)
                events.clear()
                touch(105, 128) // 23px away, even outside the index's normal X range
                touch(132, 128) // exact left, padding of higher right
                touch(137, 128) // closer to left
                touch(140, 128) // equal distance, higher z wins
                touch(103, 128) // outside both
                for (x in listOf(105f, 128f, 152f)) {
                    val mouse = Offset(x, 128f)
                    sendPointerEvent(PointerEventType.Press, mouse, type = PointerType.Mouse)
                    frames(2)
                    sendPointerEvent(PointerEventType.Release, mouse, type = PointerType.Mouse)
                    frames(28)
                }
                assertEquals(listOf("left", "left", "left", "right", "map", "map", "left", "right"),
                    events, "$amount entries, font scale $font")
            }
        }
    }

    @Test fun paintOrderWinsAcrossIndexThresholdAndModes() = ui {
        val camera = TileMapState(PixelPoint(512.0,512.0),2.0)
        val source = TileSource("overlap",PixelSpace("plan",1024,1024,3)) { null }
        var size by mutableIntStateOf(127)
        var active by mutableStateOf(true)
        val hits = mutableListOf<String>()
        withScene(content = {
            TileMap(source, state = camera, style = flat,
                behavior = TileMapBehavior(panEnabled = active,zoomEnabled = active)) {
                repeat(size - 2) { i ->
                    marker("other-$i",PixelPoint(20.0+i,20.0),contentDescription = "other",
                        onClick = { hits += "other" }) { Box(Modifier.size(2.dp)) }
                }
                // Leftmost and farther from the tap, but painted last at the same zIndex.
                marker("back", PixelPoint(512.0,512.0),Offset(.5f,.5f),contentDescription = "back",
                    onClick = { hits += "back" }) { Box(Modifier.size(32.dp).background(Color.Red)) }
                marker("front",PixelPoint(502.0,512.0),Offset(.5f,.5f),contentDescription = "front",
                    onClick = { hits += "front" }) { Box(Modifier.size(32.dp).background(Color.Blue)) }
            }
        }) {
            until("overlap") { camera.isReady && frame { it.getColor(128,128) == Color.Blue.toArgb() } }
            for (count in 127..129) for (enabled in listOf(true,false)) {
                size = count
                active = enabled
                frames(6)
                assertEquals(Color.Blue.toArgb(),frame { it.getColor(128,128) })
                hits.clear()
                touch(128,128)
                assertEquals(listOf("front"),hits,"$count / $enabled")
            }
        }
    }

    @Test fun highZoomRebaseAndBackWithoutLosingState() = ui {
        val grid = WebMercatorSpace(16..20)
        val world = grid.grid.widthPx.toDouble()
        val location = grid.unproject(UnitPoint(.75 + 132.0/world, .5))
        val camera = TileMapState(location,20.0)
        val source = TileSource("world",grid) { null }
        var entries = 0
        var clicks = 0
        withScene(content = {
            TileMap(source,state = camera,style = flat) {
                marker("m",location,Offset(.5f,.5f),contentDescription = "m",onClick = { clicks++ }) {
                    remember { entries++ }
                    Box(Modifier.size(7.dp).background(Color.Blue))
                }
            }
        }) {
            until("initial") { camera.isReady && frame { it.getColor(128,128) == Color.Blue.toArgb() } }
            for ((dx,z) in listOf(-11 to 20, 5 to 20, -35 to 19, 40 to 19, 2048 to 20, 0 to 20)) {
                camera.moveTo(grid.unproject(UnitPoint(.75 + (132.0+dx)/world,.5)),z.toDouble())
                frames(4)
                val p = assertNotNull(camera.pointToScreen(location))
                if (dx == 2048) {
                    assertEquals(WHITE,frame { it.getColor(128,128) })
                } else {
                    val x = p.x.roundToInt()
                    val y = p.y.roundToInt()
                    assertEquals(Color.Blue.toArgb(),frame { it.getColor(x,y) },"$dx $z")
                    assertEquals(WHITE,frame { it.getColor(x+6,y) },"$dx $z")
                    touch(x,y)
                }
            }
            assertEquals(1,entries)
            assertEquals(5,clicks)
        }
    }

    @Test fun draggingFromIconPansAndNeverActivatesIt() = ui {
        val point = PixelPoint(512.0,512.0)
        val camera = TileMapState(point,2.0)
        val source = TileSource("page",PixelSpace("paper",1024,1024,3)) { null }
        var clicks = 0
        withScene(content = {
            TileMap(source,state = camera,style = flat,onMapClick = { clicks++ }) {
                marker("m",point,Offset(.5f,.5f),contentDescription = "m",onClick = { clicks++ }) {
                    Box(Modifier.size(42.dp).background(Color.Red))
                }
            }
        }) {
            until("drawn") { frame { it.getColor(128,128) == Color.Red.toArgb() } }
            sendPointerEvent(PointerEventType.Press,Offset(128f,128f),type = PointerType.Touch)
            for (i in 1..7) {
                frames(2)
                sendPointerEvent(PointerEventType.Move,Offset(128f-i*12,128f),type = PointerType.Touch)
            }
            sendPointerEvent(PointerEventType.Release,Offset(44f,128f),type = PointerType.Touch)
            frames(30)
            assertTrue(camera.center.x > point.x+20)
            assertEquals(0,clicks)
        }
    }

    @Test fun edgeMarkerRespondsInMarginAndDoesNotLeakAfterRemoval() = ui {
        val point = PixelPoint(128.0,0.0)
        val source = TileSource("page",PixelSpace("paper",256,256,1)) { null }
        val hits = mutableListOf<String>()
        var show by mutableStateOf(true)
        withScene(512,content = {
            TileMap(source,style = flat,onMapClick = { hits += "map" }) {
                if (show) marker("edge",point,contentDescription = "edge",onClick = { hits += "edge" }) {
                    Box(Modifier.size(32.dp).background(Color.Blue))
                }
            }
        }) {
            until("overhang") { frame { it.getColor(256,112) == Color.Blue.toArgb() } }
            touch(256,112)
            sendPointerEvent(PointerEventType.Press,Offset(256f,112f),type = PointerType.Touch)
            frames(2)
            show = false
            frames(4)
            sendPointerEvent(PointerEventType.Release,Offset(256f,112f),type = PointerType.Touch)
            frames(28)
            touch(256,256)
            assertEquals(listOf("edge","map"),hits)
        }
    }

    @Test fun indexedPinsKeepOverhangsAndUseLatestAction() = ui {
        val tiles = TileSource("sheet", PixelSpace("plan",1024,1024,3)) { null }
        val camera = TileMapState(PixelPoint(512.0,512.0),2.0)
        val events = mutableListOf<String>()
        var interactive by mutableStateOf(true)
        var width by mutableIntStateOf(36)
        var revision by mutableIntStateOf(1)
        var show by mutableStateOf(true)
        val ids = (0..199).toList()
        withScene(content = {
            val version = revision
            TileMap(tiles,state = camera,style = flat,
                behavior = TileMapBehavior(panEnabled = interactive, zoomEnabled = interactive),
                onMapClick = { events += "map" }) {
                markers(ids,{ "background-$it" },{ PixelPoint(5.0 * it,448.0) },
                    contentDescription = { "id $it" }, onClick = { events += "background" }) {
                    Box(Modifier.size(4.dp).background(Color.Black))
                }
                if (show) {
                    marker("west",PixelPoint(370.0,512.0),Offset(0f,.5f),
                        contentDescription = "west",onClick = { events += "west-$version" }) {
                        Box(Modifier.size(width.dp,24.dp).background(Color.Red))
                    }
                    marker("east",PixelPoint(654.0,512.0),Offset(1f,.5f),
                        contentDescription = "east",onClick = { events += "east-$version" }) {
                        Box(Modifier.size(36.dp,24.dp).background(Color.Blue))
                    }
                }
            }
        }) {
            until("overhang on either side") {
                frame { it.getColor(10,128) == Color.Red.toArgb() && it.getColor(246,128) == Color.Blue.toArgb() }
            }
            frames(3)
            touch(10,128)
            revision = 2
            frames(3)
            touch(246,128)
            width = 6
            until("shrink") { frame { it.getColor(10,128) == WHITE } }
            frames(3)
            touch(10,128)
            camera.moveTo(PixelPoint(552.0,512.0))
            frames(4)
            touch(206,128)
            interactive = false
            frames(5)
            touch(206,128)
            show = false
            frames(4)
            touch(206,128)
            assertEquals(listOf("west-1","east-2","map","east-2","east-2","map"),events)
        }
    }
}
