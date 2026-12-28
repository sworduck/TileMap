package dev.tilemap.roads

import dev.tilemap.*
import kotlin.random.Random
import kotlin.test.*

class RoadHitsTest {
    private val space = PixelSpace("test", 16384, 4096, 7)
    private val world = Bounds(UnitPoint(0.0, 0.0), UnitPoint(1.0, 1.0))
    private fun index(paths: List<List<PixelPoint>>) = RoadIndex(space,
        RoadInput(paths.indices.toList(), Int::toString) { paths[it] })

    @Test fun fragmentsCoverEachSegmentOnceIncludingBoundaryAndReversedLegs() {
        for (size in listOf(33, 64, 65, 97, 2000)) {
            val path = List(size + 1) { n ->
                val x = if (n == 64) 63 else n
                PixelPoint(2.0*x, 1500.0)
            }
            val tree = index(listOf(path + path.reversed()))
            val hits = tree.hits(tree.select(world))
            for (at in listOf(0, 32, 33, size)) {
                val target = space.project(path[at])
                val segments = mutableListOf<Int>()
                assertTrue(hits.query(Bounds(target,target)) { line, start, end ->
                    assertEquals(0,line)
                    segments.addAll(start until end)
                })
                assertEquals(segments.distinct().sorted(), segments)
                for (i in listOf(at-1,at,2*size-at,2*size+1-at)) {
                    if (i in 0 until 2*size+1) assertTrue(i in segments, "missing segment $i")
                }
                if (size == 2000) assertTrue(segments.size <= 128)
            }
        }
    }

    @Test fun selectedOrderAndPruningSurviveHolesAndRemovedIds() {
        val random = Random(991)
        val paths = List(5000) { i ->
            if (i % 11 == 0) emptyList() else {
                val x = random.nextDouble(0.0, 16300.0)
                val y = random.nextDouble(0.0, 4000.0)
                listOf(PixelPoint(x,y), PixelPoint(x+20, y+40))
            }
        }
        val tree = index(paths)
        val visible = tree.select(Bounds(UnitPoint(.1,.2),UnitPoint(.8,.9))).filter { it.ordinal % 3 != 0 }
        val hits = tree.hits(visible)
        repeat(250) { i ->
            val p = if (i % 2 == 0) space.project(visible.random(random).points.last())
                else UnitPoint(random.nextDouble(),random.nextDouble())
            val area = Bounds(UnitPoint(maxOf(0.0,p.x-.01),maxOf(0.0,p.y-.025)),
                UnitPoint(minOf(1.0,p.x+.01),minOf(1.0,p.y+.025)))
            val expected = visible.indices.filter { visible[it].bounds.intersects(area) }
            val candidates = mutableListOf<Int>()
            assertTrue(hits.query(area) { id, from, end ->
                assertEquals(0,from)
                assertEquals(1,end)
                candidates.add(id)
            })
            assertEquals(expected,candidates)
        }
    }

    @Test fun denseSmallAndWorldQueriesFallbackBeforeEmittingAnything() {
        val line = listOf(PixelPoint(0.0,0.0), PixelPoint(16384.0,4096.0))
        for (n in listOf(1, 64, 65, 5000)) {
            val tree = index(List(n) { line })
            val hits = tree.hits(tree.select(world))
            val point = UnitPoint(.5,.5)
            for (area in listOf(world, Bounds(point,point))) {
                assertFalse(hits.query(area) { _,_,_ -> fail("Partial scan") })
            }
        }
    }

    @Test fun longInputChecksForCancellationDuringProjection() {
        val input = RoadInput(listOf(1),Int::toString) { List(100000) { PixelPoint(1.0,1.0) } }
        var checks = 0
        assertFailsWith<kotlinx.coroutines.CancellationException> {
            RoadIndex(space,input) { if (++checks == 4) throw kotlinx.coroutines.CancellationException("replaced") }
        }
        assertEquals(4, checks)
    }

    @Test fun sparseQueryRejectsFarPointsAndKeepsMapEdge() {
        val tree = index(List(1024) { i ->
            listOf(PixelPoint(16.0*i,0.0),PixelPoint(16.0*i,4096.0))
        })
        val hits = tree.hits(tree.select(world))
        val zero = UnitPoint(0.0,0.0)
        val found = mutableListOf<Int>()
        assertTrue(hits.query(Bounds(zero,zero)) { line,_,_ -> found.add(line) })
        assertEquals(listOf(0),found)
        val one = UnitPoint(1.0,1.0)
        assertTrue(hits.query(Bounds(one,one)) { _,_,_ -> fail("Unexpected line") })
    }
}
