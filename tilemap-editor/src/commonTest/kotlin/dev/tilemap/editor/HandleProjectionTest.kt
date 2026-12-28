package dev.tilemap.editor

import androidx.compose.ui.geometry.Offset
import dev.tilemap.PixelPoint
import dev.tilemap.PixelSpace
import kotlin.random.Random
import kotlin.test.*

class HandleProjectionTest {
    private val view = Any()
    private val space = Any()
    private val first = Offset.Zero
    private val last = Offset(512f, 512f)
    private val center = Offset(256f, 256f)

    private fun path(a: Offset, b: Offset, c: Offset) =
        VertexPath("outer", listOf(a, b, c).mapIndexed { index, p -> Vertex("v/$index", p) })

    private fun VertexPath<Offset, Unit>.move(i: Int, point: Offset) =
        changed(i, vertices[i].copy(point = point), false)

    private fun project(
        path: VertexPath<Offset, Unit>, old: HandleProjection? = null,
        transform: (Offset) -> Offset? = { it }
    ) = handleProjection(path, old, view, space, first, last, center, transform)

    @Test fun outlineHasAnImmutableClosingPointAndKeepsOldRevisionsReadable() {
        val ring = path(first, Offset(400f, 0f), last)
        val cache = ClosedOutlineCache<Offset, Unit>()
        val closed = cache.points(ring)
        assertSame(closed, cache.points(ring))
        assertEquals(ring.points + first, closed)
        assertEquals(first, closed.listIterator(closed.size).previous())
        assertFailsWith<IndexOutOfBoundsException> { closed[-1] }
        assertFailsWith<IndexOutOfBoundsException> { closed[closed.size] }
        val shifted = ring.move(0, center)
        assertEquals(listOf(center, ring.points[1], last, center), cache.points(shifted))
        assertEquals(listOf(first, ring.points[1], last, first), closed)
        assertEquals(3, shifted.vertices.size)
        assertEquals("v/0", shifted.vertices.first().id)
    }

    @Test fun reuseRequiresAnExactPredecessorEvenWithIdenticalIds() {
        val start = path(Offset(50f, 50f), center, last)
        val a = start.move(0, Offset(100f, 100f))
        val b = a.move(2, Offset(200f, 200f))
        val fork = start.move(2, Offset(350f, 350f))
        assertEquals(0, a.movedIndexSince(start))
        assertEquals(2, b.movedIndexSince(a))
        assertEquals(-1, b.movedIndexSince(start))
        assertEquals(-1, b.movedIndexSince(fork))
        assertEquals(-1, b.movedIndexSince(VertexPath(a.id, a.vertices)))
        assertEquals(2, b.indexOfVertex("v/2"))
        assertEquals(1, b.indexOfVertex("v/1"))
        assertEquals(-1, b.indexOfVertex("gone"))
        val original = project(start)
        val saved = original.screen.copyOf()
        assertSame(original, project(start, original) { error("same path") })
        var calls = 0
        val next = project(b, original) { calls++; it }
        assertEquals(2, calls)
        assertContentEquals(project(b).screen, next.screen)
        assertContentEquals(project(b).screen, project(b, project(fork)).screen)
        assertContentEquals(saved, original.screen)
        val added = b.changed(1, Vertex("extra", Offset(201f, 340f)), true)
        val deleted = added.changed(2, null, false)
        assertEquals(-1, added.movedIndexSince(b))
        assertEquals(-1, deleted.movedIndexSince(added))
        assertContentEquals(project(deleted).screen, project(deleted, project(added, next)).screen)
        val cache = ClosedOutlineCache<Offset, Unit>()
        for (path in listOf(start, b, fork, a, b, added, deleted)) {
            assertEquals(path.points + path.points.first(), cache.points(path))
        }
    }

    @Test fun cameraSpaceAndBoundsIndependentlyInvalidateTheScreenProjection() {
        val original = path(first, center, last)
        val moved = original.move(1, Offset(301f, 300f))
        val cached = project(original)
        fun check(v: Any = view, s: Any = space, a: Offset = first, b: Offset = last, c: Offset = center) {
            var calls = 0
            val next = handleProjection(moved, cached, v, s, a, b, c) {
                calls++
                it + Offset(2f, 3f)
            }
            assertEquals(moved.vertices.size, calls)
            assertEquals(2f, next.screen[0])
            assertEquals(3f, next.screen[1])
        }
        check(v = Any())
        check(s = Any())
        check(a = Offset(0f, 50f))
        check(b = Offset(460f, 512f))
        check(c = Offset(300f, 256f))
    }

