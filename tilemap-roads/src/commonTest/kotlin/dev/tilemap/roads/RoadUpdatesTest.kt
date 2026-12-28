package dev.tilemap.roads

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import dev.tilemap.*
import kotlin.random.Random
import kotlin.test.*

class RoadUpdatesTest {
    private class Street(val id: String, val path: List<PixelPoint>)
    private fun street(i: Int, x: Double = i.toDouble()) = Street("s$i",
        listOf(PixelPoint(x, 32.0), PixelPoint(x + .5, 64.0)))
    private val base = PixelSpace("one", 10000, 100, 7)
    private val world = Bounds(UnitPoint(0.0, 0.0), UnitPoint(1.0, 1.0))
    private var projections = 0
    private val space = object : MapSpace<PixelPoint> by base {
        override fun project(point: PixelPoint): UnitPoint {
            projections++
            return base.project(point)
        }
    }
    private var keys = 0
    private var paths = 0
    private val key: (Street) -> String = { keys++; it.id }
    private val path: (Street) -> List<PixelPoint> = { paths++; it.path }

    @Test fun singleChangeDoesNotReadOrProjectTheOther9999Streets() {
        val original = List(10000) { street(it) }
        val first = RoadInput(original, key, path)
        val tree = RoadIndex(space, first)
        val visible = tree.select(world)
        assertEquals(20000, projections)
        val moved = original.toMutableList().apply { this[8000] = street(8000, 5.0) }
        val update = RoadInput(moved, key, path, first)
        assertEquals(10001, keys)
        assertEquals(10001, paths)
        val interim = update.surviving(visible, first)
        assertEquals(9999, interim.size)
        assertSame(visible[8001], interim[8000])
        val next = RoadIndex(space, update, tree)
        assertEquals(20002, projections)
        val after = next.select(world)
        assertSame(visible[7999], after[7999])
        assertNotSame(visible[8000].geometry, after[8000].geometry)
        assertSame(visible[8001].projected, after[8001].projected)
        assertSame(moved[8000], after[8000].item)
        fun found(index: RoadIndex<PixelPoint,Street>, x: Double): List<Int> {
            val at = base.project(PixelPoint(x, 32.0))
            val result = mutableListOf<Int>()
            assertTrue(index.hits(index.select(world)).query(Bounds(at, at)) { i, _, _ -> result.add(i) })
            return result
        }
        assertEquals(listOf(5), found(tree, 5.0))
        assertEquals(listOf(5, 8000), found(next, 5.0))
        assertEquals(listOf(8000), found(tree, 8000.0))
        assertEquals(emptyList(), found(next, 8000.0))
    }

    @Test fun metadataChangesReuseGeometryButPickTheNewModelAndSpaceChangesReproject() {
        val items = List(200) { street(it) }
        val first = RoadInput(items, key, path)
        val tree = RoadIndex(space, first)
        val row = street(19)
        val changed = items.toMutableList().apply { this[19] = row }
        val input = RoadInput(changed, key, path, first)
        assertSame(row, input.surviving(tree.select(world), first)[19].item)
        val next = RoadIndex(space, input, tree)
        assertSame(row, next.select(world)[19].item)
        assertSame(tree.select(world)[19].projected, next.select(world)[19].projected)
        assertEquals(400, projections)
        val other = RoadIndex(PixelSpace("two", 20000, 100, 8), input, next)
        assertEquals(19.0 / 20000, other.select(world)[19].projected.first().x)
        val reverse = RoadInput(changed.reversed(), key, path, input)
        val reordered = RoadIndex(space, reverse, next)
        assertEquals(400, projections)
        assertSame(row, reordered.select(world)[180].item)
    }

