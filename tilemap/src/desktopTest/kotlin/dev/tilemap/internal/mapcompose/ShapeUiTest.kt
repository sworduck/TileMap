@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlin.math.*
import kotlin.test.*

class ShapeUiTest {
    private val source = TileSource("page", PixelSpace("plan",1024,1024,3)) { null }
    private val center = PixelPoint(512.0,512.0)
    private fun at(x: Int,y: Int) = PixelPoint(512.0+x,512.0+y)
    private fun square(r: Int) = listOf(at(-r,-r),at(r,-r),at(r,r),at(-r,r))
    private fun ImageComposeScene.event(type: PointerEventType) =
        sendPointerEvent(type, Offset(128f,128f), type=PointerType.Touch)

    @Test fun drawTimePolygonFillPreservesOrderingHolesAndAlpha() = ui {
        val state = TileMapState(center,2.0)
        var edit by mutableStateOf<PolygonVertexPreview<PixelPoint>?>(null)
        var builds = 0
        val translucent = Color.Red.copy(alpha = 0.5f)
        withScene(content = {
            TileMap(source, state = state, style = flat) {
                builds++
                polygonWithPreview("preview", square(84), listOf(square(16)), translucent,
                    strokeWidth = 0.dp) { edit }
                polyline("cross", listOf(at(-110,-52),at(110,-52)), Color.Blue, 6.dp)
            }
        }) {
            until("map") { state.isViewportSettled }
            until("line") { frame { it.getColor(128,76) } == Color.Blue.toArgb() }
            frames(3)
            val initial = builds
            val normal = frame { it.getColor(128,96) }
            assertNotEquals(WHITE,normal)
            assertEquals(WHITE,frame { it.getColor(28,128) })
            edit = PolygonVertexPreview(4,at(-120,0),insert=true)
            frames(4)
            assertEquals(normal,frame { it.getColor(28,128) })
            assertEquals(normal,frame { it.getColor(128,96) })
            assertEquals(WHITE,frame { it.getColor(128,128) })
            assertEquals(Color.Blue.toArgb(),frame { it.getColor(128,76) })
            edit = PolygonVertexPreview(0,at(-40,-40),fillColor=Color.Green)
            frames(4)
            assertEquals(WHITE,frame { it.getColor(58,58) })
            assertEquals(Color.Green.toArgb(),frame { it.getColor(128,96) })
            edit = null
            frames(4)
            assertEquals(normal,frame { it.getColor(58,58) })
            assertEquals(initial,builds)
        }
    }

    @Test fun orderAndPaintMatchInInteractiveAndStaticMaps() = ui {
        val state = TileMapState(center,2.0)
        val calls = mutableListOf<String>()
        var interactive by mutableStateOf(true)
        withScene(content = {
            TileMap(source, state=state, style=flat, onMapClick={ calls += "map" },
                behavior=TileMapBehavior(panEnabled=interactive, zoomEnabled=interactive)) {
                marker("m",center,Offset(.5f,.5f),contentDescription="Marker",onClick={ calls += "pin" }) {
                    Box(Modifier.size(20.dp).background(Color.Black))
                }
                polyline("route",listOf(at(-100,0),at(100,0)),color=Color.Blue,width=6.dp,hitTolerance=0.dp) {
                    calls += "line"
                }
                circle("c",center,62.0,fillColor=Color.Green,strokeColor=Color.Yellow,
                    strokeWidth=6.dp,zIndex=10f,contentDescription="Circle") { calls += "circle" }
                polygon("p",square(96),fillColor=Color.Red,strokeWidth=0.dp,
                    contentDescription="Polygon") { calls += "polygon" }
            }
        }) {
            until("paint") { state.isViewportSettled && frame { it.getColor(128,128)==Color.Black.toArgb() } }
            for (enabled in listOf(true,false)) {
                interactive = enabled
                frames(5)
                calls.clear()
                for ((point,color) in listOf(
                    (128 to 128) to Color.Black, (164 to 128) to Color.Blue, (128 to 178) to Color.Green,
                    (128 to 190) to Color.Yellow, (128 to 206) to Color.Red, (128 to 237) to Color.White
                )) {
                    val (x,y) = point
                    assertEquals(color.toArgb(),frame { it.getColor(x,y) },"$enabled $point")
                    touch(x,y)
                }
                assertEquals(listOf("pin","line","circle","circle","polygon","map"),calls)
            }
        }
    }