    @Test fun selectionTiesVisibilityAndMissingProjectionsDoNotFreezeAfterAMove() {
        val a = path(Offset(255f, 256f), center, Offset(257f, 256f))
        val initial = project(a)
        assertEquals(1, initial.nearest)
        val b = a.move(1, Offset(-20f, -20f))
        val outside = project(b, initial)
        assertEquals(0, outside.nearest)
        val c = b.move(0, Offset(-30f, -30f))
        val missing = project(c, outside) { null }
        assertEquals(2, missing.nearest)
        val d = c.move(2, Offset(800f, 800f))
        assertEquals(-1, project(d, missing).nearest)
        fun selected(i: Int) = chooseHandles(initial.screen, false, 1, 48f, null, first, last, i, initial.nearest)
        assertEquals(listOf(HandleIndex(2)), selected(2))
        assertEquals(listOf(HandleIndex(0)), selected(0))
    }

    @Test fun movesUndoRedoAndHoleSwitchPreserveClosedOutlines() {
        val map = PixelSpace("plan", 512, 512, 2)
        fun square(start: Double, end: Double) = listOf(PixelPoint(start,start), PixelPoint(end,start),
            PixelPoint(end,end), PixelPoint(start,end))
        val model = GeometryEditor(EditGeometry.polygon(square(10.0, 500.0), listOf(square(100.0, 200.0))),
            polygonSpace = map)
        val outer = model.geometry.main
        val original = model.geometry.holes.single()
        val cache = ClosedOutlineCache<PixelPoint, Unit>()
        val initial = cache.points(original)
        val id = original.vertices.first().id
        assertEquals(EditResult.Applied, model.move(id, PixelPoint(90.0, 95.0)))
        val moved = model.geometry.holes.single()
        assertEquals(0, moved.movedIndexSince(original))
        assertEquals(-1, moved.movedIndexSince(outer))
        assertSame(outer, model.geometry.main)
        val updated = cache.points(moved)
        assertEquals(moved.points + moved.points.first(), updated)
        assertEquals(EditResult.Applied, model.undo())
        val restored = model.geometry.holes.single()
        assertEquals(0, restored.movedIndexSince(moved))
        assertEquals(initial, cache.points(restored))
        assertEquals(EditResult.Applied, model.redo())
        val reapplied = model.geometry.holes.single()
        assertEquals(0, reapplied.movedIndexSince(restored))
        assertEquals(updated, cache.points(reapplied))
        assertEquals(outer.points + outer.points.first(), cache.points(outer))
        assertEquals(updated, cache.points(reapplied))
    }

    @Test fun largeLayoutsMatchFullRecomputationForEveryEditedHandleAndMidpoint() {
        val random = Random(412)
        for (n in listOf(100, 1000, 10000)) {
            var path = VertexPath("line", List(n) { i ->
                Vertex("v/$i", Offset(i * 800f / n - 140f, 128f + (i % 20)))
            })
            var positions = project(path)
            repeat(40) { step ->
                val i = when (step % 5) {
                    0 -> 0
                    1 -> n - 1
                    2 -> positions.nearest.coerceAtLeast(0)
                    else -> random.nextInt(n)
                }
                val next = path.move(i, Offset(random.nextFloat() * 800f - 140f, random.nextFloat() * 620f))
                val saved = positions.screen.copyOf()
                var calls = 0
                val changed = project(next, positions) { calls++; it }
                assertEquals(1, calls)
                assertNotSame(positions.screen, changed.screen)
                assertContentEquals(saved, positions.screen)
                val full = project(next)
                assertContentEquals(full.screen, changed.screen)
                assertEquals(full.nearest, changed.nearest)
                val closed = step % 2 == 0
                val limit = listOf(1, 7, 64)[step % 3]
                val selected = if (step % 3 == 0) -1 else i
                val edge = if (step % 4 == 0) null else 96f
                val expected = adaptiveHandles(n, closed, limit, 48f, edge, first, last, center, selected) {
                    next.vertices[it].point
                }
                val actual = chooseHandles(changed.screen, closed, limit, 48f, edge, first, last, selected, changed.nearest)
                assertEquals(expected, actual)
                path = next
                positions = changed
            }
        }
    }
}
