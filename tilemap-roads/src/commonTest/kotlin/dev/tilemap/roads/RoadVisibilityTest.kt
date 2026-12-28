package dev.tilemap.roads

import androidx.compose.runtime.mutableStateOf
import dev.tilemap.ZoomRange
import kotlin.random.Random
import kotlin.test.*

class RoadVisibilityTest {
    private data class Entry(val id: Int, val range: ZoomRange, val revision: Int = 0)

    @Test fun binarySearchMatchesDirectFilteringIncludingSignedZeroAndReturn() {
        val random = Random(15)
        val rows = List(1000) {
            val start = random.nextInt(-8, 128) / 8.0
            Entry(it, ZoomRange(start, start + random.nextInt(1, 20) / 8.0))
        } + listOf(Entry(1000, ZoomRange(maxZoom = -0.0)), Entry(1001, ZoomRange(0.0)), Entry(1002, ZoomRange()))
        for (items in listOf(rows, RoadItems(rows))) {
            val bands = RoadBands.create(items, Entry::range, null)
            val stops = listOf(-2.0, -0.0, 0.0, 12.99, 13.0, 13.01, 13.125, 15.875, 30.0) +
                List(80) { random.nextDouble(-1.0, 20.0) }
            var prior: RoadSelection<Entry>? = null
            for (zoom in stops + stops.reversed()) {
                prior = bands.select(items, bands.band(zoom), prior)
                assertEquals(items.filter { zoom in it.range }, prior.items)
            }
        }
    }

    @Test fun oneReplacementTouchesOnlyOneOfTenThousandClassifications() {
        var reads = 0
        val visibleAt: (Entry) -> ZoomRange = { reads++; it.range }
        val initial = RoadItems(List(10_000) { Entry(it, ZoomRange((it % 2).toDouble())) })
        fun select(rows: RoadItems<Entry>, last: RoadSelection<Entry>? = null): RoadSelection<Entry> {
            val plan = RoadBands.create(rows, visibleAt, last)
            return plan.select(rows, plan.band(0.5), last)
        }
        val first = select(initial)
        assertEquals(5000, first.items.size)
        val hidden = initial.updated(9999, initial[9999].copy(revision = 1))
        val second = select(hidden, first)
        assertSame(first.items, second.items)
        val visible = hidden.updated(9998, hidden[9998].copy(revision = 2))
        val third = select(visible, second)
        assertEquals(2, third.items.last().revision)
        assertSame((second.items as RoadItems).version, (third.items as RoadItems).parent)
        assertEquals(10002, reads)
        val promoted = visible.updated(9999, visible[9999].copy(range = ZoomRange()))
        val fourth = select(promoted, third)
        assertEquals(5001, fourth.items.size)
        assertEquals(9999, fourth.items.last().id)
        assertEquals(10003, reads)
        assertEquals(first.items, select(initial, fourth).items)
        assertEquals(20003, reads)
    }

    @Test fun snapshotBackedSelectorsNeverReuseAnOutdatedBand() {
        val start = mutableStateOf(1.0)
        val first = RoadItems(listOf(1, 2, 3))
        val selector: (Int) -> ZoomRange = { ZoomRange(start.value) }
        val plan = RoadBands.create(first, selector, null)
        val hidden = plan.select(first, plan.band(0.5), null)
        assertTrue(hidden.items.isEmpty())
        start.value = 0.0
        val next = first.updated(2, 4)
        val fresh = RoadBands.create(next, selector, hidden)
        assertEquals(listOf(1, 2, 4), fresh.select(next, fresh.band(0.5), hidden).items)
    }

    @Test fun interleavedBandsReuseOnlyUnchangedModelsAndKeepFreshOrdinals() {
        val rows = List(10000) { Entry(it, ZoomRange((it % 10).toDouble())) }
        var reads = 0
        val key: (Entry) -> String = { reads++; it.id.toString() }
        val points: (Entry) -> List<Int> = { listOf(it.revision, it.id) }
        var input: RoadInput<Int, Entry>? = null
        val bands = RoadBands.create(rows, Entry::range, null)
        for ((zoom, added) in listOf(0 to 1000, 3 to 3000, 9 to 6000, 3 to 0, 0 to 0)) {
            val visible = bands.select(rows, bands.band(zoom.toDouble()), null)
            val before = reads
            val current = RoadInput(visible.items, key, points, input, visible.sourceIndices)
            assertEquals(added, reads - before)
            visible.items.forEachIndexed { i, item ->
                assertSame(item, current.records[i].item)
                assertEquals(i, current.position(item.id.toString()))
            }
            input = current
        }
        // A new dataset with the same number of eligible rows and a different order.
        val reversed = rows.reversed()
        val other = RoadBands.create(reversed, Entry::range, null)
        val visible = other.select(reversed, other.band(0.0), null)
        val last = RoadInput(visible.items, key, points, input, visible.sourceIndices)
        assertEquals(0, last.position("9990"))
        assertEquals(999, last.position("0"))
        assertEquals(9990, last.records.first().item.id)
    }

    @Test fun sameSizeBandReplacementDoesNotReuseAnObsoleteLookup() {
        val rows = listOf(Entry(0, ZoomRange(maxZoom = 1.0)), Entry(1, ZoomRange()), Entry(2, ZoomRange(1.0)))
        val plan = RoadBands.create(rows, Entry::range, null)
        val key: (Entry) -> String = { it.id.toString() }
        val points: (Entry) -> List<Int> = { listOf(0, it.id) }
        val a = plan.select(rows, plan.band(0.0), null)
        val b = plan.select(rows, plan.band(1.0), a)
        val old = RoadInput(a.items, key, points, null, a.sourceIndices)
        val current = RoadInput(b.items, key, points, old, b.sourceIndices)
        assertSame(old.records[1], current.records[0])
        assertNull(current.position("0"))
        assertEquals(0, current.position("1"))
        assertEquals(1, current.position("2"))
    }
}