    @Test fun holeRemainsTransparentAndClickableThroughPanAndZoom() = ui {
        val state = TileMapState(center,1.0)
        val picked = mutableListOf<PixelPoint>()
        var missed = 0
        withScene(content = {
            TileMap(source,state=state,style=flat,onMapClick={ missed++ }) {
                polygon("parcel",square(95) + at(-95,-95),holes=listOf(square(30)),fillColor=Color.Red,
                    strokeColor=Color.Blue,strokeWidth=4.dp,contentDescription="Lot") { picked += it }
            }
        }) {
            until("ready") { state.isViewportSettled }
            for ((dx,z) in listOf(0 to 1.0, 16 to 2.0, 20 to 1.5, -12 to 1.0)) {
                state.moveTo(at(dx,0),z)
                frames(5)
                for ((x,color) in listOf(0 to Color.White, 30 to Color.Blue, 64 to Color.Red)) {
                    val p = assertNotNull(state.pointToScreen(at(x,0)))
                    val px = p.x.roundToInt()
                    assertEquals(color.toArgb(),frame { it.getColor(px,128) },"dx=$dx z=$z at $x")
                    touch(px,128)
                    if (x != 0) assertEquals(at(x,0).x,picked.last().x,1.5)
                }
            }
            assertEquals(4,missed)
            assertEquals(8,picked.size)
        }
    }

    @Test fun fractionalPanPreservesDrawOrderAndRepairsTheFinalRaster() = ui {
        val state = TileMapState(center, 2.0)
        val destination = PixelPoint(549.25, 496.5)
        var hole by mutableIntStateOf(15)
        var fill by mutableStateOf(Color.Red)
        val calls = mutableListOf<String>()
        val layers: MapScope<PixelPoint>.() -> Unit = {
            polygon("land", square(100), holes = listOf(square(hole)), fillColor = fill,
                strokeColor = Color.Black, strokeWidth = 2.dp, contentDescription = "Land") { calls += "land" }
            circle("middle", center, 9.0, fillColor = Color.Green, strokeWidth = 0.dp,
                contentDescription = "Center") { calls += "circle" }
            polygon("top", square(4), fillColor = Color.Blue, strokeWidth = 0.dp,
                contentDescription = "Top") { calls += "top" }
        }
        fun ImageComposeScene.image() = frame { bitmap ->
            IntArray(256 * 256) { bitmap.getColor(it % 256, it / 256) }
        }
        var visible by mutableStateOf(true)
        withScene(content = {
            TileMap(source, state = state, style = flat, onMapClick = { calls += "map" },
                behavior = TileMapBehavior(idleMillis = 800)) {
                if (visible) layers()
            }
        }) {
            until("ready") { state.isReady }
            for (point in listOf(at(5, 2), at(12, 8), destination)) {
                state.moveTo(point, 2.0)
                frames(3)
            }
            assertFalse(state.isViewportSettled)
            val pos = assertNotNull(state.pointToScreen(center))
            val x = pos.x.roundToInt()
            val y = pos.y.roundToInt()
            fun color(dx: Int) = frame { it.getColor(x + dx, y) }
            assertEquals(Color.Blue.toArgb(), color(0))
            assertEquals(Color.Green.toArgb(), color(6))
            assertEquals(WHITE, color(12))
            assertEquals(Color.Red.toArgb(), color(24))
            hole = 32
            fill = Color.Magenta
            frames(3)
            assertEquals(WHITE, color(24))
            assertEquals(Color.Magenta.toArgb(), color(48))
            touch(x + 24, y)
            touch(x + 48, y)
            touch(x, y)
            touch(x + 6, y)
            assertEquals(listOf("map", "land", "top", "circle"), calls)
            until("after pan") { state.isViewportSettled }
            frames(2)
            val final = image()
            // Create a fresh canvas with no pan history in this exact viewport and scene.
            visible = false
            frames(4)
            assertEquals(WHITE, color(0))
            visible = true
            frames(4)
            val original = image()
            val diff = original.indices.filter { original[it] != final[it] }
            assertTrue(diff.isEmpty(), "Changed pixels " + diff.size + " " + diff.take(8).joinToString {
                "${it % 256},${it / 256} ${original[it].toUInt().toString(16)}->${final[it].toUInt().toString(16)}"
            })
        }
    }

