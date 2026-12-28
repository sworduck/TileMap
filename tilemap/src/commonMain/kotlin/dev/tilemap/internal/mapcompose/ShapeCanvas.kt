package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.tilemap.TileGrid
import dev.tilemap.TileMapState
import dev.tilemap.UnitPoint
import dev.tilemap.internal.camera.Geometry
import dev.tilemap.internal.engine.ui.state.ZoomPanRotateState
import dev.tilemap.internal.scene.*
import dev.tilemap.internal.session.MapSession
import kotlin.math.*

@Composable
internal fun ShapeCanvas(
    shapes: List<ShapeSpec>, grid: TileGrid, camera: ZoomPanRotateState, state: TileMapState<*>,
) {
    val cache = remember(camera, grid) { PolygonPathCache() }
    val path = remember { Path() }
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        val scale = camera.scale
        val sx = scale * grid.widthPx
        val sy = scale * grid.heightPx
        val x = camera.scrollX
        val y = camera.scrollY
        val reuse = cache.beginFrame(sx, sy, x, y, state.isViewportSettled)
        // Subtract the scroll offset in double precision before converting to Canvas floats.
        clipRect(max(0.0, -x).toFloat(), max(0.0, -y).toFloat(),
            min(size.width.toDouble(), sx - x).toFloat(), min(size.height.toDouble(), sy - y).toFloat()) {
            // One translation per contiguous run, preserving order across circles,
            // oversized polygons and uncached paths. clipRect restores the final transform.
            var translated = false
            for (shape in shapes) {
                val paint = shape.paint
                val bounds = shape.geometry.bounds
                val margin = paint.strokeRadius * density
                // A moved point can bring an otherwise off-screen polygon into view.
                val edit = shape.preview?.invoke()
                if (edit == null && (bounds.right * sx < x - margin || bounds.bottom * sy < y - margin ||
                    bounds.left * sx > x + size.width + margin || bounds.top * sy > y + size.height + margin)) continue
                val stroke = if (margin > 0) Stroke(paint.width.toPx(), join = StrokeJoin.Round) else null
                val geometry = shape.geometry
                val cached = if (reuse && edit == null && geometry is PolygonRegion) cache.pathFor(geometry) else null
                if (translated != (cached != null)) {
                    if (translated) drawContext.canvas.translate(-cache.dx, -cache.dy)
                    else drawContext.canvas.translate(cache.dx, cache.dy)
                    translated = !translated
                }
                when (geometry) {
                    is PixelDisk -> {
                        val center = Offset((geometry.center.x * sx - x).toFloat(), (geometry.center.y * sy - y).toFloat())
                        val radius = (geometry.radius * scale).toFloat()
                        if (paint.fill.alpha > 0f) drawCircle(paint.fill, radius, center)
                        if (stroke != null) drawCircle(paint.stroke, radius, center, style = stroke)
                    }
                    is PathRegion -> {
                        val fill = edit?.fillColor ?: paint.fill
                        if (edit != null && fill.alpha > 0f) {
                            path.project(geometry.rings(sx), sx, sy, x, y, edit)
                            drawPath(path, fill)
                        }
                        if (edit == null || stroke != null) {
                            val outline = cached ?: path.apply { project(geometry.rings(sx), sx, sy, x, y) }
                            if (edit == null && fill.alpha > 0f) drawPath(outline, fill)
                            if (stroke != null) drawPath(outline, paint.stroke, style = stroke)
                        }
                    }
                }
            }
        }
        if (reuse) cache.endFrame()
    }
}

private class FocusTarget(val shape: ShapeSpec) {
    var point: UnitPoint? = null
}

// Semantics and keyboard only. A rectangular pointer target would steal taps in holes,
// outside concave boundaries and on any overlapping lines.
@Composable
internal fun ShapeInputs(shapes: List<ShapeSpec>, session: MapSession<*>, view: () -> Geometry?) {
    if (shapes.none { it.label != null }) return
    val anchors = remember { ShapeAnchors() }
    Layout(content = {
        for (shape in shapes) {
            val label = shape.label ?: continue
            key(shape.id) {
                val target = remember(shape) { FocusTarget(shape) }
                val input = if (shape.click == null) Modifier.clearAndSetSemantics { contentDescription = label }
                else mapObjectInput(gestures = true, label) {
                    val point = target.point
                    point != null && session.activateShape(shape.id, shape.geometry, point)
                }
                Box(Modifier.layoutId(target).then(input))
            }
        }
    }) { children, constraints ->
        val side = 48.dp.roundToPx().coerceAtMost(min(constraints.maxWidth, constraints.maxHeight))
        val nodes = children.map { it.layoutId as FocusTarget to it.measure(Constraints.fixed(side, side)) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            anchors.clear()
            val camera = view()
            for (index in nodes.indices.reversed()) {
                val (target, node) = nodes[index]
                target.point = camera?.let { anchors.place(target.shape, it, side) }
                val point = target.point ?: continue
                val anchor = checkNotNull(camera).project(point)
                node.place((anchor.x - side / 2f).roundToInt(), (anchor.y - side / 2f).roundToInt(), index.toFloat())
            }
        }
    }
}
