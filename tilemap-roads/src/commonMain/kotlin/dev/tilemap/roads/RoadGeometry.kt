package dev.tilemap.roads

import dev.tilemap.MapSpace
import dev.tilemap.UnitPoint
import dev.tilemap.spi.ExperimentalLineRendering
import dev.tilemap.spi.LineCandidates
import dev.tilemap.spi.visitLinePoints

private const val SEGMENTS_PER_LEAF = 32

// The two children share a vertex but never a segment. Keeping the subtrees in path
// order preserves the exact tie behavior of a full scan without sorting fragments.
internal class RoadGeometry(
    val bounds: Bounds,
    private val first: Int,
    private val end: Int,
    val left: RoadGeometry? = null,
    private val right: RoadGeometry? = null
) {
    fun visit(area: Bounds, index: Int, out: LineCandidates) {
        if (!bounds.intersects(area)) return
        if (left == null || area.contains(bounds)) {
            out.visit(index, first, end)
        } else {
            left.visit(area, index, out)
            checkNotNull(right).visit(area, index, out)
        }
    }

    companion object {
        fun combine(parts: List<RoadGeometry>, from: Int, to: Int): RoadGeometry {
            if (to - from == 1) return parts[from]
            val middle = (from + to) ushr 1
            val a = combine(parts, from, middle)
            val b = combine(parts, middle, to)
            val low = UnitPoint(minOf(a.bounds.topLeft.x, b.bounds.topLeft.x),
                minOf(a.bounds.topLeft.y, b.bounds.topLeft.y))
            val high = UnitPoint(maxOf(a.bounds.bottomRight.x, b.bounds.bottomRight.x),
                maxOf(a.bounds.bottomRight.y, b.bounds.bottomRight.y))
            return RoadGeometry(Bounds(low, high), a.first, b.end, a, b)
        }
    }
}

// One projection pass on the layer's worker. Avoid an unproject/project round trip
// when a tap is exactly on a boundary. Short streets need just their existing box.
@OptIn(ExperimentalLineRendering::class)
internal fun <P : Any> measureRoad(
    space: MapSpace<P>, points: List<P>, projected: MutableList<UnitPoint>, checkActive: () -> Unit
): RoadGeometry {
    val parts = if (points.lastIndex > SEGMENTS_PER_LEAF) ArrayList<RoadGeometry>() else null
    var first = 0
    var vertex = 0
    var minX = 1.0
    var minY = 1.0
    var maxX = 0.0
    var maxY = 0.0
    fun part(end: Int) = RoadGeometry(Bounds(UnitPoint(minX, minY), UnitPoint(maxX, maxY)), first, end)
    space.visitLinePoints(points) { p ->
        if (vertex > 0 && vertex % 512 == 0) checkActive()
        projected.add(p)
        minX = minOf(minX, p.x)
        minY = minOf(minY, p.y)
        maxX = maxOf(maxX, p.x)
        maxY = maxOf(maxY, p.y)
        if (parts != null && vertex - first == SEGMENTS_PER_LEAF && vertex < points.lastIndex) {
            parts.add(part(vertex))
            first = vertex
            minX = p.x
            maxX = p.x
            minY = p.y
            maxY = p.y
        }
        vertex++
    }
    val last = part(points.lastIndex)
    if (parts == null) return last
    parts.add(last)
    return RoadGeometry.combine(parts, 0, parts.size)
}
