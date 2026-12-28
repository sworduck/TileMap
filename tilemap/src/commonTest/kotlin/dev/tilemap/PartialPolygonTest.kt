package dev.tilemap

import androidx.compose.runtime.mutableStateListOf
import dev.tilemap.internal.scene.*
import kotlin.random.Random
import kotlin.test.*

class PartialPolygonTest {
    private class CountedSpace(private val flip: Boolean = false) : MapSpace<UnitPoint> {
        override val id = "custom"
        override val grid = TileGrid(1024, 1024, 256, 0..2)
        var calls = 0
        override fun project(point: UnitPoint): UnitPoint {
            calls++
            return if (flip) UnitPoint(1.0 - point.x, point.y) else point
        }
        override fun unproject(point: UnitPoint) = if (flip) UnitPoint(1.0 - point.x, point.y) else point
    }

    private val outer = listOf(UnitPoint(.05, .05), UnitPoint(.95, .1), UnitPoint(.9, .9), UnitPoint(.1, .95))
    private val hole = listOf(UnitPoint(.3, .3), UnitPoint(.6, .3), UnitPoint(.6, .6), UnitPoint(.3, .6))

    private fun <T> List<T>.move(index: Int, value: T) = toMutableList().also { it[index] = value }

    private fun equalProjection(expected: ShapeGeometry?, actual: ShapeGeometry?) {
        if (expected == null) {
            assertNull(actual)
            return
        }
        val full = assertIs<PolygonRegion>(expected)
        val updated = assertIs<PolygonRegion>(actual)
        assertEquals(full.vertexCount, updated.vertexCount)
        assertEquals(full.path.coordinates.size, updated.path.coordinates.size)
        full.path.coordinates.forEachIndexed { i, ring -> assertContentEquals(ring, updated.path.coordinates[i]) }
        assertEquals(full.bounds.left, updated.bounds.left)
        assertEquals(full.bounds.right, updated.bounds.right)
        assertEquals(full.bounds.top, updated.bounds.top)
        assertEquals(full.bounds.bottom, updated.bounds.bottom)
    }

    @Test fun movesOnLargeRingAndHoleAreIsolatedFromTheCommittedVersion() {
        val space = CountedSpace()
        val points = List(9998) { UnitPoint(.1 + it / 12500.0, .1) } + outer.takeLast(2)
        val source = PolygonInput(points, listOf(hole))
        val cache = ProjectionCache()
        val first = cache.shape("p", source, space, null) as PolygonRegion
        assertEquals(10004, space.calls)
        val saved = first.path.coordinates.map { it.copyOf() }
        for (index in listOf(0, 5000, points.lastIndex)) {
            val next = source.copy(outer = points.move(index, UnitPoint(.5, .02)))
            space.calls = 0
            val result = ProjectionCache().shape("p", next, space, cache) as PolygonRegion
            assertEquals(1, space.calls)
            assertSame(first.path.coordinates[1], result.path.coordinates[1])
            assertNotSame(first.path.coordinates[0], result.path.coordinates[0])
            equalProjection(next.project(space), result)
        }
        val changedHole = source.copy(holes = listOf(hole.move(2, UnitPoint(.65, .65))))
        space.calls = 0
        val second = ProjectionCache().shape("p", changedHole, space, cache) as PolygonRegion
        assertEquals(1, space.calls)
        assertSame(first.path.coordinates[0], second.path.coordinates[0])
        assertNotSame(first.path.coordinates[1], second.path.coordinates[1])
        saved.forEachIndexed { i, ring -> assertContentEquals(ring, first.path.coordinates[i]) }
        equalProjection(changedHole.project(space), second)
    }

    @Test fun explicitClosureTopologyChangesAndSkippedRevisions() {
        val space = CountedSpace()
        var cache: ProjectionCache? = null
        fun step(points: List<UnitPoint>, visits: Int, holes: List<List<UnitPoint>> = listOf(hole)): PolygonRegion {
            val input = PolygonInput(points, holes)
            val next = ProjectionCache()
            space.calls = 0
            val actual = next.shape("p", input, space, cache) as PolygonRegion
            assertEquals(visits, space.calls)
            equalProjection(input.project(space), actual)
            cache = next
            return actual
        }
        val first = step(outer, 8)
        assertSame(first, step(outer.toList() + outer.first(), 0))
        val moved = outer.move(0, UnitPoint(.02, .02))
        step(moved + moved.first(), 1)
        step(outer + outer.first(), 1)
        step(moved + outer.first(), 5)
        step(moved, 4)
        step(moved.move(1, UnitPoint(.97, .12)).move(3, UnitPoint(.2, .96)), 4)
        step(moved, 4)
        step(moved, 4, emptyList())
        step(moved, 8)
        step(moved, 5, listOf(hole + UnitPoint(.27, .4)))
    }

