@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, dev.tilemap.spi.ExperimentalLineRendering::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package dev.tilemap.roads

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.spi.*
import kotlinx.coroutines.*
import kotlin.test.*

class RoadSegmentsTest {
    private val source = TileSource("segments", PixelSpace("segments",1024,1024,3)) { null }
    private val center = PixelPoint(512.0,512.0)
    private val plane = LocalPlane(source.space.grid,512.0,512.0,1.0,8192.0)
    private fun pair(i:Int) = listOf(PixelPoint(490.0,500.0+i),PixelPoint(500.5,510.25+i))

    // Capture ordinary public SPI strokes. The planner is common, the actual writer is Android-only.
    private suspend fun capture(expected:Int, block: MapScope<PixelPoint>.() -> Unit): List<LineStroke> {
        var captured = emptyList<LineStroke>()
        val factory = { LineBatchRenderer { strokes,_,_,_,_ -> captured = strokes } }
        val scene = ImageComposeScene(256,256,Density(1f),coroutineContext=Dispatchers.Main) {
            val state = rememberTileMapState(center,2.0)
            TileMap(source,state=state) {
                useLineRenderer(factory)
                block()
            }
        }
        return try {
            withTimeout(5000) {
                while (captured.size != expected) {
                    scene.render(System.nanoTime()).close()
                    delay(10)
                }
            }
            captured
        } finally { scene.close() }
    }
    private val lookup = LineHitIndex { _,_ -> false }

    @Test fun orderedRunsAndCacheReuse() = runBlocking(Dispatchers.Main) {
        val first = SegmentGroup(null,3)
        val second = SegmentGroup(null,3)
        val lines = capture(17) {
            withLineHitIndex(lookup,first) {
                repeat(7) { i -> polyline("a$i",pair(i),Color.Blue,2.dp) }
                polyline("alpha",pair(7),Color.Blue.copy(alpha=.7f),2.dp)
                polyline("red",pair(8),Color.Red,2.dp)
                polyline("wide",pair(9),Color.Red,3.dp)
                polyline("bend",pair(10)+center,Color.Red,3.dp)
                polyline("end",pair(11),Color.Red,3.dp)
            }
            withLineHitIndex(lookup,second) {
                polyline("b0",pair(12),Color.Red,3.dp)
                polyline("b1",pair(13),Color.Red,3.dp)
                polyline("b2",pair(14),Color.Red,3.dp,1f)
            }
            polyline("ordinary1",pair(15),Color.Red,3.dp,1f)
            polyline("ordinary2",pair(16),Color.Red,3.dp,1f)
        }
        val batches = assertNotNull(segmentBatches(lines,plane,null,null))
        assertEquals(listOf(0,3,12),batches.indices.filter { batches[it]!=null })
        assertEquals(listOf(3,6,14),batches.filterNotNull().map { it.end })
        assertContentEquals(floatArrayOf(-22f,-12f,-11.5f,-1.75f),batches[0]!!.points.copyOf(4))
        val repeated = segmentBatches(lines.toList(),plane,lines,batches)!!
        assertSame(batches[0],repeated[0])
        val reordered = lines.toMutableList().apply { this[1]=lines[2] }
        val changed = segmentBatches(reordered,plane,lines,batches)!!
        assertNotSame(repeated[0],changed[0])
        assertSame(repeated[3],changed[3])
        assertFalse(batches[0]!!.canDraw(0,2,null))
        val other = LocalPlane(source.space.grid,500.0,513.0,2.0,8192.0)
        val moved = segmentBatches(lines,other,lines,null)!!
        assertContentEquals(floatArrayOf(-20f,-26f,1f,-5.5f),moved[0]!!.points.copyOf(4))
    }

