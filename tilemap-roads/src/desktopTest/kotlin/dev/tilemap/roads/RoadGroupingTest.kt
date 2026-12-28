@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, dev.tilemap.spi.ExperimentalLineRendering::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package dev.tilemap.roads

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.spi.*
import kotlinx.coroutines.*
import org.jetbrains.skia.Bitmap
import kotlin.test.*

class RoadGroupingTest {
    private val source = TileSource("plan", PixelSpace("plan", 1024, 1024, 3)) { null }
    private val center = PixelPoint(512.0, 512.0)
    private val input = List(16) { i ->
        val y = 432.0 + i * 10
        listOf(PixelPoint(420.0, y), PixelPoint(596.0, y))
    }

    private suspend fun ImageComposeScene.frames(n: Int = 1) {
        repeat(n) { render(System.nanoTime()).close(); delay(12) }
    }
    private suspend fun ImageComposeScene.until(label: String, ready: () -> Boolean) {
        checkNotNull(withTimeoutOrNull(5000) { while (!ready()) frames(); true }) { label }
    }
    private fun ImageComposeScene.pixels() = render(System.nanoTime()).use { image ->
        Bitmap.makeFromImage(image).use { b -> IntArray(256*256) { i -> b.getColor(i%256,i/256) } }
    }

    @Test fun config() {
        assertFailsWith<IllegalArgumentException> { RoadGrouping(minRoads=1) }
        assertFailsWith<IllegalArgumentException> { RoadGrouping(maxGroupSize=7) }
        assertFailsWith<IllegalArgumentException> { RoadGrouping(maxGroupSize=33) }
        assertFailsWith<IllegalArgumentException> { RoadGrouping(settleMillis=0) }
    }

    @Test fun metadataSurvivesSortingAndPlansRespectStrokeBoundsAndOwners() = runBlocking(Dispatchers.Main) {
        val a = RoadMotion(RoadGrouping(minRoads=8, maxGroupSize=8))
        val b = RoadMotion(RoadGrouping(minRoads=8))
        val lookup = LineHitIndex { _,_ -> false }
        var lines = emptyList<LineStroke>()
        val factory = { LineBatchRenderer { strokes,_,_,_,_ -> lines = strokes } }
        val scene = ImageComposeScene(256,256,Density(1f),coroutineContext=Dispatchers.Main) {
            val state = rememberTileMapState(center,2.0)
            TileMap(source,state=state) {
                polyline("last",input[0],Color.Blue,2.dp,3f)
                useLineRenderer(factory)
                withLineHitIndex(lookup,a) {
                    polyline("empty",emptyList(),Color.Red,2.dp)
                    input.forEachIndexed { i,pts -> polyline("a$i",pts,Color.Blue,2.dp) }
                }
                polyline("middle",input[0],Color.Blue,2.dp,1f)
                withLineHitIndex(lookup,b) {
                    input.forEachIndexed { i,pts -> polyline("b$i",pts,Color.Blue,2.dp) }
                }
            }
        }
        try {
            scene.until("strokes") { lines.size==34 }
            assertTrue(lines.take(16).all { it.renderGroup===a })
            assertTrue(lines.drop(16).take(16).all { it.renderGroup===b })
            assertTrue(lines.takeLast(2).all { it.renderGroup==null })
            fun plan(sy: Double, density: Float = 1f) =
                planMotionPaths(lines,1024.0,sy,density).filter { it>0 }
            assertEquals(listOf(8,16,32),plan(1024.0))
            assertEquals(emptyList(),plan(256.0))
            assertEquals(emptyList(),plan(1024.0,4f)) // touching inflated rectangles
            val plane = LocalPlane(source.space.grid,512.0,512.0,1.0,8192.0)
            val cache = MotionPaths(lines)
            var additions = 0
            fun paths(scale: Double, density: Float=1f) =
                cache.active(lines,plane,scale,density) { additions++; Path() }
            assertNull(paths(1.0))
            a.moving=true
            val warm=paths(1.0)
            assertEquals(32,additions)
            assertSame(warm,paths(2.0))
            assertEquals(32,additions)
            assertTrue(paths(.25)!!.all { it==null })
            assertTrue(paths(1.0,4f)!!.all { it==null })
            assertTrue(paths(1.0,1f)!!.any { it!=null })
            a.moving=false
            assertNull(paths(1.0))
        } finally { scene.close() }
    }

