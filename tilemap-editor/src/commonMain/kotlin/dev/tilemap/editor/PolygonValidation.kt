package dev.tilemap.editor

import dev.tilemap.MapSpace
import dev.tilemap.UnitPoint
import kotlin.math.abs

/**
 * First problem in a proposed polygon. [ring] is zero for the shell, one for the first hole.
 * [vertex] and [otherVertex] are zero-based starts of edges or offending vertices in the
 * candidate, never IDs to reuse in subsequent edits. Localize [kind] in the application.
 *
 * @property otherRing Index of the second ring involved, if applicable.
 */
data class PolygonIssue(
    val kind: Kind,
    val ring: Int,
    val vertex: Int? = null,
    val otherRing: Int? = null,
    val otherVertex: Int? = null
) {
    /** Topology failure category. [message] is its default English description. */
    enum class Kind(val message: String) {
        /** A ring has fewer than three vertices after removing an optional closing copy. */
        TooShort("A ring needs at least three vertices"),
        /** A point falls outside the drawing space. */
        OutOfBounds("Point outside the map"),
        /** A ring crosses the date line and must be split for this projection. */
        Antimeridian("Split rings crossing the antimeridian before editing"),
        /** Two vertices coincide after projection. */
        Duplicate("Two vertices coincide in the map projection"),
        /** The ring encloses no area. */
        Degenerate("Ring has no area"),
        /** Two adjacent edges retrace one another. */
        Backtrack("Adjacent edges overlap"),
        /** Non-adjacent edges of one ring touch or intersect. */
        SelfContact("Ring touches or crosses itself"),
        /** Two different ring boundaries touch or intersect. */
        RingContact("Two ring boundaries touch or cross"),
        /** A hole is outside the shell. */
        Outside("A hole lies outside the outer ring"),
        /** One hole contains another hole. */
        Nested("One hole contains another")
    }
}

/**
 * Preflight imported coordinates in the drawing [space]. Return null for a simple polygon
 * with disjoint holes strictly inside [outer]. Either winding is accepted. Each ring in
 * [holes] and the shell can include one optional, exact closing copy of the first point.
 */
fun <P : Any> validatePolygon(
    space: MapSpace<P>, outer: List<P>, holes: List<List<P>> = emptyList()
): PolygonIssue? {
    fun open(points: List<P>) = if (points.size > 1 && points.last() == points.first())
        points.subList(0, points.lastIndex) else points
    return inspectRings(space, listOf(open(outer)) + holes.map(::open))
}

// Edits use open rings. A moved last vertex coinciding with the first one is an error,
// even though the import API accepts explicit closure.
internal class RingEdit(val ring: Int, val index: Int, val deletion: Boolean = false)

private typealias Ring = List<UnitPoint>
private typealias Kind = PolygonIssue.Kind

internal fun <P : Any> inspectRings(
    space: MapSpace<P>, input: List<List<P>>, edit: RingEdit? = null,
    onValid: ((List<List<UnitPoint>>) -> Unit)? = null
): PolygonIssue? {
    val rings = ArrayList<Ring>(input.size)
    for ((r, points) in input.withIndex()) {
        if (points.size < 3) return PolygonIssue(Kind.TooShort, r)
        val projected = ArrayList<UnitPoint>(points.size)
        val check = edit == null || edit.ring == r
        val seen = if (check) HashMap<UnitPoint, Int>() else null
        for ((i, point) in points.withIndex()) {
            val q = try {
                space.project(point)
            } catch (_: IllegalArgumentException) {
                return PolygonIssue(Kind.OutOfBounds, r, i)
            }
            if (check) {
                val j = (i + 1) % points.size
                if (!space.fitsSegment(point, points[j])) return PolygonIssue(Kind.Antimeridian, r, i)
                // Treat both signs of zero alike, including coordinates supplied by custom spaces.
                val key = if (q.x == 0.0 || q.y == 0.0) UnitPoint(q.x + 0.0, q.y + 0.0) else q
                val previous = checkNotNull(seen).put(key, i)
                if (previous != null) return PolygonIssue(Kind.Duplicate, r, i, r, previous)
            }
            projected.add(q)
        }
        if (check) inspectTurns(r, projected)?.let { return it }
        rings.add(projected)
    }
    inspectTopology(rings, edit)?.let { return it }
    onValid?.invoke(rings)
    return null
}

internal fun inspectTopology(rings: List<List<UnitPoint>>, edit: RingEdit?): PolygonIssue? {
    if (edit == null) checkAllEdges(rings)?.let { return it }
    else checkChangedEdges(rings, edit)?.let { return it }

    // Edge tests alone miss a shell moving past a whole hole, or one hole enclosing another.
    // With disjoint simple boundaries one representative vertex determines containment.
    val changedHole = edit?.ring?.takeIf { it > 0 }
    val checkHoles = if (changedHole == null) 1 until rings.size else changedHole..changedHole
    for (h in checkHoles) {
        if (!inside(rings[h].first(), rings[0])) return PolygonIssue(Kind.Outside, h, otherRing = 0)
        if (edit?.ring == 0) continue
        val others = if (changedHole == null) 1 until h else 1 until rings.size
        for (k in others) {
            if (k == h) continue
            if (inside(rings[h].first(), rings[k])) return PolygonIssue(Kind.Nested, h, otherRing = k)
            if (inside(rings[k].first(), rings[h])) return PolygonIssue(Kind.Nested, k, otherRing = h)
        }
    }
    return null
}