    @Test fun translucentPacketsPreserveAlphaBoundariesAndOrder() = runBlocking(Dispatchers.Main) {
        val colors = listOf(.4f,.4f,.5f,.5f,.4f,.4f,.4f,.5f)
        val lines = capture(10) {
            withLineHitIndex(lookup,SegmentGroup(null,256)) {
                colors.forEachIndexed { i, a -> polyline("a$i",pair(i),Color.Blue.copy(alpha=a),2.dp) }
            }
            withLineHitIndex(lookup,SegmentGroup(null,0,DefaultPolylines)) {
                repeat(2) { i -> polyline("off$i",pair(i),Color.Red.copy(alpha=.2f),2.dp) }
            }
        }
        assertNull(segmentBatches(lines,plane,null,null,allowTranslucent=false))
        val batches = assertNotNull(segmentBatches(lines,plane,null,null,allowTranslucent=true))
        assertEquals(listOf(0,2,4),batches.indices.filter { batches[it]!=null })
        assertEquals(listOf(2,4,7),batches.filterNotNull().map { it.end })
    }

    @Test fun clippedOrCollapsedLegsUseOriginalPath() = runBlocking(Dispatchers.Main) {
        val lines = capture(2) {
            withLineHitIndex(lookup,SegmentGroup(null,256)) {
                polyline("left",pair(0),Color.Blue,2.dp)
                polyline("right",pair(1),Color.Blue,2.dp)
            }
        }
        val small = LocalPlane(source.space.grid,512.0,512.0,1.0,10.0)
        assertNull(segmentBatches(lines,small,null,null))
        val p = lines.first().points.first()
        assertFalse(plane.writeSegment(listOf(p,p),FloatArray(4),0))
        assertNull(segmentWriter)
    }

    @Test fun preferMotionGroupEvenWhenItStartsInsidePacket() = runBlocking(Dispatchers.Main) {
        val owner = RoadMotion(RoadGrouping(minRoads=8))
        val group = SegmentGroup(owner,256)
        val lines = capture(10) {
            withLineHitIndex(lookup,group) {
                repeat(10) { i -> polyline("m$i",pair(i),Color.Red,1.dp) }
            }
        }
        assertSame(owner,lines[0].roadOwner)
        val batch = segmentBatches(lines,plane,null,null)!![0]!!
        val motion = arrayOfNulls<MotionPath>(10)
        motion[3] = MotionPath(owner,9,Path())
        assertTrue(batch.canDraw(0,10,motion))
        owner.moving = true
        assertFalse(batch.canDraw(0,10,motion))
        assertTrue(batch.canDraw(0,10,null))
    }

    private class FakeRecording : PolylineRecording {
        var released = 0
        override fun release() { released++ }
        override fun draw(canvas: Canvas, width: Int, height: Int, stroke: Float, record: (Canvas) -> Unit) = false
    }

    @Test fun refreshOnlyDirtyBlocksAndReleaseRetiredRecordings() = runBlocking(Dispatchers.Main) {
        val group = SegmentGroup(null,0,PolylinePolicy(4,3))
        suspend fun scene(color: Color) = capture(9) {
            withLineHitIndex(lookup,group) {
                repeat(9) { i -> polyline("b$i",pair(i)+center,if (i == 4) color else Color.Blue,2.dp) }
            }
        }
        val created = mutableListOf<FakeRecording>()
        val cache = PolylineCache { FakeRecording().also { created.add(it) } }
        val lines = scene(Color.Blue)
        cache.update(lines,null)
        val first = cache.blocks!!
        assertEquals(listOf(3,6,9),first.filterNotNull().map { it.end })
        cache.update(lines.toList(),lines)
        assertEquals(3,created.size)
        val changed = lines.toMutableList().apply { this[4]=scene(Color.Red)[4] }
        cache.update(changed,lines)
        assertSame(first[0],cache.blocks!![0])
        assertNotSame(first[3],cache.blocks!![3])
        assertSame(first[6],cache.blocks!![6])
        assertEquals(listOf(0,1,0,0), created.map { it.released })
        val swapped = changed.toMutableList().apply { this[0]=changed[6]; this[6]=changed[0] }
        val centerBlock = cache.blocks!![3]
        cache.update(swapped,changed)
        assertSame(centerBlock,cache.blocks!![3])
        assertEquals(6,created.size)
        cache.update(swapped,null) // plane changed
        assertEquals(9,created.size)
        cache.update(swapped.take(3),swapped)
        assertNull(cache.blocks)
        cache.clear()
        assertTrue(created.all { it.released == 1 })
        assertNull(polylineRecorder)
    }

