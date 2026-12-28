package dev.tilemap.roads

import dev.tilemap.*
import kotlin.random.Random
import kotlin.test.*

class RoadIndexTest {
    private val space = PixelSpace("plan",10000,2000,6)
    private fun box(x: Double,y: Double,r: Double) =
        Bounds(UnitPoint(x-r,y-r),UnitPoint(x+r,y+r))

    @Test fun matchesFullBoundsScanIncludingSpanningLinesAndContacts() {
        val random = Random(751)
        val shapes = List(10000) { id ->
            val x=random.nextDouble(0.0,9900.0)
            val y=random.nextDouble(0.0,1900.0)
            when (id) {
                0 -> listOf(PixelPoint(0.0,1000.0),PixelPoint(10000.0,1000.0))
                1 -> listOf(PixelPoint(0.0,200.0),PixelPoint(4000.0,800.0))
                2 -> emptyList()
                3 -> listOf(PixelPoint(x,y))
                else -> listOf(PixelPoint(x,y),PixelPoint(x+100.0,y+100.0))
            }
        }
        val input = RoadInput(shapes.indices.toList(),Int::toString) { shapes[it] }
        val index = RoadIndex(space,input)
        val areas = shapes.map { path -> if (path.size<2) null else {
            val b=checkNotNull(space.routeBounds(path))
            Bounds(space.project(b.topLeft),space.project(b.bottomRight))
        } }
        assertEquals(listOf("0","1"),index.select(box(.5,.5,.1)).take(2).map { it.id })
        repeat(80) {
            val window = box(random.nextDouble(.1,.9),random.nextDouble(.1,.9),random.nextDouble(.002,.1))
            val expected = areas.indices.filter { j ->
                val b=areas[j] ?: return@filter false
                b.topLeft.x <= window.bottomRight.x && b.bottomRight.x >= window.topLeft.x &&
                    b.topLeft.y <= window.bottomRight.y && b.bottomRight.y >= window.topLeft.y
            }
            assertEquals(expected,index.select(window).map { it.item })
        }
    }

    @Test fun keepBufferDuringPanAndShrinkAfterZoomIn() {
        val retained = box(.5,.5,.2)
        assertSame(retained,RoadWindow(box(.52,.5,.15),box(.52,.5,.2),box(.52,.5,.25)).retain(retained))
        for (x in listOf(.3,.8)) {
            val window=RoadWindow(box(x,.5,.1),box(x,.5,.15),box(x,.5,.2))
            assertEquals(window.expanded,window.retain(retained))
        }
        val small=RoadWindow(box(.5,.5,.02),box(.5,.5,.03),box(.5,.5,.04))
        assertEquals(small.expanded,small.retain(retained))
    }

    @Test fun duplicateIdsOutsideTheWindowAndInvalidAntimeridianAreRejected() {
        assertFailsWith<IllegalArgumentException> {
            RoadInput<PixelPoint,Int>(listOf(1,2), { "same" }) { emptyList() }
        }
        val input = RoadInput(listOf(0),Int::toString) { listOf(GeoPoint(0.0,179.0),GeoPoint(0.0,-179.0)) }
        assertFailsWith<IllegalArgumentException> { RoadIndex(WebMercatorSpace(),input) }
        val valid=RoadInput(listOf(0),Int::toString) { listOf(GeoPoint(0.0,-50.0),GeoPoint(0.0,50.0)) }
        val index=RoadIndex(WebMercatorSpace(),valid)
        assertEquals(1,index.select(box(.5,.5,.001)).size)
    }

    @Test fun cachedBandsRequireTheExactSameIdsPathsOrderAndModels() {
        class Street(val id: Int, val path: List<PixelPoint>)
        val items = List(1024) { i -> Street(i,listOf(PixelPoint(10.0,100.0),PixelPoint(30.0,150.0))) }
        fun input(rows:List<Street>) = RoadInput(rows,{ it.id.toString() },Street::path)
        val cache = RoadBandCache<PixelPoint,Street>()
        val idx = RoadIndex(space,input(items))
        cache.put(1,idx)
        assertSame(idx,cache.match(1,input(items.toList())))
        assertNull(cache.match(2,input(items)))
        assertNull(cache.match(1,input(items.reversed())))
        assertNull(cache.match(1,input(items.dropLast(1))))
        assertNull(cache.match(1,input(items.toMutableList().apply { set(17,Street(17,items[17].path)) })))
        assertNull(cache.match(1,RoadInput(items,{ "new"+it.id },Street::path)))
        assertNull(cache.match(1,RoadInput(items,{ it.id.toString() },{ it.path.toList() })))
        for (i in 2..4) cache.put(i,idx)
        assertNull(cache.match(1,input(items)))
        assertSame(idx,cache.match(4,input(items)))
        assertEquals(items,idx.select(box(.1,.1,.1)).map { it.item })
    }

    @Test fun cacheBoundsLimitTheNumberOfRowsAndDenseTracks() {
        val path=listOf(PixelPoint(1.0,1.0),PixelPoint(12.0,11.0))
        fun index(n:Int, geometry:List<PixelPoint> = path) =
            RoadIndex(space,RoadInput(List(n) { it },Int::toString) { geometry })
        val cache=RoadBandCache<PixelPoint,Int>()
        val small=index(511)
        cache.put(1,small)
        assertNull(cache.match(1,small.input))
        val a=index(10000)
        val b=index(10000)
        cache.put(2,a)
        cache.put(3,b)
        cache.put(2,a)
        val c=index(512)
        cache.put(4,c)
        assertSame(a,cache.match(2,a.input))
        assertNull(cache.match(3,b.input))
        assertSame(c,cache.match(4,c.input))
        val dense=index(512,List(100) { path[it%2] })
        cache.put(4,dense)
        assertNull(cache.match(4,dense.input))
        assertNull(cache.match(4,c.input))
    }
}