// Work in normalized map coordinates, independent of camera zoom and screen density.
// Subtract the local origin first. Treat uncertain turns at rounding precision as collinear.
private fun side(a: UnitPoint, b: UnitPoint, c: UnitPoint): Int {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val px = c.x - a.x
    val py = c.y - a.y
    val det = dx * py - dy * px
    // Each normalized coordinate can already be rounded by project(), e.g. x / 1500.
    // Propagate that uncertainty through both products, scaling it by the local edge
    // lengths. A tolerance on area alone would collapse small but well-shaped triangles.
    val error = 4.0 * 2.220446049250313e-16 * (abs(dx) + abs(dy) + abs(px) + abs(py))
    return when {
        det > error -> 1
        det < -error -> -1
        else -> 0
    }
}

internal fun inspectTurns(r: Int, ring: List<UnitPoint>, edit: RingEdit? = null): PolygonIssue? {
    // A simple closed ring with a non-collinear triple has positive unsigned area.
    // Avoid subtracting two large shoelace sums for tiny plots far from the origin.
    if ((2 until ring.size).all { side(ring[0], ring[1], ring[it]) == 0 })
        return PolygonIssue(Kind.Degenerate, r)
    // A single edit changes at most three turns. Visit them in the same index order
    // as the full check, including the wrap at index zero and deletion of the last point.
    val index = edit?.index ?: 0
    val before = if (index == 0) ring.lastIndex else index - 1
    val after = (if (edit?.deletion == true) index else index + 1) % ring.size
    for (i in ring.indices) {
        if (edit != null && i != before && i != after && i != index) continue
        val a = ring[if (i == 0) ring.lastIndex else i - 1]
        val b = ring[i]
        val c = ring[(i + 1) % ring.size]
        if (side(a, b, c) == 0 && (a.x - b.x) * (c.x - b.x) + (a.y - b.y) * (c.y - b.y) > 0.0)
            return PolygonIssue(Kind.Backtrack, r, i)
    }
    return null
}

private fun inside(point: UnitPoint, ring: Ring): Boolean {
    var odd = false
    var a = ring.last()
    for (i in ring.indices) {
        val b = ring[i]
        if ((a.y > point.y) != (b.y > point.y) && (side(a, b, point) > 0) == (b.y > a.y)) odd = !odd
        a = b
    }
    return odd
}

private class Edge(val r: Int, val i: Int, ring: Ring) {
    val next = (i + 1) % ring.size
    val a = ring[i]
    val b = ring[next]
    val left = minOf(a.x, b.x)
    val right = maxOf(a.x, b.x)

    fun contact(s: Int, j: Int, other: Ring): PolygonIssue? {
        val k = (j + 1) % other.size
        if (r == s && (i == j || next == j || k == i)) return null
        val c = other[j]
        val d = other[k]
        if (right < minOf(c.x, d.x) || maxOf(c.x, d.x) < left ||
            maxOf(a.y, b.y) < minOf(c.y, d.y) || maxOf(c.y, d.y) < minOf(a.y, b.y)) return null
        if (side(a, b, c) * side(a, b, d) > 0 || side(c, d, a) * side(c, d, b) > 0) return null
        return PolygonIssue(if (r == s) Kind.SelfContact else Kind.RingContact, r, i, s, j)
    }
}

// Only on open or explicit preflight. Stop scanning as soon as x ranges cease to overlap.
private fun checkAllEdges(rings: List<Ring>): PolygonIssue? {
    val edges = rings.flatMapIndexed { r, ring -> ring.indices.map { Edge(r, it, ring) } }.sortedBy { it.left }
    for ((i, edge) in edges.withIndex()) {
        for (j in i + 1 until edges.size) {
            val other = edges[j]
            if (other.left > edge.right) break
            edge.contact(other.r, other.i, rings[other.r])?.let { return it }
        }
    }
    return null
}

// The previous polygon passed validation. Only one replacement edge (delete) or two
// incident edges (insert/move) can introduce a new contact. Include last -> first.
private fun checkChangedEdges(rings: List<Ring>, edit: RingEdit): PolygonIssue? {
    val ring = rings[edit.ring]
    val previous = Edge(edit.ring, if (edit.index == 0) ring.lastIndex else edit.index - 1, ring)
    val next = if (edit.deletion) null else Edge(edit.ring, edit.index, ring)
    for ((r, points) in rings.withIndex()) {
        for (j in points.indices) {
            previous.contact(r, j, points)?.let { return it }
            next?.contact(r, j, points)?.let { return it }
        }
    }
    return null
}