    @Test fun sourceSwitchAndObjectReplacementDoNotLeakCoordinates() {
        val a = CountedSpace()
        val b = CountedSpace(flip = true)
        val p = PolygonInput(outer, listOf(hole))
        val old = ProjectionCache()
        old.shape("p", p, a, null)
        val other = ProjectionCache().shape("p", p, b, old)
        assertEquals(8, b.calls)
        equalProjection(p.project(b), other)
        val pixel = PixelSpace("plan", 100, 100, 1)
        val circle = ProjectionCache()
        assertIs<PixelDisk>(circle.shape("p", ImageCircle(PixelPoint(20.0, 30.0), 1.0), pixel, old))
        val input = PolygonInput(outer.map { pixel.unproject(it) }, emptyList())
        equalProjection(input.project(pixel), ProjectionCache().shape("p", input, pixel, circle))
        assertFailsWith<IllegalArgumentException> {
            val initial = ProjectionCache()
            initial.shape("p", input, pixel, null)
            ProjectionCache().shape("p", input.copy(outer = input.outer.move(2, PixelPoint(150.0, 90.0))), pixel, initial)
        }
    }

    @Test fun collapsedDraftInvalidHoleAndRecovery() {
        val space = CountedSpace()
        val tri = outer.take(3)
        val cache = ProjectionCache()
        val initial = PolygonInput(tri, listOf(hole.take(3)))
        val valid = cache.shape("p", initial, space, null)
        val hidden = ProjectionCache()
        assertNull(hidden.shape("p", initial.copy(outer = tri.move(1, tri.first())), space, cache))
        equalProjection(valid, ProjectionCache().shape("p", initial, space, hidden))
        assertFailsWith<IllegalArgumentException> {
            ProjectionCache().shape("p", initial.copy(holes = listOf(listOf(hole[0],hole[0],hole[2]))), space, cache)
        }
        assertSame(valid, ProjectionCache().shape("p", initial, space, cache))
    }

    @Test fun mercatorChecksBothSeamsOfChangedEdgeAndClippedDuplicates() {
        val geo = WebMercatorSpace()
        val points = listOf(GeoPoint(5.0, 160.0), GeoPoint(0.0, 0.0), GeoPoint(20.0, 0.0))
        val old = ProjectionCache()
        old.shape("p", PolygonInput(points, emptyList()), geo, null)
        for (i in 1..2) assertFailsWith<IllegalArgumentException> {
            val next = points.move(i, GeoPoint(20.0, -160.0))
            ProjectionCache().shape("p", PolygonInput(next, emptyList()), geo, old)
        }
        val clipped = listOf(GeoPoint(89.0, 0.0), GeoPoint(80.0, 1.0), GeoPoint(70.0, 0.0))
        val previous = ProjectionCache()
        previous.shape("p", PolygonInput(clipped, emptyList()), geo, null)
        val proposal = PolygonInput(clipped.move(1, GeoPoint(88.0, 0.0)), emptyList())
        assertNull(ProjectionCache().shape("p", proposal, geo, previous))
    }

    @Test fun snapshotListsAndPreviewUseTheSameAcceptedGeometry() {
        val space = CountedSpace()
        val boundary = mutableStateListOf<UnitPoint>().also { it.addAll(outer) }
        val inner = mutableStateListOf<UnitPoint>().also { it.addAll(hole) }
        var previous: ProjectionCache? = null
        fun draw(dynamic: Boolean): ShapeSpec {
            val cache = ProjectionCache()
            val layers = SceneLayers()
            space.calls = 0
            buildScene(space, TileMapStyle(), previous, cache, layers) {
                if (dynamic) polygonWithPreview("p", boundary, listOf(inner)) {
                    PolygonVertexPreview(0, UnitPoint(.04, .04))
                } else polygon("p", boundary, listOf(inner))
            }
            previous = cache
            return layers.shapes.single()
        }
        val initial = draw(false)
        assertEquals(8, space.calls)
        assertSame(initial.geometry, draw(true).geometry)
        assertEquals(0, space.calls)
        inner[1] = UnitPoint(.67, .27)
        val changed = draw(true)
        assertEquals(1, space.calls)
        assertEquals(UnitPoint(.04, .04), changed.preview?.invoke()?.position)
        equalProjection(PolygonInput(outer, listOf(hole)).project(space), initial.geometry)
        assertSame(changed.geometry, draw(false).geometry)
        boundary[0] = UnitPoint(.07, .08)
        val final = draw(false)
        assertEquals(1, space.calls)
        equalProjection(PolygonInput(boundary.toList(), listOf(inner.toList())).project(space), final.geometry)
    }

    @Test fun mixedEditsMatchFreshMercatorProjectionIncludingBounds() {
        val space = WebMercatorSpace()
        val random = Random(17)
        fun point() = GeoPoint(random.nextDouble(-90.0, 90.0), random.nextDouble(-80.0, 80.0))
        var rings = List(3) { List(36) { point() } }
        var cache: ProjectionCache? = null
        repeat(300) { turn ->
            val r = random.nextInt(rings.size)
            val list = rings[r].toMutableList()
            val index = random.nextInt(list.size)
            when (turn % 7) {
                0 -> list.add(index, point())
                1 -> list.removeAt(index)
                2 -> { list[0] = point(); list[list.lastIndex] = point() }
                3 -> list.reverse()
                else -> list[index] = point()
            }
            rings = rings.move(r, list)
            val sequences = rings.map { if (random.nextBoolean()) it + it.first() else it }
            val p = PolygonInput(sequences.first(), sequences.drop(1))
            val next = ProjectionCache()
            equalProjection(p.project(space), next.shape("p", p, space, cache))
            cache = next
        }
    }
}
