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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.internal.camera.*
import dev.tilemap.internal.scene.*
import kotlin.math.*
import kotlin.random.Random
import kotlin.test.*

class VirtualizationTest {
    private val space = PixelSpace("plan",8192,8192,6)
    private val source = TileSource("local",space) { null }
    private val origin = PixelPoint(4096.0,4096.0)
    private fun view(x: Double, y: Double, zoom: Double, w: Int = 256, density: Float = 1f) =
        Geometry(Window(IntSize(w,256),Insets(53,15,6,0,density)),
            Position(x/8192,y/8192,2.0.pow(zoom-5)),space.grid)

    @Test fun indexedRangeMatchesBruteForceDuringPanZoomResizeAndInsetChanges() {
        val rng = Random(45)
        val points = List(10000) { PixelPoint(rng.nextDouble()*8192,rng.nextDouble()*8192) }
        val scene = buildScene(space,flat) {
            points.forEachIndexed { i,p -> marker(i.toString(),p) }
            polyline("route",points.take(2))
        }
        val index = MarkerWindow()
        var actual = index.replace(scene,MarkerVirtualization(),null,5.0)
        assertEquals(setOf("route"),actual.keys)
        var skipped = 0
        repeat(180) { k ->
            val zoom = if (k<60) 5.0 else 4.2 + .6*sin(k*.088)
            val g = view(4000.0 + k*7,4100.0 + k*4,zoom,if (k<90) 256 else 450,if(k<130) 1f else 2.5f)
            val next = index.move(g,zoom)
            if (next == null) skipped++ else actual = next
            val margin = 64f*g.frame.insets.density
            assertTrue("route" in actual)
            for ((i,p) in points.withIndex()) {
                val x = (p.x/8192-g.position.x)*g.sx
                val y = (p.y/8192-g.position.y)*g.sy
                if (abs(x)<=g.frame.size.width/2+margin && abs(y)<=128+margin) {
                    assertTrue(i.toString() in actual,"missing $i at step $k")
                }
            }
            if (next != null) {
                val edge = 96.0*g.frame.insets.density + 1
                val expected = points.indices.filterTo(mutableSetOf()) { i ->
                    abs((points[i].x/8192-g.position.x)*g.sx) <= g.frame.size.width/2.0+edge &&
                        abs((points[i].y/8192-g.position.y)*g.sy) <= 128+edge
                }.mapTo(mutableSetOf(),Int::toString)
                assertEquals(expected+"route", actual.keys, "selection at step $k")
            }
        }
        assertTrue(skipped>35)
        assertSame(scene,index.replace(scene,MarkerVirtualization(enabled = false),null,5.0))
        assertNull(index.move(view(0.0,0.0,5.0),5.0))
        assertFailsWith<IllegalArgumentException> { MarkerVirtualization(overscan = (-1).dp) }
        assertFailsWith<IllegalArgumentException> { MarkerVirtualization(minCount = 0) }
    }

    @Test fun jumpOutDoesNotMountThousandsOfOldGroupsOrHideOrdinaryPins() {
        val entries = buildScene(space,flat) {
            withClusterLevel(5) {
                repeat(10000) { i ->
                    marker("group-$i",PixelPoint(20.0+(i%100)*81,20.0+(i/100)*81))
                }
            }
            marker("ordinary",PixelPoint(30.0,30.0))
        }
        val index = MarkerWindow()
        val before = index.replace(entries,MarkerVirtualization(),view(4096.0,4096.0,5.0),5.0)
        assertTrue(before.size in 1..50)
        val after = assertNotNull(index.move(view(4096.0,4096.0,0.0),0.0))
        assertEquals(before.keys+"ordinary",after.keys)
        val fresh = buildScene(space,flat) { withClusterLevel(0) { marker("all",origin) } }
        assertEquals(setOf("all"),index.replace(fresh,MarkerVirtualization(),view(4096.0,4096.0,0.0),0.0).keys)
    }

    @Test fun tenThousandMarkersStayBoundedAndReenterWithLatestAction() = ui {
        val camera = TileMapState(origin,5.0)
        var version by mutableIntStateOf(0)
        var show by mutableStateOf(true)
        val active = mutableSetOf<Int>()
        val hits = mutableListOf<String>()
        val ids = (0 until 10000).toList()
        fun point(i:Int) = PixelPoint(96.0+(i%100)*80,96.0+(i/100)*80)
        withScene(content = {
            val current = version
            TileMap(source,state = camera,style = flat) {
                if (show) markers(ids,Int::toString,::point,Offset(.5f,.5f),
                    contentDescription = { "Pin $it" },onClick = { hits.add("$current/$it") }) { i ->
                    DisposableEffect(i) {
                        check(active.add(i))
                        onDispose { active.remove(i) }
                    }
                    Box(Modifier.size(24.dp).background(Color.Red))
                }
            }
        }) {
            until("origin") { 5050 in active && frame { it.getColor(128,128) == Color.Red.toArgb() } }
            touch(128,128)
            for (id in listOf(5051,7151,8990,2121,5050)) {
                camera.moveTo(point(id))
                until("new location $id") { id in active && frame { it.getColor(128,128) == Color.Red.toArgb() } }
                frames(4)
                assertTrue(active.size in 1..64)
                if (id==2121) { assertFalse(5050 in active); version = 1; frames(3) }
            }
            touch(128,128)
            assertEquals(listOf("0/5050","1/5050"),hits)
            show = false
            until("release") { active.isEmpty() }
            touch(128,128)
            assertEquals(2,hits.size)
        }
    }

    @Test fun reentryPreservesEqualZPaintAndHitOrderAndLargeEdgeIcons() = ui {
        val camera = TileMapState(origin,5.0)
        val clicks = mutableListOf<String>()
        var lowerMounted = false
        var static by mutableStateOf(false)
        withScene(content = {
            CompositionLocalProvider(LocalMarkerVirtualization provides MarkerVirtualization(overscan = 180.dp,minCount = 1)) {
                TileMap(source,state = camera,style = flat,
                    behavior = TileMapBehavior(panEnabled = !static,zoomEnabled = !static)) {
                    marker("lower",PixelPoint(3936.0,4096.0),Offset(0f,.5f),
                        contentDescription = "lower",onClick = { clicks.add("lower") }) {
                        DisposableEffect(Unit) { lowerMounted = true; onDispose { lowerMounted = false } }
                        Box(Modifier.size(200.dp,40.dp).background(Color.Blue))
                    }
                    marker("upper",origin,Offset(.5f,.5f),
                        contentDescription = "upper",onClick = { clicks.add("upper") }) {
                        Box(Modifier.size(24.dp).background(Color.Red))
                    }
                }
            }
        }) {
            until("mounted") { camera.isReady && lowerMounted }
            for (mode in listOf(false,true)) {
                static = mode
                camera.moveTo(PixelPoint(4360.0,4096.0))
                until("evicted") { !lowerMounted }
                camera.moveTo(origin)
                until("back") { lowerMounted && frame { it.getColor(128,128)==Color.Red.toArgb() } }
                frames(5)
                assertEquals(Color.Blue.toArgb(),frame { it.getColor(40,128) })
                touch(128,128)
                touch(40,128)
            }
            assertEquals(listOf("upper","lower","upper","lower"),clicks)
        }
    }
}
