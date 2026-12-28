package dev.tilemap.internal.scene

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import dev.tilemap.UnitPoint
import dev.tilemap.MapBounds
import dev.tilemap.spi.LineHitIndex
import dev.tilemap.spi.LineStroke
import kotlin.math.sqrt
import dev.tilemap.internal.camera.Geometry

internal interface InteractiveLines<P : Any> {
    fun clickableLine(id: String, points: List<P>, color: Color, width: Dp, zIndex: Float,
                      tolerance: Dp, click: (P) -> Unit)
}

internal class PreparedLines(
    val strokes: List<LineStroke>, val tolerance: Dp, val click: ((Int, UnitPoint) -> Unit)?
) {
    fun test(hit: LineHit, i: Int, first: Int, limit: Int) {
        val action = click ?: return
        val line = strokes[i]
        if (hit.matches(line.points, line.zIndex, line.width, tolerance, first, limit)) {
            hit.accept(LineSpec(line.points, line.color, line.width, line.zIndex, tolerance, line.id,
                click = { point -> action(i, point) }))
        }
    }
}

internal class HitGroup(
    val start: Int, val end: Int, val index: LineHitIndex,
    val renderGroup: dev.tilemap.spi.LineRenderGroup? = null, val prepared: PreparedLines? = null
) {
    // Captured once for this snapshot. Passive lines never enlarge a query.
    private var radius = -1f

    var ordinaryStart = start
        private set

    fun measure(lines: List<LineSpec>, skipped: Int) {
        ordinaryStart = start - skipped
        if (prepared != null) {
            if (prepared.click != null) radius = prepared.strokes.first().width.value / 2 + prepared.tolerance.value
            return
        }
        for (i in ordinaryStart until end - skipped) {
            val line = lines[i]
            if (line.click != null) radius = maxOf(radius, line.width.value / 2 + line.tolerance.value)
        }
    }

    fun search(lines: List<LineSpec>, hit: LineHit) {
        if (radius < 0f) return
        val window = hit.window(radius)
        val complete = index.query(window) { offset, first, limit ->
            require(offset in 0 until end - start) { "Candidate outside its line group" }
            val i = ordinaryStart + offset
            val points = prepared?.strokes?.get(offset)?.points ?: lines[i].points
            require(first >= 0 && first < limit && limit < points.size) { "Invalid segment range" }
            if (prepared == null) hit.test(lines[i], first, limit)
            else prepared.test(hit, offset, first, limit)
        }
        if (!complete) {
            if (prepared == null) hit.scan(lines, ordinaryStart, ordinaryStart + (end - start))
            else for (i in prepared.strokes.indices) prepared.test(hit, i, 0, prepared.strokes[i].points.lastIndex)
        }
    }
}

internal fun LineBatch.selectLine(point: UnitPoint, view: Geometry): Boolean =
    findLine(point, view)?.let { it.click?.invoke(point); true } ?: false

internal fun LineBatch.findLine(point: UnitPoint, view: Geometry): LineSpec? {
    val hit = LineHit(point, view)
    var cursor = 0
    for (group in groups) {
        hit.scan(lines, cursor, group.ordinaryStart)
        group.search(lines, hit)
        cursor = group.ordinaryStart + if (group.prepared == null) group.end - group.start else 0
    }
    hit.scan(lines, cursor, lines.size)
    return hit.winner
}

internal fun hitLine(lines: Sequence<LineSpec>, p: UnitPoint, g: Geometry): Boolean {
    val hit = LineHit(p, g)
    for (line in lines) hit.test(line)
    return hit.dispatch()
}

// A single accumulator across ordinary lines, layers and indexed fragments.
// The index never retains callbacks or decides which item wins.
internal class LineHit(private val p: UnitPoint, private val g: Geometry) {
    private var closest = Double.POSITIVE_INFINITY
    private var top = Float.NEGATIVE_INFINITY
    var winner: LineSpec? = null
        private set

    fun window(radius: Float): MapBounds<UnitPoint> {
        val px = radius * g.frame.insets.density
        // Match the rounded Float square in the exact test. Round the bounding box
        // outwards too, so points exactly on a stroke edge survive normalized arithmetic.
        val reach = sqrt((px * px).toDouble())
        val x = reach / g.sx + 1e-12
        val y = reach / g.sy + 1e-12
        return MapBounds(UnitPoint(maxOf(0.0, p.x - x), maxOf(0.0, p.y - y)),
            UnitPoint(minOf(1.0, p.x + x), minOf(1.0, p.y + y)))
    }

    fun scan(lines: List<LineSpec>, start: Int, end: Int) {
        for (i in start until end) test(lines[i])
    }

    fun test(line: LineSpec, first: Int = 0, end: Int = line.points.lastIndex) {
        if (line.click == null) return
        if (matches(line.points, line.z, line.width, line.tolerance, first, end)) accept(line)
    }

    fun accept(line: LineSpec) { winner = line }

    fun matches(points: List<UnitPoint>, z: Float, width: Dp, extra: Dp, first: Int, end: Int): Boolean {
        if (z < top) return false
        var won = false
        val tolerance = (width.value / 2 + extra.value) * g.frame.insets.density
        for (i in first + 1..end) {
            val a = points[i-1]
            val b = points[i]
            val x = (p.x - a.x) * g.sx
            val y = (p.y - a.y) * g.sy
            val dx = (b.x - a.x) * g.sx
            val dy = (b.y - a.y) * g.sy
            val length = dx*dx + dy*dy
            val t = if (length == 0.0) 0.0 else ((x*dx + y*dy) / length).coerceIn(0.0,1.0)
            val ex = x - t*dx
            val ey = y - t*dy
            val distance = ex*ex + ey*ey
            // Two collinear segments of different lengths can differ by a few ulps at
            // the very same tap. Resolve sub-micropixel ties in the declared paint order.
            if (distance <= tolerance*tolerance && (z > top || distance <= closest + 1e-12)) {
                won = true
                closest = if (z > top) distance else minOf(closest, distance)
                top = z
            }
        }
        return won
    }

    fun dispatch(): Boolean {
        val action = winner?.click ?: return false
        action(p)
        return true
    }
}