    @Test fun mixedStylesOverlapsAndLongStrokesDoNotMerge() = runBlocking(Dispatchers.Main) {
        val owner = RoadMotion(RoadGrouping(minRoads=8))
        val mixed = RoadMotion(RoadGrouping(minRoads=8))
        var lines = emptyList<LineStroke>()
        val factory = { LineBatchRenderer { strokes,_,_,_,_ -> lines = strokes } }
        val scene = ImageComposeScene(256,256,Density(1f),coroutineContext=Dispatchers.Main) {
            TileMap(source) {
                useLineRenderer(factory)
                val lookup = LineHitIndex { _,_ -> false }
                withLineHitIndex(lookup,owner) {
                    input.forEachIndexed { i,p -> polyline("row$i",p,Color.Blue,2.dp) }
                    polyline("alpha",input[0],Color.Blue.copy(alpha=.5f),2.dp)
                    polyline("long",List(130) { input[0][it%2] },Color.Blue,2.dp)
                    input.forEachIndexed { i,p -> polyline("second$i",p,Color.Blue,2.dp) }
                    polyline("cross",input.last(),Color.Blue,2.dp)
                    input.dropLast(1).forEachIndexed { i,p -> polyline("third$i",p,Color.Blue,2.dp) }
                    polyline("wide",input.last(),Color.Blue,4.dp)
                    input.forEachIndexed { i,p -> polyline("fourth$i",p,Color.Red,2.dp) }
                }
                withLineHitIndex(lookup,mixed) {
                    input.forEachIndexed { i,p ->
                        polyline("mixed$i",p,if(i%3==0) Color.Red else Color.Blue,2.dp)
                    }
                }
            }
        }
        try {
            scene.until("mixed lines") { lines.size==83 }
            val ends=planMotionPaths(lines,1024.0,1024.0,1f)
            assertEquals(listOf(0 to 16,18 to 34,34 to 50,51 to 67),
                ends.toList().mapIndexedNotNull { i,end -> if(end==0) null else i to end })
        } finally { scene.close() }
    }

    @Test fun firstFrameAndIdleAreExactAndMovingKeepsClicksAndCurrentStyles() = runBlocking(Dispatchers.Main) {
        var grouping by mutableStateOf<RoadGrouping?>(RoadGrouping(minRoads=8,settleMillis=500))
        var highlight by mutableStateOf(false)
        var version by mutableIntStateOf(0)
        val hits = mutableListOf<Pair<Int,Int>>()
        lateinit var layer: RoadLayer<PixelPoint,Int>
        lateinit var state: TileMapState<PixelPoint>
        val ids = input.indices.toList()
        val scene = ImageComposeScene(256,256,Density(1f),coroutineContext=Dispatchers.Main) {
            state = rememberTileMapState(center,2.0)
            layer = rememberRoads(state,ids,Int::toString,{ input[it] },2.dp,1.dp,grouping=grouping)
            val current = version
            val selected = highlight
            TileMap(source,state=state,style=TileMapStyle(background=Color.White),
                behavior=TileMapBehavior(idleMillis=260,tapMode=TileTapMode.ImmediateOnLines)) {
                roads(layer,color={ if (selected && it==8) Color.Red else Color.Blue }) { id,_ ->
                    hits.add(id to current)
                }
            }
        }
        try {
            scene.until("first draw") { layer.selectedCount==16 && scene.pixels()[128*256+128]==Color.Blue.toArgb() }
            assertFalse(layer.motion!!.moving)
            val original=scene.pixels()
            state.moveTo(PixelPoint(522.0,512.0))
            scene.until("moving") { layer.motion!!.moving }
            scene.frames(2)
            assertEquals(Color.Blue.toArgb(),scene.pixels()[128*256+128])
            assertEquals(Color.White.toArgb(),scene.pixels()[133*256+128])
            fun tap() {
                scene.sendPointerEvent(PointerEventType.Press,Offset(128f,128f),type=PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release,Offset(128f,128f),type=PointerType.Touch)
            }
            tap()
            highlight=true
            version=1
            scene.frames(2)
            assertEquals(Color.Red.toArgb(),scene.pixels()[128*256+128])
            tap()
            assertEquals(listOf(8 to 0,8 to 1),hits)
            highlight=false
            state.moveTo(center)
            scene.until("idle") { state.isViewportSettled && !layer.motion!!.moving }
            assertContentEquals(original,scene.pixels())
            grouping=RoadGrouping(minRoads=8,settleMillis=75)
            scene.frames(3)
            state.moveTo(PixelPoint(516.0,512.0))
            scene.until("new config") { layer.motion!!.moving }
            scene.until("independent quiet period") { !layer.motion!!.moving }
            assertFalse(state.isViewportSettled)
            state.moveTo(center)
            scene.until("active") { layer.motion!!.moving }
            val old=layer.motion!!
            grouping=null
            scene.frames(3)
            assertNull(layer.motion)
            assertFalse(old.moving)
            assertContentEquals(original,scene.pixels())
        } finally { scene.close() }
    }
}
