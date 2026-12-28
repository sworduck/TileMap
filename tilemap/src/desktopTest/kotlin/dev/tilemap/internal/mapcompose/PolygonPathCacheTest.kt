package dev.tilemap.internal.mapcompose

import androidx.compose.ui.graphics.PathFillType
import dev.tilemap.internal.scene.PolygonRegion
import dev.tilemap.internal.scene.Rings
import kotlin.test.*

class PolygonPathCacheTest {
    private fun square(x: Double = 0.0, size: Double = .25) =
        doubleArrayOf(x, x, x + size, x, x + size, x + size, x, x + size)
    private fun polygon(vararg rings: DoubleArray) = PolygonRegion(Rings(rings.toList()))

    private fun PolygonPathCache.pan(x: Double = 10.0, y: Double = 12.0) {
        beginFrame(1024.0, 512.0, x, y, settled = false)
    }

    @Test fun onlyPansReusePathsAndTheOffsetIsAbsolute() {
        val cache = PolygonPathCache()
        val shape = polygon(square(), square(.05, .1))
        cache.pan()
        assertNull(cache.pathFor(shape))
        cache.endFrame()
        cache.pan(13.25)
        val original = assertNotNull(cache.pathFor(shape))
        assertEquals(PathFillType.EvenOdd, original.fillType)
        assertEquals(-13.25f, original.getBounds().left)
        assertEquals(116f, original.getBounds().bottom)
        cache.endFrame()
        for (i in 1..100) {
            cache.pan(13.25 + i / 4.0, 12.0 - i / 8.0)
            assertSame(original, cache.pathFor(shape))
            assertEquals(-i / 4f, cache.dx)
            assertEquals(i / 8f, cache.dy)
            cache.endFrame()
        }
        cache.beginFrame(1024.0, 512.0, 38.25, -.5, settled = true)
        assertNull(cache.pathFor(shape))
        cache.endFrame()
        cache.pan(14.0)
        assertNotSame(original, assertNotNull(cache.pathFor(shape)))
        cache.endFrame()
        for ((sx, sy) in listOf(1024.0 to 513.0, 1023.0 to 513.0, 2048.0 to 1024.0)) {
            cache.beginFrame(sx, sy, 12.0, 0.0, false)
            assertNull(cache.pathFor(shape))
            cache.endFrame()
        }
    }

    @Test fun pathLimitIsSharedAndInvisibleRegionsAreEvicted() {
        val cache = PolygonPathCache(maxPaths = 1)
        val a = polygon(square())
        val b = polygon(square(.1))
        cache.pan()
        cache.endFrame()
        cache.pan(11.0)
        val first = assertNotNull(cache.pathFor(a))
        assertSame(first, cache.pathFor(a))
        assertNull(cache.pathFor(b))
        cache.endFrame()
        cache.pan(12.0)
        assertNull(cache.pathFor(b))
        cache.endFrame()
        cache.pan(13.0)
        assertNotNull(cache.pathFor(b))
        cache.endFrame()
        cache.pan(14.0)
        cache.endFrame()
        cache.pan(15.0)
        assertNotSame(first, assertNotNull(cache.pathFor(a)))
    }

    @Test fun holeVerticesCountTowardsTheBudgetAndRingReplacementInvalidates() {
        val cache = PolygonPathCache(maxVertices = 8)
        cache.pan()
        cache.endFrame()
        cache.pan(11.0)
        assertNull(cache.pathFor(polygon(square(), square(.1, .02), square(.2, .01))))
        val original = assertNotNull(cache.pathFor(polygon(square(), square(.1, .02))))
        assertNull(cache.pathFor(polygon(square())))
        cache.endFrame()
        cache.pan(12.0)
        cache.endFrame()
        cache.pan(13.0)
        assertNotSame(original, assertNotNull(cache.pathFor(polygon(square(), square(.2, .01)))))
    }

    @Test fun subtractsWorldScrollBeforeFloatConversionAndSkipsHugeExtents() {
        val cache = PolygonPathCache()
        val world = 1_073_741_824.0
        val center = .875 * world
        val near = polygon(square(.875, 3.5 / world))
        cache.beginFrame(world, world, center, center, true)
        cache.endFrame()
        cache.beginFrame(world, world, center - .25, center + .125, false)
        val path = assertNotNull(cache.pathFor(near))
        assertEquals(.25f, path.getBounds().left)
        assertEquals(-.125f, path.getBounds().top)
        assertEquals(3.75f, path.getBounds().right)
        assertNull(cache.pathFor(polygon(square(.75))))
        cache.endFrame()
        cache.beginFrame(world, world, center - 5000, center, false)
        assertNull(cache.pathFor(near))
        cache.endFrame()
        cache.beginFrame(world, world, center - 5001, center, false)
        val rebased = assertNotNull(cache.pathFor(near))
        assertEquals(5001f, rebased.getBounds().left)
    }
}
