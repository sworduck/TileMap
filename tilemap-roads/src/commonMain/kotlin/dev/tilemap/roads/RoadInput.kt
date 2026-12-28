package dev.tilemap.roads

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList

internal class RoadRecord<P : Any, T : Any>(val id: String, val item: T, val path: List<P>)

// An immutable item with pure selectors can share its previous record. Observing snapshot
// reads also covers selectors which close over settings or return a mutableStateListOf path.
// Never skip those reads: doing so would unsubscribe the next composition from the path.
internal class RoadInput<P : Any, T : Any>(
    items: List<T>, private val key: (T) -> String, private val points: (T) -> List<P>,
    previous: RoadInput<P,T>?, private val sourceIndices: IntArray? = null
) {
    constructor(items: List<T>, key: (T) -> String, points: (T) -> List<P>) :
        this(items, key, points, null)

    val records: List<RoadRecord<P,T>>
    private val positions: Map<String, Int>
    private var observed = false
    private val version = (items as? RoadItems<T>)?.version
    private val parent = (items as? RoadItems<T>)?.parent
    private val change: Int

    init {
        val prior = previous?.takeIf { !it.observed && key == it.key && points == it.points }
        val oldRows = prior?.records
        fun read(item: T): RoadRecord<P,T> {
            val id = key(item)
            val path = points(item).let { if (it is SnapshotStateList<P>) it.toList() else it }
            return RoadRecord(id, item, path)
        }
        var sameIds = oldRows != null && oldRows.size == items.size
        change = if (items is RoadItems && oldRows is RoadItems && prior.version === parent) items.change else -1
        val rows = Snapshot.observe(readObserver = { observed = true }) {
            if (change >= 0 && oldRows is RoadItems) {
                val row = read(items[change])
                sameIds = row.id == oldRows[change].id
                oldRows.updated(change, row)
            } else {
                val result = ArrayList<RoadRecord<P,T>>(items.size)
                // Zoom bands preserve input order. Merge their sorted ordinals in one pass.
                // An ordinal is only a hint after edits. Always check model identity and
                // compare IDs at the actual output position before reusing the ID lookup.
                val before = prior?.sourceIndices
                var cursor = 0
                for ((i, item) in items.withIndex()) {
                    val at = oldRows?.getOrNull(i)
                    val old = if (before != null && sourceIndices != null && at?.item !== item) {
                        val target = sourceIndices[i]
                        while (cursor < before.size && before[cursor] < target) cursor++
                        if (cursor < before.size && before[cursor] == target) oldRows?.get(cursor) else null
                    } else at
                    val row = if (old != null && old.item === item) old else read(item)
                    result.add(row)
                    if (sameIds && row.id != at?.id) sameIds = false
                }
                if (items is RoadItems) RoadItems(result) else result
            }
        }
        records = rows
        positions = if (sameIds) checkNotNull(prior).positions else {
            val ids = HashMap<String, Int>(rows.size)
            for (i in rows.indices) {
                val id = rows[i].id
                require(id.isNotBlank() && ids.put(id, i) == null) {
                    "Expected a unique non-blank road ID, got '$id'"
                }
            }
            ids
        }
    }

    fun position(id: String): Int? = positions[id]

    // A concurrent build may still be using the previous order. Its BVH and hit
    // ordinals must stay paired until the new index is committed.
    fun surviving(candidates: List<Road<P,T>>, active: RoadInput<P,T>): List<Road<P,T>> {
        // Only use a patch against its actual predecessor. A slower background
        // build may have missed several published snapshots.
        if (change >= 0 && active.version === parent && active.positions === positions) {
            val i = candidates.binarySearchBy(change) { it.ordinal }
            if (i < 0) return candidates
            val old = candidates[i]
            val row = records[change]
            val replacement = if (row.path == old.points) Road(change, row, old.geometry, old.projected) else null
            return object : AbstractList<Road<P,T>>() {
                override val size = candidates.size - if (replacement == null) 1 else 0
                override fun get(index: Int): Road<P,T> = when {
                    index == i && replacement != null -> replacement
                    index >= i && replacement == null -> candidates[index + 1]
                    else -> candidates[index]
                }
            }
        }
        var changed: ArrayList<Road<P,T>>? = null
        for (i in candidates.indices) {
            val old = candidates[i]
            val at = records.getOrNull(old.ordinal)
            val row = if (at?.id == old.id) at else position(old.id)?.let { records[it] }
            if (row != null && row.item === old.item && row.path === old.points) {
                changed?.add(old)
                continue
            }
            val result = changed ?: ArrayList<Road<P,T>>(candidates.size).also {
                it.addAll(candidates.subList(0, i))
                changed = it
            }
            if (row != null && row.path == old.points) {
                result.add(Road(old.ordinal, row, old.geometry, old.projected))
            }
        }
        return changed ?: candidates
    }
}