    @Test fun neverSplitTracksOrCrossStyleOwnerAndLayerBoundaries() = runBlocking(Dispatchers.Main) {
        val policy = PolylinePolicy(2,4)
        val group = SegmentGroup(null,256,policy)
        val lines = capture(14) {
            withLineHitIndex(lookup,group) {
                polyline("a",pair(0)+center,Color.Blue,2.dp)
                polyline("b",pair(1)+center,Color.Red.copy(alpha=.4f),2.dp)
                polyline("track",List(50001) { PixelPoint(400.0+it%230,500.0+it%4) },Color.Blue,2.dp)
                polyline("c",pair(2)+center,Color.Blue,2.dp)
                polyline("d",pair(3),Color.Blue,2.dp)
                polyline("e",pair(4)+center,Color.Blue,2.dp)
                polyline("f",pair(5)+center,Color.Blue,3.dp)
                polyline("g",pair(6)+center,Color.Blue,3.dp,1f)
            }
            withLineHitIndex(lookup,SegmentGroup(null,256,policy)) {
                polyline("isolated",pair(7)+center,Color.Blue,3.dp,1f)
            }
            withLineHitIndex(lookup,SegmentGroup(RoadMotion(RoadGrouping()),256,policy)) {
                repeat(2) { i -> polyline("motion$i",pair(i)+center,Color.Red,3.dp,1f) }
            }
            withLineHitIndex(lookup,SegmentGroup(null,256,null)) {
                repeat(2) { i -> polyline("off$i",pair(i)+center,Color.Red,3.dp,1f) }
            }
            polyline("plain",pair(3)+center,Color.Blue,3.dp,1f)
        }
        val cache = PolylineCache { FakeRecording() }
        cache.update(lines,null)
        assertEquals(listOf(2),cache.blocks!!.filterNotNull().map { it.end })
        cache.update(List(1000) { lines[2] },lines)
        assertNull(cache.blocks)
        cache.update(List(2000) { lines[0] },null)
        assertEquals(128,cache.blocks!!.count { it != null })
        cache.clear()
        assertNull(cache.blocks)
    }

    @Test fun legacyPathTextureFitsWithMarginsAndRetainsSeparateCrossings() {
        val grid = PixelSpace("wide",16384,16384,7).grid
        val local = roadPlane(null,grid,8192.0,8192.0,1.0,2010.0,10f,8192)
        assertSame(local,roadPlane(local,grid,8240.0,8192.0,1.0,2010.0,10f,8192))
        val path = local.path(listOf(UnitPoint(.01,.49),UnitPoint(.99,.49),
            UnitPoint(.99,.51),UnitPoint(.01,.51)))
        val bounds = path.getBounds()
        assertTrue(bounds.width in 4020f..8120f)
        assertEquals(-bounds.left,bounds.right)
        val measure = androidx.compose.ui.graphics.PathMeasure()
        measure.setPath(path,false)
        assertEquals(bounds.width,measure.length,0.02f)
        val zoomed = roadPlane(local,grid,8192.0,8192.0,.25,2010.0,10f,8192)
        assertNotSame(local,zoomed)
        assertTrue(zoomed.covers(grid,8192.0,8192.0,.25,2010.0))
        val tight = roadPlane(null,grid,8192.0,8192.0,1.0,5100.0,24f,4096)
        assertTrue(tight.covers(grid,8192.0,8192.0,1.0,5100.0))
        assertTrue(tight.edge * 2 + 6 * 24 * tight.scale < 4096)
        assertEquals(8192.0, roadPlane(null,grid,8192.0,8192.0,1.0,2010.0,10f,0).edge)
    }
}
