@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package dev.tilemap.roads

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.*
import org.jetbrains.skia.Bitmap
import kotlin.math.*
import kotlin.test.*

class RoadSimplificationTest {
    private val center = PixelPoint(512.0, 512.0)
    private val source = TileSource("test", PixelSpace("test", 1024, 1024, 3)) { null }

    @Test fun validatesToleranceAndSegmentCount() {
        for (bad in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { RoadSimplification(tolerancePx = bad) }
        }
        assertFailsWith<IllegalArgumentException> { RoadSimplification(minSegments = 1) }
        assertTrue(RoadSimplification().onlyWhileMoving)
    }

    @Test fun finiteDistancePreservesHairpinsLoopsAndBlockBoundaries() {
        val a = UnitPoint(.1, .2)
        val b = UnitPoint(.9, .2)
        val c = UnitPoint(.3, .2)
        fun simplify(points: List<UnitPoint>) = reduceTrack(points, 100.0, 10.0, .25)
        assertEquals(listOf(a,b,c), simplify(listOf(a,b,c)))
        assertEquals(listOf(a,b,a), simplify(listOf(a,a,b,b,a)))
        assertEquals(listOf(a,a), simplify(List(5) { a }))
        val line = List(1026) { UnitPoint(it / 1025.0, .2) }
        val reduced = simplify(line)
        assertEquals(listOf(0, 256, 512, 768, 1024, 1025).map { line[it] }, reduced)
        var checks = 0
        assertFailsWith<CancellationException> {
            reduceTrack(line, 20.0, 40.0, .25) { if (++checks == 2) throw CancellationException() }
        }
    }

    @Test fun everySourceVertexStaysWithinTheBudgetAcrossNonSquareZoomBands() {
        val points = List(100_001) { i ->
            val t = i / 100000.0
            val y = 160 * sin(19*t) + 37 * sin(79*t) + .30 * sin(1091*t) + .055 * sin(15553*t)
            UnitPoint(.5 + 600 * (t - .5) / 16384, .5 + y / 4096)
        }
        for (scale in listOf(.25, .250001, .49999, .72, 1.0)) {
            val upper = trackScaleCeiling(scale)
            assertTrue(upper >= scale && upper < scale * 2)
            val result = reduceTrack(points, 16384 * upper, 4096 * upper, .25)
            assertSame(points.first(), result.first())
            assertSame(points.last(), result.last())
            if (scale == 1.0) assertEquals(421, result.lastIndex)
            var pos = 0
            for ((a,b) in result.zipWithNext()) {
                val dx = (b.x - a.x) * 16384 * scale
                val dy = (b.y - a.y) * 4096 * scale
                while (points[pos] !== b) {
                    val x = (points[pos].x - a.x) * 16384 * scale
                    val y = (points[pos].y - a.y) * 4096 * scale
                    val t = ((x*dx + y*dy) / (dx*dx + dy*dy)).coerceIn(0.0, 1.0)
                    assertTrue(hypot(x - t*dx, y - t*dy) <= .25000001)
                    pos++
                }
            }
            assertEquals(points.lastIndex, pos)
        }
    }

    @Test fun replacingWorkAndZoomCannotPublishObsoleteDetail() = runBlocking(Dispatchers.Main) {
        val owner = TrackStore(RoadSimplification(onlyWhileMoving = false), this)
        val plane = LocalPlane(source.space.grid, 512.0, 512.0, 1.0, 8192.0)
        val old = listOf(TrackInput(0, List(100001) { UnitPoint(it / 100000.0, .25) }))
        val points = List(513) { UnitPoint(it / 512.0, .5) }
        val current = listOf(TrackInput(1, points))
        fun draw(scale: Double) = owner.update(current, plane, scale, false)
        owner.update(old, plane, .5, false)
        yield()
        draw(.4)
        withTimeout(5000) { while (!owner.ready) delay(5) }
        draw(.5)
        val result = assertNotNull(owner.active)
        assertEquals(setOf(1), result.keys)
        assertSame(points.first(), result.getValue(1).points.first())
        draw(.3)
        assertSame(result, owner.active)
        draw(.500001)
        assertNull(owner.active)
        owner.clear()
        assertFalse(owner.ready)
    }

    private suspend fun ImageComposeScene.until(label: String, done: () -> Boolean) {
        checkNotNull(withTimeoutOrNull(6000) {
            while (!done()) {
                render(System.nanoTime()).close()
                delay(10)
            }
            true
        }) { label }
    }

    private fun ImageComposeScene.pixels() = render(System.nanoTime()).use { image ->
        Bitmap.makeFromImage(image).use { bitmap ->
            IntArray(256 * 256) { bitmap.getColor(it % 256, it / 256) }
        }
    }

