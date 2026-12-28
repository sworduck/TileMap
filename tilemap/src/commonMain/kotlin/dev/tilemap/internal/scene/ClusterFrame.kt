package dev.tilemap.internal.scene

import dev.tilemap.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A request is also its generation token. Only a committed frame is used for drawing. */
internal class ClusterInput<P : Any, T : Any>(
    val items: List<T>,
    val key: (T) -> String,
    val position: (T) -> P
)

internal data class ClusterScale(val level: Int, val radius: Double, val options: ClusterOptions)

internal class ClusterFrame<P : Any, T : Any>(
    val input: ClusterInput<P, T>,
    val scale: ClusterScale,
    val points: List<ClusterPoint<T>>,
    val byId: Map<String, ClusterPoint<T>>,
    val groups: List<MarkerCluster<P, T>>
)

internal suspend fun <P : Any, T : Any> clusterFrame(
    input: ClusterInput<P,T>, space: MapSpace<P>, scale: ClusterScale, previous: ClusterFrame<P,T>?
): ClusterFrame<P,T> {
    val context = currentCoroutineContext()
    val sameInput = previous?.takeIf { it.input === input }
    val byId: Map<String, ClusterPoint<T>>
    val points: List<ClusterPoint<T>>
    if (sameInput != null) {
        byId = sameInput.byId
        points = sameInput.points
    } else {
        val index = HashMap<String, ClusterPoint<T>>(input.items.size)
        val projected = ArrayList<ClusterPoint<T>>(input.items.size)
        input.items.forEachIndexed { i, item ->
            if (i % 128 == 0) context.ensureActive()
            val id = input.key(item)
            val point = ClusterPoint(id, item, space.project(input.position(item)))
            require(id.isNotBlank() && index.put(id, point) == null) { "Expected unique non-blank marker keys" }
            projected.add(point)
        }
        projected.sortBy { it.id }
        byId = index
        points = projected
    }
    context.ensureActive()
    val groups = if (previous != null && previous.scale == scale &&
        previous.points.size == points.size && points.indices.all { i ->
            val old = previous.points[i]
            old.id == points[i].id && old.point == points[i].point
        }) {
        // A data-only refresh keeps membership, bounds and the identity of unaffected groups.
        previous.groups.map { group ->
            context.ensureActive()
            group.rebind(previous.input.key) { byId.getValue(it).item }
        }
    } else {
        groupMarkers(points, space, scale.level, scale.radius, scale.options)
    }
    return ClusterFrame(input, scale, points, byId, groups)
}

internal inline fun <P : Any, T : Any> MarkerCluster<P,T>.rebind(
    key: (T) -> String, lookup: (String) -> T
): MarkerCluster<P,T> {
    var replacement: MutableList<T>? = null
    for ((index, old) in items.withIndex()) {
        val next = lookup(key(old))
        if (next !== old) {
            if (replacement == null) replacement = items.toMutableList()
            replacement[index] = next
        }
    }
    return if (replacement == null) this else MarkerCluster(id, position, replacement, bounds)
}

/**
 * One opening of the chooser. Keep only stable IDs and projected positions, never old item
 * models. A group's drawing ID alone cannot identify it when its first member stays the same.
 * Reuse the projection worker's index so a tap never invokes the position selector on the UI thread.
 */
internal class ClusterSelection private constructor(
    private val groupId: String,
    private val positions: Map<String, UnitPoint>
) {
    var pendingId: String? = null

    fun contains(id: String): Boolean = id in positions

    fun <P : Any, T : Any> resolve(frame: ClusterFrame<P,T>): MarkerCluster<P,T>? {
        val group = frame.groups.firstOrNull { it.id == groupId } ?: return null
        if (group.items.size != positions.size) return null
        for (item in group.items) {
            val id = frame.input.key(item)
            val point = positions[id] ?: return null
            if (frame.byId[id]?.point != point) return null
        }
        return group
    }

    companion object {
        fun <P : Any, T : Any> open(group: MarkerCluster<P,T>, frame: ClusterFrame<P,T>): ClusterSelection {
            val positions = group.items.associate { item ->
                val id = frame.input.key(item)
                id to frame.byId.getValue(id).point
            }
            return ClusterSelection(group.id, positions)
        }
    }
}

/** Old scene slots and chooser rows may outlive their input by several frames. */
internal class ClusterActions<P : Any, T : Any> {
    var select: ((String) -> Unit)? = null
    var expand: ((MarkerCluster<P,T>) -> Unit)? = null
    var choose: ((ClusterSelection, String?) -> Unit)? = null

    fun clear() {
        select = null
        expand = null
        choose = null
    }
}
