package dev.tilemap.internal.scene

import androidx.compose.ui.unit.IntOffset
import dev.tilemap.ShapeHitArea
import dev.tilemap.UnitPoint
import dev.tilemap.internal.camera.Geometry
import kotlin.math.*

// Prefer a visible interior point, otherwise use a real point on a visible edge. The
// bounding-box center alone can be outside a concave polygon or inside one of its holes.
internal fun ShapeSpec.representative(view: Geometry, boundaryOnly: Boolean = false): UnitPoint? {
    if (!view.visible) return null
    val l = view.start.x
    val t = view.start.y
    val r = view.end.x
    val b = view.end.y
    val box = geometry.bounds
    if (box.left > r || box.right < l || box.top > b || box.bottom < t) return null
    val center = when (val region = geometry) {
        is PixelDisk -> region.center
        is GeographicDisk -> region.center
        is PolygonRegion -> UnitPoint((box.left + box.right) / 2, (box.top + box.bottom) / 2)
    }
    val near = UnitPoint(center.x.coerceIn(l, r), center.y.coerceIn(t, b))
    if (!boundaryOnly && paint.area == ShapeHitArea.FillAndStroke && contains(near, view)) return near
    when (val region = geometry) {
        is PixelDisk -> {
            // The circle crosses the rectangle iff its radius is between the shortest
            // and longest distances. Solve the intersection along that segment.
            val fx = if (center.x < (l + r) / 2) r else l
            val fy = if (center.y < (t + b) / 2) b else t
            val x = (near.x - center.x) * view.sx
            val y = (near.y - center.y) * view.sy
            val dx = (fx - near.x) * view.sx
            val dy = (fy - near.y) * view.sy
            val radius = region.radius * view.position.scale
            val a = dx * dx + dy * dy
            val h = x * dx + y * dy
            val c = x * x + y * y - radius * radius
            if (a == 0.0 || c > 0.0 || a + 2 * h + c < 0.0) return null
            val f = ((sqrt(h * h - a * c) - h) / a).coerceIn(0.0, 1.0)
            return UnitPoint(near.x + f * (fx - near.x), near.y + f * (fy - near.y))
        }
        is PathRegion -> for (ring in region.rings(view.sx).coordinates) {
            var ax = ring[ring.size - 2]
            var ay = ring.last()
            for (i in ring.indices step 2) {
                val bx = ring[i]
                val by = ring[i + 1]
                if (bx in l..r && by in t..b) return UnitPoint(bx, by)
                // Test only the rectangle edges that this segment can cross.
                val dx = bx - ax
                val dy = by - ay
                if (dx != 0.0) {
                    val edge = if (dx > 0) l else r
                    val f = (edge - ax) / dx
                    val y = ay + f * dy
                    if (f in 0.0..1.0 && y in t..b) return UnitPoint(edge, y)
                }
                if (dy != 0.0) {
                    val edge = if (dy > 0) t else b
                    val f = (edge - ay) / dy
                    val x = ax + f * dx
                    if (f in 0.0..1.0 && x in l..r) return UnitPoint(x, edge)
                }
                ax = bx
                ay = by
            }
        }
    }
    return null
}

// Android removes a semantics node when another node fully covers its bounds. Keep
// the top shape's target in place and try other points on lower, concentric shapes.
// Only displaced targets require extra geometry checks. Pointer routing is unchanged.
internal class ShapeAnchors {
    private val occupied = HashSet<IntOffset>()

    fun clear() = occupied.clear()

    fun place(shape: ShapeSpec, view: Geometry, side: Int): UnitPoint? {
        val original = shape.representative(view) ?: return null
        fun claim(point: UnitPoint): Boolean {
            val anchor = view.project(point)
            return occupied.add(IntOffset((anchor.x - side / 2f).roundToInt(),
                (anchor.y - side / 2f).roundToInt()))
        }
        if (claim(original)) return original
        val pixel = view.project(original)
        var step = side
        while (step > 0) {
            for (direction in 0..3) {
                val dx = when (direction) { 0 -> -step; 1 -> step; else -> 0 }
                val dy = when (direction) { 2 -> -step; 3 -> step; else -> 0 }
                val candidate = view.unproject(androidx.compose.ui.geometry.Offset(pixel.x + dx, pixel.y + dy)) ?: continue
                if (candidate.x !in view.start.x..view.end.x || candidate.y !in view.start.y..view.end.y) continue
                if (shape.contains(candidate, view) && claim(candidate)) return candidate
            }
            step /= 2
        }
        val edge = shape.representative(view, boundaryOnly = true)
        return if (edge != null && claim(edge)) edge else original
    }
}
