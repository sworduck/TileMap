@file:OptIn(dev.tilemap.spi.ExperimentalLineRendering::class)

package dev.tilemap

import androidx.compose.ui.unit.dp
import dev.tilemap.internal.scene.*
import dev.tilemap.spi.*
import kotlin.test.*

class PartialRouteTest {
    private val grid = TileGrid(2048, 2048, 256, 0..3)
    private class CountingSpace(override val grid: TileGrid) : MapSpace<UnitPoint> {
        override val id = "test"
        var visits = 0
        override fun project(point: UnitPoint) = point.also { visits++ }
        override fun unproject(point: UnitPoint) = point
    }

    @Test fun onlyNewCoordinatesNeedProjectionIncludingClosureAndDeletion() {
        val space = CountingSpace(grid)
        var cache: ProjectionCache? = null
        val source = List(10_000) { UnitPoint(it / 10_000.0, .2) }
        fun check(points: List<UnitPoint>, expected: Int) {
            val next = ProjectionCache()
            space.visits = 0
            val projected = next.project("track", space, points, cache)
            assertEquals(expected, space.visits)
            assertEquals(points, projected)
            cache = next
        }
        check(source, source.size)
        val moved = source.toMutableList().apply { set(5000, UnitPoint(.5, .8)) }
        check(moved, 1)
        check(moved.toList(), 0)
        check(moved.toMutableList().apply { add(5000, UnitPoint(.5, .4)) }, 1)
        check(moved, 0)
        check(source, 1)
        check(source + source.first(), 1)
        val closing = UnitPoint(.001, .1)
        check(listOf(closing) + source.drop(1) + closing, 1)
        check(source + source.first(), 1)
    }

    @Test fun rejectNewAntimeridianEdgesEvenWhenEveryRemainingPointIsReused() {
        val space = WebMercatorSpace()
        val points = List(1500) { GeoPoint(0.0, when {
            it < 750 -> -160.0
            it == 750 -> 0.0
            else -> 160.0
        }) }
        val old = ProjectionCache()
        old.project("track", space, points, null)
        for (change in listOf(
            points.toMutableList().apply { removeAt(750) },
            points.toMutableList().apply { set(750, GeoPoint(0.0, -140.0)) },
            points.toMutableList().apply { add(751, GeoPoint(0.0, -125.0)) }
        )) assertFailsWith<IllegalArgumentException> {
            ProjectionCache().project("track", space, change, old)
        }
        val ring = List(1500) { GeoPoint(0.0, if (it == 1498) 160.0 else 0.0) }
        old.project("ring", space, ring, null)
        val moved = ring.toMutableList().apply { this[0] = GeoPoint(0.0, -160.0); this[lastIndex] = this[0] }
        assertFailsWith<IllegalArgumentException> { ProjectionCache().project("ring", space, moved, old) }
    }

    @Test fun customRendererAndEngineReceiveOnlyVisibleFragments() {
        val space = CountingSpace(grid)
        val points = List(8) { UnitPoint(it / 8.0, .5) }
        for (gap in listOf(0..0, 2..3, 6..6, 0..6)) {
            val expected = listOf(points.take(gap.first + 1), points.drop(gap.last + 1)).filter { it.size > 1 }
            val engine = buildScene(space, TileMapStyle()) { polylineWithGap("track", points, gap) }
            assertEquals(expected, engine.values.map { (it as LineSpec).points })
            val layers = SceneLayers()
            buildScene(space, TileMapStyle(), layers = layers) {
                useLineCanvas()
                polylineWithGap("track", points, gap, width = 5.dp)
                useLineRenderer { error("not drawn") }
                withLineHitIndex(LineHitIndex { _, _ -> false }) { polyline("road", points) }
            }
            val batch = assertNotNull(layers.batch)
            assertEquals(expected, batch.strokes.dropLast(1).map { it.points })
            assertEquals(expected.size, batch.groups.single().start)
            assertEquals("road", batch.strokes.last().id)
        }
        for (gap in listOf(-1..1, 1..0, 6..7)) assertFailsWith<IllegalArgumentException> {
            buildScene(space, TileMapStyle()) { polylineWithGap("x", points, gap) }
        }
    }
}
