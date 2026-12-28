package dev.tilemap.editor

import dev.tilemap.MapSpace
import dev.tilemap.UnitPoint
import dev.tilemap.editor.PolygonIssue.Kind

/**
 * Projection of exactly one accepted, already validated polygon. Coordinates are immutable
 * in this space. A proposed point is never written into the projection, even temporarily.
 */
internal class ProjectedPolygon<P : Any, A>(
    private val space: MapSpace<P>,
    val geometry: EditGeometry<P, A>,
    private val rings: List<List<UnitPoint>> = geometry.paths.map { path ->
        path.points.map(space::project)
    }
) {
    // Bound to this immutable geometry and projection. The last MOVE and UP may disagree,
    // so reuse only an exact positive result. Domain checks still run on every proposal.
    private class Verified<P : Any>(val edit: RingEdit, val point: P, val inserting: Boolean)
    private var lastVerified: Verified<P>? = null

    fun inspect(edit: RingEdit, point: P?, inserting: Boolean): PolygonIssue? {
        val last = lastVerified
        if (!edit.deletion && last != null && last.edit.ring == edit.ring && last.edit.index == edit.index &&
            last.inserting == inserting && last.point == point) return null
        val issue = inspectGeometry(edit, point, inserting)
        lastVerified = if (issue == null && !edit.deletion && point != null) Verified(edit, point, inserting) else null
        return issue
    }

    private fun inspectGeometry(edit: RingEdit, point: P?, inserting: Boolean): PolygonIssue? {
        val r = edit.ring
        val i = edit.index
        val raw = geometry.paths[r].points
        val original = rings[r]
        val delta = when {
            edit.deletion -> -1
            inserting -> 1
            else -> 0
        }
        val size = original.size + delta
        if (size < 3) return PolygonIssue(Kind.TooShort, r)

        // Preserve the original scan's error order. When moving vertex zero the edge
        // leading into it is the very last edge, after any earlier duplicate.
        val previous = if (i == 0) size - 1 else i - 1
        val left = raw[if (i == 0) raw.lastIndex else i - 1]
        val right = raw[(if (inserting) i else i + 1) % raw.size]
        val q: UnitPoint?
        if (edit.deletion) {
            if (!space.fitsSegment(left, right)) return PolygonIssue(Kind.Antimeridian, r, previous)
            q = null
        } else {
            requireNotNull(point)
            val incomingInvalid = !space.fitsSegment(left, point)
            if (i > 0 && incomingInvalid) return PolygonIssue(Kind.Antimeridian, r, previous)
            q = try {
                space.project(point)
            } catch (_: IllegalArgumentException) {
                return PolygonIssue(Kind.OutOfBounds, r, i)
            }
            if (!space.fitsSegment(point, right)) return PolygonIssue(Kind.Antimeridian, r, i)

            // The base ring has no duplicate coordinates. Only the proposed point can
            // introduce one. Primitive comparisons also identify +0.0 and -0.0.
            for (j in original.indices) {
                if (!inserting && j == i) continue
                val p = original[j]
                if (p.x != q.x || p.y != q.y) continue
                val other = if (inserting && j >= i) j + 1 else j
                if (incomingInvalid && other == previous) break
                return PolygonIssue(Kind.Duplicate, r, maxOf(i, other), r, minOf(i, other))
            }
            if (incomingInvalid) return PolygonIssue(Kind.Antimeridian, r, previous)
        }
        val changed = EditedRing(original, i, delta, q)
        inspectTurns(r, changed, edit)?.let { return it }
        return inspectTopology(EditedPolygon(rings, r, changed), edit)
    }
}

// Constant-size read-only views. No copy of the ring or of the collection of holes per MOVE.
private class EditedRing(
    val base: List<UnitPoint>, val index: Int, val delta: Int, val point: UnitPoint?
) : AbstractList<UnitPoint>() {
    override val size = base.size + delta
    override fun get(index: Int): UnitPoint = when {
        index < this.index -> base[index]
        index == this.index && point != null -> point
        else -> base[index - delta]
    }
}

private class EditedPolygon(
    val base: List<List<UnitPoint>>, val index: Int, val ring: List<UnitPoint>
) : AbstractList<List<UnitPoint>>() {
    override val size = base.size
    override fun get(index: Int): List<UnitPoint> = if (index == this.index) ring else base[index]
}
