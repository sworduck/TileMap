package dev.tilemap.roads

import dev.tilemap.MapBounds
import dev.tilemap.MapSpace
import dev.tilemap.UnitPoint
import dev.tilemap.spi.LineCandidates
import dev.tilemap.spi.LineHitIndex

internal typealias Bounds = MapBounds<UnitPoint>

internal fun Bounds.contains(b: Bounds) =
    topLeft.x <= b.topLeft.x && topLeft.y <= b.topLeft.y &&
        bottomRight.x >= b.bottomRight.x && bottomRight.y >= b.bottomRight.y

internal fun Bounds.intersects(b: Bounds) =
    bottomRight.x >= b.topLeft.x && bottomRight.y >= b.topLeft.y &&
        topLeft.x <= b.bottomRight.x && topLeft.y <= b.bottomRight.y

internal class Road<P : Any, T : Any>(
    val ordinal: Int, val record: RoadRecord<P,T>, val geometry: RoadGeometry, val projected: List<UnitPoint>
) {
    val id get() = record.id
    val item get() = record.item
    val points get() = record.path
    val bounds get() = geometry.bounds
}

// A small packed bounding-volume tree. No duplication for lines crossing many cells.
// Leaves reference the original geometry. Rendering and exact hit tests use unmodified points.
internal class RoadIndex<P : Any, T : Any>(
    private val space: MapSpace<P>, val input: RoadInput<P,T>, previous: RoadIndex<P,T>? = null,
    checkActive: () -> Unit = {}
) {
    private class Node(val bounds: Bounds, val start: Int, val end: Int, val a: Node?, val b: Node?)
    private val entries: ArrayList<Road<P,T>>
    private val ordered = ArrayList<Road<P,T>>(input.records.size)
    private val slot: IntArray
    private val root: Node?
    private val refits: Int
    private var hasLongLines = false

    init {
        val prior = previous?.takeIf { it.space === space }
        val rows = input.records
        var compatible = prior != null && prior.slot.size == rows.size
        var moved = 0
        for (rank in rows.indices) {
            if (rank % 128 == 0) checkActive()
            val row = rows[rank]
            val path = row.path
            val oldSlot = prior?.slot?.getOrNull(rank) ?: -1
            val at = if (oldSlot < 0) null else prior?.entries?.get(oldSlot)
            if (path.size < 2) {
                if (at != null) compatible = false
                continue
            }
            if (at?.id != row.id) compatible = false
            val old = if (at?.id == row.id) at else prior?.byId(row.id)
            val road = when {
                old == null || old.points != path -> {
                    moved++
                    val projected = ArrayList<UnitPoint>(path.size)
                    val geometry = measureRoad(space, path, projected, checkActive)
                    Road(rank, row, geometry, projected)
                }
                old.ordinal == rank && old.record === row -> old
                else -> Road(rank, row, old.geometry, old.projected)
            }
            if (road.geometry.left != null) hasLongLines = true
            ordered.add(road)
        }

        // Keep the old snapshot immutable until Compose publishes this one. Limit
        // accumulated drift: after enough moves a fresh spatial partition is cheaper.
        if (compatible && prior != null && moved <= maxOf(1, ordered.size / 16) &&
            prior.refits + moved <= maxOf(8, ordered.size / 2)) {
            refits = prior.refits + moved
            slot = prior.slot
            entries = ArrayList(prior.entries)
            var tree = prior.root
            for (road in ordered) {
                val i = slot[road.ordinal]
                val old = entries[i]
                if (road === old) continue
                entries[i] = road
                if (road.bounds != old.bounds) tree = refit(checkNotNull(tree), i, checkActive)
            }
            root = tree
        } else {
            refits = 0
            entries = ArrayList(ordered)
            root = if (entries.isEmpty()) null else build(0, entries.size, checkActive)
            slot = IntArray(rows.size) { -1 }
            for (i in entries.indices) slot[entries[i].ordinal] = i
        }
    }

    private fun byId(id: String): Road<P,T>? {
        val i = input.position(id) ?: return null
        return entries.getOrNull(slot[i])
    }

    private fun refit(node: Node, i: Int, checkActive: () -> Unit): Node {
        val left = node.a ?: return build(node.start, node.end, checkActive)
        val right = checkNotNull(node.b)
        val a = if (i < left.end) refit(left, i, checkActive) else left
        val b = if (i >= left.end) refit(right, i, checkActive) else right
        val low = UnitPoint(minOf(a.bounds.topLeft.x, b.bounds.topLeft.x),
            minOf(a.bounds.topLeft.y, b.bounds.topLeft.y))
        val high = UnitPoint(maxOf(a.bounds.bottomRight.x, b.bounds.bottomRight.x),
            maxOf(a.bounds.bottomRight.y, b.bounds.bottomRight.y))
        return Node(Bounds(low, high), node.start, node.end, a, b)
    }

    private fun build(start: Int, end: Int, checkActive: () -> Unit): Node {
        checkActive()
        var left = 1.0
        var top = 1.0
        var right = 0.0
        var bottom = 0.0
        for (i in start until end) {
            val b = entries[i].bounds
            left = minOf(left,b.topLeft.x)
            top = minOf(top,b.topLeft.y)
            right = maxOf(right,b.bottomRight.x)
            bottom = maxOf(bottom,b.bottomRight.y)
        }
        val box = Bounds(UnitPoint(left,top),UnitPoint(right,bottom))
        if (end-start <= 32) return Node(box,start,end,null,null)
        val horizontal = right-left >= bottom-top
        val mid = (start+end) ushr 1
        partition(start, end, mid, horizontal, checkActive)
        return Node(box,start,end,build(start,mid,checkActive),build(mid,end,checkActive))
    }

    // Children only need a median partition. Sorting both halves again at every level
    // costs O(n log² n). Three-way selection handles streets sharing a grid coordinate.
    // A bounded fallback prevents quadratic work on an adversarial input order.
    private fun partition(from: Int, until: Int, target: Int, horizontal: Boolean, checkActive: () -> Unit) {
        fun coordinate(b: Bounds) = if (horizontal) b.topLeft.x + b.bottomRight.x
            else b.topLeft.y + b.bottomRight.y
        fun swap(a: Int, b: Int) {
            if (a == b) return
            val road = entries[a]
            entries[a] = entries[b]
            entries[b] = road
        }
        var lo = from
        var hi = until
        var budget = 2 * (Int.SIZE_BITS - (hi - lo).countLeadingZeroBits())
        while (lo + 1 < hi) {
            checkActive()
            if (budget-- == 0) {
                entries.subList(lo, hi).sortWith { a, b -> coordinate(a.bounds).compareTo(coordinate(b.bounds)) }
                return
            }
            val a = coordinate(entries[lo].bounds)
            val b = coordinate(entries[(lo + hi) ushr 1].bounds)
            val c = coordinate(entries[hi - 1].bounds)
            val pivot = b.coerceIn(minOf(a,c), maxOf(a,c))
            var left = lo
            var current = lo
            var right = hi
            while (current < right) {
                val value = coordinate(entries[current].bounds)
                when {
                    value < pivot -> swap(current++, left++)
                    value > pivot -> swap(current, --right)
                    else -> current++
                }
            }
            when {
                target < left -> hi = left
                target > right -> lo = right
                else -> return
            }
        }
    }

    fun select(window: Bounds): List<Road<P,T>> {
        if (root == null || !window.intersects(root.bounds)) return emptyList()
        if (window.contains(root.bounds)) return ordered
        val result = ArrayList<Road<P,T>>()
        fun visit(node: Node) {
            if (!window.intersects(node.bounds)) return
            if (node.a == null || window.contains(node.bounds)) {
                for (i in node.start until node.end) {
                    val line = entries[i]
                    if (line.bounds.intersects(window)) result.add(line)
                }
            } else {
                visit(node.a)
                visit(checkNotNull(node.b))
            }
        }
        visit(root)
        result.sortWith { a, b -> a.ordinal.compareTo(b.ordinal) }
        return result
    }

    // A query uses exactly the subset mounted by this composition, including during
    // a background rebuild. The original ordinal remains sorted even if IDs have gaps.
    fun hits(mounted: List<Road<P,T>>): LineHitIndex = LineHitIndex { area, out ->
        val tree = root
        when {
            tree == null || mounted.isEmpty() -> true
            !area.intersects(tree.bounds) -> true
            area.contains(tree.bounds) -> false
            mounted.size <= 64 -> scanOrSplit(mounted, area, out)
            else -> query(tree, mounted, area, out)
        }
    }

    private fun scanOrSplit(mounted: List<Road<P,T>>, area: Bounds, out: LineCandidates): Boolean {
        if (!hasLongLines) return false
        for (i in mounted.indices) mounted[i].geometry.visit(area, i, out)
        return true
    }

    private fun query(tree: Node, mounted: List<Road<P,T>>, area: Bounds, out: LineCandidates): Boolean {
        // Bound temporary storage and sorting cost in dense scenes. No candidates are
        // submitted until we know whether the ordinary scan would be cheaper.
        // Avoid collecting thousands of overlapping boxes at a single junction.
        val limit = minOf(mounted.size / 4, 256)
        var positions = IntArray(minOf(16, limit))
        var count = 0
        fun collect(node: Node): Boolean {
            if (!area.intersects(node.bounds)) return true
            if (node.a != null) return collect(node.a) && collect(checkNotNull(node.b))
            for (i in node.start until node.end) {
                val road = entries[i]
                if (!area.intersects(road.bounds)) continue
                val rank = road.ordinal
                val index = if (rank < mounted.size && mounted[rank].ordinal == rank) rank
                    else mounted.binarySearchBy(rank) { it.ordinal }
                if (index < 0) continue
                if (count == limit) return false
                if (count == positions.size) positions = positions.copyOf(minOf(limit, count * 2))
                positions[count++] = index
            }
            return true
        }
        if (!collect(tree)) return scanOrSplit(mounted, area, out)
        positions.sort(0, count)
        for (i in 0 until count) {
            val index = positions[i]
            mounted[index].geometry.visit(area, index, out)
        }
        return true
    }
}
