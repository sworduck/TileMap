package dev.tilemap.roads

import androidx.compose.ui.graphics.Path
import dev.tilemap.spi.LineStroke

/** A range in final paint order. Each road is a separate contour, never a connecting edge. */
internal class MotionPath(val owner: RoadMotion, val end: Int, val path: Path)

// A small number of disjoint contours is still expensive on Android. In particular,
// grouping by four was slower than drawing separately on both measured networks.
private const val MIN_REDUCTION = 6
private const val MAX_SEGMENTS = 128

private class CandidateLayer(private val minimum: Int) {
    var roads = 0
    var paths = 0
    val worthwhile get() = roads >= minimum && roads / MIN_REDUCTION >= paths
}

/** Plan groups on projected geometry at the lowest scale for which we will reuse them. */
internal fun planMotionPaths(
    lines: List<LineStroke>, sx: Double, sy: Double, density: Float
): IntArray {
    val ends = IntArray(lines.size)
    val counts = mutableMapOf<RoadMotion, CandidateLayer>()
    val boxes = DoubleArray(4 * 32)
    var start = 0
    while (start < lines.size) {
        val first = lines[start]
        val owner = first.roadOwner as? RoadMotion
        if (owner?.config == null) {
            start++
            continue
        }
        val stats = counts.getOrPut(owner) { CandidateLayer(owner.config.minRoads) }
        val margin = first.width.value * density * .5 + 1.0
        var end = start
        var segments = 0
        while (end < lines.size && end - start < owner.config.maxGroupSize) {
            val line = lines[end]
            if (line.renderGroup !== first.renderGroup || line.color.alpha != 1f || line.color != first.color ||
                line.trackStore() != null ||
                line.width != first.width || line.zIndex != first.zIndex ||
                line.points.lastIndex > MAX_SEGMENTS - segments) break

            // Stroke radius plus a pixel for antialiasing, at both sides of each box.
            var left = Double.POSITIVE_INFINITY
            var top = Double.POSITIVE_INFINITY
            var right = Double.NEGATIVE_INFINITY
            var bottom = Double.NEGATIVE_INFINITY
            for (point in line.points) {
                left = minOf(left, point.x)
                right = maxOf(right, point.x)
                top = minOf(top, point.y)
                bottom = maxOf(bottom, point.y)
            }
            left = left * sx - margin
            right = right * sx + margin
            top = top * sy - margin
            bottom = bottom * sy + margin
            val slot = (end - start) * 4
            if ((0 until slot step 4).any { k ->
                left <= boxes[k+1] && right >= boxes[k] && top <= boxes[k+3] && bottom >= boxes[k+2]
            }) break
            boxes[slot] = left
            boxes[slot+1] = right
            boxes[slot+2] = top
            boxes[slot+3] = bottom
            segments += line.points.lastIndex
            end++
        }
        // A transparent or very long first stroke always stays independent.
        if (end == start) end++
        stats.roads += end - start
        stats.paths++
        if (end > start + 1) ends[start] = end
        start = end
    }
    for (i in ends.indices) if (ends[i] != 0 && counts[lines[i].roadOwner]?.worthwhile != true) {
        ends[i] = 0
    }
    return ends
}

/** Reuse one plan for the current sorted list, local coordinate plane and density. */
internal class MotionPaths(lines: List<LineStroke>) {
    private val owners = buildSet {
        for (line in lines) (line.roadOwner as? RoadMotion)?.takeIf { it.config != null }?.let { add(it) }
    }
    private var paths: Array<MotionPath?>? = null
    private var minScale = 0.0
    private var dpi = 0f

    fun active(
        lines: List<LineStroke>, plane: LocalPlane, scale: Double, density: Float,
        original: (Int) -> Path
    ): Array<MotionPath?>? {
        if (owners.none { it.moving }) return null
        if (paths == null || scale < minScale || density != dpi) {
            // A smaller scale can move two previously separate strokes into contact.
            // Use conservative bands instead of rebuilding for every pinch frame.
            val factor = scale / plane.scale
            minScale = plane.scale * when {
                factor >= 1.0 -> 1.0
                factor >= .5 -> .5
                else -> .25
            }
            dpi = density
            val ends = planMotionPaths(lines, plane.grid.widthPx * minScale, plane.grid.heightPx * minScale, density)
            paths = Array(lines.size) { start ->
                val end = ends[start]
                if (end == 0) null else {
                    val path = Path()
                    for (j in start until end) path.addPath(original(j))
                    MotionPath(lines[start].roadOwner as RoadMotion, end, path)
                }
            }
        }
        return paths
    }
}