    // The crest falls between anchors and differs visibly at a deliberately large tolerance.
    private val crest = List(257) { i ->
        PixelPoint(412.0 + 200 * i / 256.0, 512.0 + 6 * (1 - abs(i - 128) / 128.0))
    }
    private val baseline = listOf(PixelPoint(412.0, 570.0), PixelPoint(612.0, 570.0))

    @Test fun movingOnlyRestoresAllPixelsAndIgnoresShortAndTranslucentLines() = runBlocking(Dispatchers.Main) {
        lateinit var state: TileMapState<PixelPoint>
        lateinit var layer: RoadLayer<PixelPoint, Int>
        val rows = listOf(crest, baseline, crest.map { PixelPoint(it.x, it.y - 50) })
        val scene = ImageComposeScene(256,256,Density(1f),coroutineContext=Dispatchers.Main) {
            state = rememberTileMapState(center, 2.0)
            layer = rememberRoads(state, listOf(0,1,2), Int::toString, { rows[it] }, 2.dp,
                grouping = RoadGrouping(minRoads = 2, settleMillis = 450),
                simplification = RoadSimplification(tolerancePx = 7.0))
            TileMap(source,state=state,style=TileMapStyle(background=Color.White),
                behavior=TileMapBehavior(idleMillis=550)) {
                roads(layer, { if (it == 2) Color.Red.copy(alpha=.5f) else Color.Blue })
            }
        }
        try {
            scene.until("initial") { layer.motion?.tracks?.ready == true && state.isViewportSettled }
            val store = layer.motion!!.tracks!!
            val exact = scene.pixels()
            assertNull(store.active)
            assertEquals(Color.Blue.toArgb(), exact[133*256+128])
            state.moveTo(PixelPoint(516.0, 512.0))
            scene.until("simplified while moving") { store.active != null }
            assertEquals(setOf(0), store.active!!.keys)
            assertEquals(2, store.active!!.getValue(0).points.size)
            val moving = scene.pixels()
            assertEquals(Color.Blue.toArgb(), moving[128*256+128])
            assertEquals(Color.White.toArgb(), moving[133*256+128])
            state.moveTo(center)
            scene.until("idle") { state.isViewportSettled && store.active == null }
            assertContentEquals(exact, scene.pixels())
        } finally { scene.close() }
    }

    @Test fun enablingClicksDiscardsSimplifiedPathsAndCachedPixels() = runBlocking(Dispatchers.Main) {
        lateinit var layer: RoadLayer<PixelPoint, Int>
        var clickable by mutableStateOf(false)
        val rows = listOf(crest, baseline)
        val hits = mutableListOf<Int>()
        val scene = ImageComposeScene(256,256,Density(1f),coroutineContext=Dispatchers.Main) {
            val state = rememberTileMapState(center,2.0)
            layer = rememberRoads(state,listOf(0,1),Int::toString,{ rows[it] },2.dp,0.dp,
                panCache = RoadPanCache(minRoads = 2),
                simplification = RoadSimplification(tolerancePx = 7.0, onlyWhileMoving = false))
            val interactive = clickable
            TileMap(source,state=state,style=TileMapStyle(background=Color.White),
                behavior=TileMapBehavior(tapMode=TileTapMode.Immediate), onMapClick={ hits.add(-1) }) {
                if (interactive) roads(layer, { Color.Blue }) { id,_ -> hits.add(id) }
                else roads(layer, { Color.Blue })
            }
        }
        fun tap(y: Float) {
            scene.sendPointerEvent(PointerEventType.Press, Offset(128f,y), type=PointerType.Touch)
            scene.sendPointerEvent(PointerEventType.Release, Offset(128f,y), type=PointerType.Touch)
        }
        try {
            scene.until("cached reduction") { layer.motion?.tracks?.active != null && layer.motion?.pan?.ready == true }
            assertEquals(Color.Blue.toArgb(), scene.pixels()[128*256+128])
            repeat(24) {
                hits.clear()
                tap(128f)
                clickable = true
                scene.until("restored on cycle $it") {
                    layer.motion!!.tracks!!.active == null && layer.motion!!.pan!!.ready &&
                        scene.pixels()[133*256+128] == Color.Blue.toArgb()
                }
                tap(134f)
                tap(128f)
                assertEquals(listOf(-1,0,-1), hits)
                clickable = false
                scene.until("passive again on cycle $it") {
                    layer.motion!!.tracks!!.active != null && layer.motion!!.pan!!.ready
                }
                assertEquals(Color.Blue.toArgb(), scene.pixels()[128*256+128])
            }
        } finally { scene.close() }
    }
}