    @Test fun geographicalCircleRetainsSubPixelPrecisionAtHighZoom() = ui {
        val space = WebMercatorSpace(16..22)
        val source = TileSource("world",space) { null }
        val location = GeoPoint(63.41,151.41551)
        val state = TileMapState(location,22.0)
        val projected = space.project(location)
        val world = space.grid.widthPx.toDouble()
        val radius = 42 * (2 * PI * 6378137.0) * cos(location.latitude * PI/180) / world
        val clicks = mutableListOf<GeoPoint>()
        var outside = 0
        withScene(content = {
            TileMap(source,state=state,style=flat,onMapClick={ outside++ }) {
                circle("area",location,radiusMeters=radius,fillColor=Color.Red,strokeWidth=0.dp,
                    contentDescription="Delivery") { clicks += it }
            }
        }) {
            until("ready") { state.isViewportSettled }
            for ((dx,z) in listOf(0 to 22, 23 to 22, -40 to 21)) {
                state.moveTo(space.unproject(projected.copy(x=projected.x+dx/world)), z.toDouble())
                frames(5)
                val x = assertNotNull(state.pointToScreen(location)).x.roundToInt()
                val edge = if (z==22) 42 else 21
                assertEquals(Color.Red.toArgb(), frame { it.getColor(x+edge-3,128) })
                assertEquals(WHITE, frame { it.getColor(x+edge+3,128) })
                touch(x,128)
                touch(x+edge+3,128)
                assertEquals(location.longitude,clicks.last().longitude,0.000001)
            }
            assertEquals(3,clicks.size)
            assertEquals(3,outside)
        }
    }

    @Test fun delayedActionsRevalidateTheTargetAndUseLatestCallback() = ui {
        for (change in listOf("restyle","move","remove","cover","line","double")) {
            val state = TileMapState(center,1.0)
            var update by mutableStateOf(false)
            val calls = mutableListOf<String>()
            withScene(content = {
                val current = update
                TileMap(source,state=state,onMapClick={ calls += "map" }) {
                    if (!current || change != "remove") {
                        circle("c",if (current && change == "move") at(2,0) else center,60.0,
                            fillColor=if (current) Color.Green else Color.Blue,contentDescription="Circle") {
                            calls += if (current) "new" else "old"
                        }
                    }
                    if (current && change == "cover") polygon("other",square(40),contentDescription="New") { calls += "p" }
                    if (current && change == "line") polyline("l",listOf(at(-50,0),at(50,0))) { calls += "line" }
                }
            }) {
                until("ready") { state.isViewportSettled }
                event(PointerEventType.Press)
                frames()
                event(PointerEventType.Release)
                frames(3)
                assertEquals("c",state.pendingShapeId,change)
                assertNull(state.pendingTap?.lineId)
                if (change == "double") {
                    frames(3)
                    event(PointerEventType.Press)
                    frames()
                    event(PointerEventType.Release)
                    until("zoom") { state.zoom > 1.2 }
                } else update = true
                frames(30)
                assertNull(state.pendingTap,change)
                assertNull(state.pendingShapeId,change)
                assertEquals(if (change == "restyle") listOf("new") else emptyList(),calls,change)
            }
        }
    }

    @Test fun staticCircleAloneReceivesTapsWithoutMapHandler() = ui {
        val state = TileMapState(center,2.0)
        var clicks = 0
        withScene(content = {
            TileMap(source,state=state,behavior=TileMapBehavior(panEnabled=false,zoomEnabled=false)) {
                circle("area",center,40.0,contentDescription="Area") { clicks++ }
            }
        }) {
            until("static") { state.isReady }
            touch(128,128)
            touch(20,20)
            assertEquals(1,clicks)
        }
    }
}
