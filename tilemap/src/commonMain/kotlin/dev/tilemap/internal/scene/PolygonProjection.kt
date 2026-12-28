package dev.tilemap.internal.scene

import dev.tilemap.GeoPoint
import dev.tilemap.MapSpace
import dev.tilemap.WebMercatorSpace
import kotlin.math.abs

// Only committed inputs from the same space are eligible. Never write into an old
// array: it can still be used by drawing, hit testing or an abandoned composition.
internal fun <P : Any> PolygonInput<P>.projectPolygon(
    space: MapSpace<P>, previous: PolygonInput<*>?, region: PolygonRegion?
): PolygonRegion? {
    val old = region?.path?.coordinates
    if (previous == null || old == null || previous.holes.size != holes.size) {
        val boundary = space.projectRing(outer) ?: return null
        val rings = ArrayList<DoubleArray>(holes.size + 1)
        rings.add(boundary)
        for (hole in holes) rings.add(requireHole(space.projectRing(hole)))
        return PolygonRegion(Rings(rings))
    }

    var changed: MutableList<DoubleArray>? = null
    for (i in old.indices) {
        val points = if (i == 0) outer else holes[i - 1]
        val before = if (i == 0) previous.outer else previous.holes[i - 1]
        if (points === before) continue
        val ring = space.updateRing(points, before, old[i])
        if (ring === old[i]) continue
        val values = if (i == 0) ring ?: return null else requireHole(ring)
        if (changed == null) changed = old.toMutableList()
        changed[i] = values
    }
    return if (changed == null) region else PolygonRegion(Rings(changed))
}

private fun requireHole(ring: DoubleArray?) =
    requireNotNull(ring) { "A hole needs three distinct vertices" }

private fun List<*>.openSize() = if (size > 1 && first() == last()) size - 1 else size

private fun MapSpace<*>.checkEdge(a: Any, b: Any) {
    if (this is WebMercatorSpace && a is GeoPoint && b is GeoPoint) {
        require(abs(a.longitude - b.longitude) <= 180.0) {
            "Split polygon rings crossing the antimeridian at ±180 degrees"
        }
    }
}

private fun <P : Any> MapSpace<P>.projectRing(points: List<P>): DoubleArray? {
    val size = points.openSize()
    if (size < 3) return null
    val values = DoubleArray(size * 2)
    var previous = points[size - 1]
    val iterator = points.iterator()
    for (i in 0 until size) {
        val point = iterator.next()
        checkEdge(previous, point)
        previous = point
        val projected = project(point)
        values[2 * i] = projected.x
        values[2 * i + 1] = projected.y
    }
    return values.takeIf { it.hasThreeDistinctPoints() }
}

private fun <P : Any> MapSpace<P>.updateRing(
    points: List<P>, before: List<*>, old: DoubleArray
): DoubleArray? {
    val count = old.size / 2
    // Compare the actual open sequences. An explicit closing vertex is redundant,
    // but moving just one of its two copies can change the number of open vertices.
    if (points.openSize() != count) return projectRing(points)
    val left = before.iterator()
    val right = points.iterator()
    var index = -1
    for (i in 0 until count) {
        val a = left.next()
        val b = right.next()
        if (a === b || a == b) continue
        if (index >= 0) return projectRing(points)
        index = i
    }
    if (index < 0) return old
    val point = points[index]
    checkEdge(points[if (index == 0) count - 1 else index - 1], point)
    checkEdge(point, points[if (index + 1 == count) 0 else index + 1])
    val projected = project(point)
    val updated = old.copyOf()
    updated[2 * index] = projected.x
    updated[2 * index + 1] = projected.y
    return updated.takeIf { it.hasThreeDistinctPoints() }
}

// Check projected coordinates (including polar clipping) and preserve UnitPoint's
// Double equality for the second distinct point. Usually stops at the third pair.
private fun DoubleArray.hasThreeDistinctPoints(): Boolean {
    var second = -1
    for (i in 2 until size step 2) {
        if (this[i] == this[0] && this[i + 1] == this[1]) continue
        if (second < 0) second = i
        else if (this[i].toBits() != this[second].toBits() ||
            this[i + 1].toBits() != this[second + 1].toBits()) return true
    }
    return false
}
