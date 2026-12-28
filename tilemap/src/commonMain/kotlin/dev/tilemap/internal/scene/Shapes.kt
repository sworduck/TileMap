package dev.tilemap.internal.scene

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import dev.tilemap.*
import dev.tilemap.internal.camera.Geometry
import kotlin.math.*

internal interface ShapeHost<P : Any> {
    fun addShape(
        id: String, input: ShapeInput<P>, paint: ShapePaint, label: String?, click: ((P) -> Unit)?,
        preview: (() -> PolygonVertexPreview<P>?)?
    )
}

internal class ShapePaint(
    val fill: Color, val stroke: Color, val width: Dp, val z: Float,
    val area: ShapeHitArea, val tolerance: Dp
) {
    init {
        require(fill.isSpecified && stroke.isSpecified) { "Use Color.Transparent to omit fill or stroke" }
        require(width.value.isFinite() && width.value >= 0f) { "Invalid strokeWidth" }
        require(z.isFinite()) { "Invalid shape zIndex" }
        require(tolerance.value.isFinite() && tolerance.value >= 0f) { "Invalid hitTolerance" }
    }
    val strokeRadius = if (stroke.alpha > 0f) width.value / 2.0 else 0.0
}

internal class ShapeSpec(
    val id: String, val geometry: ShapeGeometry, val paint: ShapePaint, val label: String?,
    val click: ((UnitPoint) -> Unit)?,
    val preview: (() -> PolygonVertexPreview<UnitPoint>?)? = null
)

internal class CachedShape(val input: ShapeInput<*>, val geometry: ShapeGeometry?, val space: MapSpace<*>)

// Iterate in reverse paint order. Bounds reject misses before looking at any vertices.
internal fun List<ShapeSpec>.findShape(point: UnitPoint, view: Geometry): ShapeSpec? {
    for (i in indices.reversed()) {
        val shape = this[i]
        if (shape.click != null && shape.contains(point, view)) return shape
    }
    return null
}

internal fun ShapeSpec.contains(p: UnitPoint, view: Geometry): Boolean {
    val reach = (paint.strokeRadius + paint.tolerance.value) * view.frame.insets.density
    val bounds = geometry.bounds
    val sx = view.sx
    val sy = view.sy
    if ((bounds.left - p.x) * sx > reach || (p.x - bounds.right) * sx > reach ||
        (bounds.top - p.y) * sy > reach || (p.y - bounds.bottom) * sy > reach) return false
    val filled = paint.area == ShapeHitArea.FillAndStroke
    return when (val shape = geometry) {
        is PixelDisk -> {
            val distance = hypot((p.x - shape.center.x) * sx, (p.y - shape.center.y) * sy)
            val r = shape.radius * view.position.scale
            distance <= r + reach && (filled || distance >= r - reach)
        }
        is PathRegion -> shape.rings(sx).contains(p, sx, sy, reach, filled)
    }
}

// Even-odd crossings match the Canvas fill. Measure the nearest segment (including the
// closing edge of each ring) in screen pixels so tolerance works on rectangular images.
private fun Rings.contains(p: UnitPoint, sx: Double, sy: Double, reach: Double, filled: Boolean): Boolean {
    var inside = false
    for (ring in coordinates) {
        var ax = (ring[ring.size - 2] - p.x) * sx
        var ay = (ring.last() - p.y) * sy
        for (i in ring.indices step 2) {
            val bx = (ring[i] - p.x) * sx
            val by = (ring[i + 1] - p.y) * sy
            val dx = bx - ax
            val dy = by - ay
            if ((ay > 0) != (by > 0) && ax - ay * dx / dy > 0) inside = !inside
            val length = dx * dx + dy * dy
            val f = if (length == 0.0) 0.0 else (-(ax * dx + ay * dy) / length).coerceIn(0.0, 1.0)
            val x = ax + f * dx
            val y = ay + f * dy
            if (x * x + y * y <= reach * reach + 1e-12) return true
            ax = bx
            ay = by
        }
    }
    return filled && inside
}
