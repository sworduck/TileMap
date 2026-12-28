package dev.tilemap.spi

import androidx.compose.ui.graphics.Path
import dev.tilemap.TileGrid
import dev.tilemap.UnitPoint
import kotlin.math.abs

/**
 * Replaces this path with a polyline in local pixels. Subtract the origin in Double
 * before conversion to Float. Legs leaving the local square are clipped separately
 * so the renderer never draws a shortcut between unrelated crossings.
 *
 * @param points Projected map coordinates in traversal order. Fewer than two clear the path.
 * @param grid Source grid shared by all points.
 * @param x Local origin X in full-resolution pixels.
 * @param y Local origin Y in full-resolution pixels.
 * @param scale Local pixels per full-resolution pixel at the time the path is built.
 * @param edge Half the local square size in local pixels. Include a stroke margin outside the view.
 */
@ExperimentalLineRendering
fun Path.setProjectedLine(
    points: List<UnitPoint>, grid: TileGrid, x: Double, y: Double, scale: Double, edge: Double
) {
    require(x.isFinite() && y.isFinite() && scale.isFinite() && scale > 0 && edge.isFinite() && edge > 0)
    rewind()
    if (points.size < 2) return
    appendProjectedLegs(points, grid, x, y, scale, edge, 0, points.lastIndex)
}

// Edge indices are half-open. Each invocation starts a new visible fragment.
internal fun Path.appendProjectedLegs(
    points: List<UnitPoint>, grid: TileGrid, x: Double, y: Double, scale: Double, edge: Double,
    first: Int, end: Int
) {
    var last = -2
    var connected = false
    projectLegs(points, grid, x, y, scale, edge, first, end) { index, ax, ay, bx, by, startInside, endInside ->
        if (last != index - 1 || !connected || !startInside) moveTo(ax, ay)
        lineTo(bx, by)
        last = index
        connected = endInside
    }
}

// Emit only visible edges. Clipping and rounding must match for full and partial updates.
internal inline fun projectLegs(
    points: List<UnitPoint>, grid: TileGrid, x: Double, y: Double, scale: Double, edge: Double,
    first: Int, end: Int,
    emit: (Int, Float, Float, Float, Float, Boolean, Boolean) -> Unit
) {
    if (first >= end) return
    val a = points[first]
    var ax = (a.x * grid.widthPx - x) * scale
    var ay = (a.y * grid.heightPx - y) * scale
    for (i in first until end) {
        val b = points[i + 1]
        val bx = (b.x * grid.widthPx - x) * scale
        val by = (b.y * grid.heightPx - y) * scale
        if (abs(ax) <= edge && abs(ay) <= edge && abs(bx) <= edge && abs(by) <= edge) {
            emit(i, ax.toFloat(), ay.toFloat(), bx.toFloat(), by.toFloat(), true, true)
        } else {
            clipLeg(i, ax, ay, bx, by, edge, emit)
        }
        ax = bx
        ay = by
    }
}

// Intersect the parametric segment with both axis intervals. Never connect two
// different boundary crossings when a polyline leaves and re-enters the clip box.
private inline fun clipLeg(
    index: Int, ax: Double, ay: Double, bx: Double, by: Double, edge: Double,
    emit: (Int, Float, Float, Float, Float, Boolean, Boolean) -> Unit
) {
    val dx = bx - ax
    val dy = by - ay
    var from = 0.0
    var to = 1.0
    if (dx == 0.0) {
        if (abs(ax) > edge) return
    } else {
        val a = (-edge - ax) / dx
        val b = (edge - ax) / dx
        from = maxOf(from, minOf(a, b))
        to = minOf(to, maxOf(a, b))
    }
    if (dy == 0.0) {
        if (abs(ay) > edge) return
    } else {
        val a = (-edge - ay) / dy
        val b = (edge - ay) / dy
        from = maxOf(from, minOf(a, b))
        to = minOf(to, maxOf(a, b))
    }
    if (from > to) return
    emit(index, (ax + dx * from).toFloat(), (ay + dy * from).toFloat(),
        (ax + dx * to).toFloat(), (ay + dy * to).toFloat(), from == 0.0, to == 1.0)
}