    @Test fun snapshotSelectorsKeepTheirReadsAndDuplicateUpdatesAreRejected() {
        val paths = mutableStateListOf(PixelPoint(55.0, 2.0), PixelPoint(60.0, 4.0))
        val label = mutableStateOf("first")
        val items = listOf(Street("st", paths))
        val dynamic: (Street) -> String = { label.value }
        val initial = RoadInput(items, dynamic, path)
        paths[0] = PixelPoint(12.0, 5.0)
        label.value = "second"
        val updated = RoadInput(items, dynamic, path, initial)
        assertEquals("first", initial.records.single().id)
        assertEquals(55.0, initial.records.single().path.first().x)
        assertEquals("second", updated.records.single().id)
        assertEquals(12.0, updated.records.single().path.first().x)
        val stable = RoadInput(listOf(street(1), street(2)), key, path)
        assertFailsWith<IllegalArgumentException> {
            RoadInput(listOf(stable.records.first().item, street(1)), key, path, stable)
        }
        val other = RoadInput(items, { "other" }, path, updated)
        assertEquals("other", other.records.single().id)
    }

    @Test fun refittedAndFreshTreesMatchAfterMovesHolesDeletesInsertsAndReorders() {
        val random = Random(412)
        var items = List(600) { street(it) }
        var input = RoadInput(items, key, path)
        var tree = RoadIndex(base, input)
        repeat(70) { step ->
            items = items.toMutableList().apply {
                repeat(8) {
                    val i = random.nextInt(size)
                    val prev = get(i)
                    this[i] = Street(prev.id, street(0, random.nextDouble(0.0, 9998.0)).path)
                }
                when (step) {
                    7 -> this[3] = Street("s3", emptyList())
                    8 -> this[3] = street(3)
                    10 -> removeAt(200)
                    11 -> add(12, street(200))
                    20 -> reverse()
                }
            }
            input = RoadInput(items, key, path, input)
            tree = RoadIndex(base, input, tree)
            val fresh = RoadIndex(base, input)
            repeat(6) {
                val x = random.nextDouble(0.0, .99)
                val bounds = Bounds(UnitPoint(x, .25), UnitPoint(x+.01, .75))
                assertEquals(fresh.select(bounds).map { it.id }, tree.select(bounds).map { it.id })
                val expected = tree.select(world).indices.filter { tree.select(world)[it].bounds.intersects(bounds) }
                val got = mutableListOf<Int>()
                if (tree.hits(tree.select(world)).query(bounds) { i, _, _ -> got.add(i) }) {
                    assertEquals(expected, got)
                } else assertTrue(got.isEmpty())
            }
        }
    }

    @Test fun versionedItemsSharePagesAndOnlyPatchTheExactPredecessor() {
        val original = List(10000) { street(it) }
        val items = RoadItems(original)
        val initial = RoadInput(items, key, path)
        val visible = RoadIndex(base, initial).select(world)
        val edited = items.updated(128, street(128, 1.0))
        val input = RoadInput(edited, key, path, initial)
        val survivors = input.surviving(visible, initial)
        assertEquals(9999, survivors.size)
        assertEquals(129, survivors[128].ordinal)
        assertEquals(10001, paths)
        assertSame(initial.records[129], input.records[129])
        assertSame(items[128], original[128])
        assertNotEquals(items, edited)
        assertNotEquals(edited, items)
        assertEquals<List<Street>>(original, items)
        assertEquals(original.hashCode(), items.hashCode())
        assertSame(items, items.updated(1, items[1]))
        val next = edited.updated(9999, street(9999, 2.0))
        val latest = RoadInput(next, key, path, input)
        assertEquals(10002, paths)
        val pending = latest.surviving(visible, initial)
        assertEquals(9998, pending.size)
        assertFalse(pending.any { it.ordinal == 128 || it.ordinal == 9999 })
        val changed = items.updated(129, street(129))
        val metadata = RoadInput(changed, key, path, initial)
        assertSame(changed[129], metadata.surviving(visible, initial)[129].item)
        assertFailsWith<IllegalArgumentException> {
            RoadInput(items.updated(4, street(3)), key, path, initial)
        }
        assertFailsWith<IndexOutOfBoundsException> { items.updated(10000, street(1)) }
        assertTrue(RoadItems(emptyList<Street>()).isEmpty())
    }
}
