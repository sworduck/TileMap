package dev.tilemap.internal.scene

import dev.tilemap.GeoPoint
import dev.tilemap.MapSpace
import dev.tilemap.WebMercatorSpace
import dev.tilemap.checkRouteEdge
import dev.tilemap.UnitPoint
import dev.tilemap.forEachRoutePoint

internal const val LongRouteSize = 1024

// Only a token links two versions. Keeping an old route here would retain the entire edit history.
internal class RouteChange(val base: Any, val prefix: Int, val suffix: Int, val closingCopy: Boolean)

internal class ProjectedRoute(
    private val values: List<UnitPoint>, val change: RouteChange? = null
) : AbstractList<UnitPoint>() {
    val version = Any()
    override val size get() = values.size
    override fun get(index: Int) = values[index]

    // A polygon's active outline also travels through this cache. Copy the backing
    // array in bulk instead of walking two AbstractList slices on a vertex move.
    fun moved(index: Int, point: UnitPoint, change: RouteChange): ProjectedRoute {
        val copy = ArrayList(values)
        copy[index] = point
        if (change.closingCopy) copy[copy.lastIndex] = point
        return ProjectedRoute(copy, change)
    }
}

internal fun <P : Any> projectRoute(
    points: List<P>, space: MapSpace<P>, previous: Pair<List<*>, List<UnitPoint>>?
): List<UnitPoint> {
    val old = previous?.first
    if (old === points) return previous.second
    val prior = previous?.second as? ProjectedRoute
    if (points.size < LongRouteSize || prior == null || old == null) {
        if (old == points) return previous.second
        val projected = buildList(points.size) { space.forEachRoutePoint(points) { add(it) } }
        return if (points.size >= LongRouteSize) ProjectedRoute(projected) else projected
    }

    // The first vertex of a ring also moves its closing copy. Exclude both copies
    // from the suffix comparison so editing the first point can reuse the middle.
    val closed = points.first() != old.first() && points.first() == points.last() && old.first() == old.last()
    val closing = if (closed) 1 else 0
    val common = minOf(old.size, points.size) - closing
    val left = old.iterator()
    val right = points.iterator()
    var prefix = 0
    while (prefix < common && left.next() == right.next()) prefix++
    if (prefix == common && old.size == points.size) return prior
    var suffix = 0
    val oldEnd = old.listIterator(old.size - closing)
    val newEnd = points.listIterator(points.size - closing)
    while (suffix < common - prefix && oldEnd.previous() == newEnd.previous()) suffix++

    val end = points.size - closing - suffix
    // Validate both new boundary edges, including the bridge after a deletion.
    if (space is WebMercatorSpace) {
        fun checkBoundary(index: Int) {
            if (index in 1 until points.size) {
                val a = points[index - 1] as GeoPoint
                val b = points[index] as GeoPoint
                checkRouteEdge(a.longitude, b.longitude)
            }
        }
        checkBoundary(prefix)
        checkBoundary(end)
        if (closed && prefix == 0) checkBoundary(points.lastIndex)
    }
    val change = RouteChange(prior.version, prefix, suffix, closed)
    if (prior.size == points.size && end == prefix + 1) {
        return prior.moved(prefix, space.project(points[prefix]), change)
    }
    val result = buildList<UnitPoint>(points.size) {
        addAll(prior.subList(0, prefix))
        space.forEachRoutePoint(points.subList(prefix, end)) { add(it) }
        addAll(prior.subList(prior.size - closing - suffix, prior.size - closing))
        if (closed) add(first())
    }
    return ProjectedRoute(result, change)
}
