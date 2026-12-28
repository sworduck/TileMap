package dev.tilemap.internal.scene

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import dev.tilemap.LineCanvasCachePolicy
import dev.tilemap.TileGrid
import dev.tilemap.UnitPoint
import dev.tilemap.spi.ExperimentalLineRendering
import dev.tilemap.spi.LineBatchRenderer
import dev.tilemap.spi.LineStroke
import dev.tilemap.spi.appendProjectedLegs
import dev.tilemap.spi.setProjectedLine
import kotlin.math.abs
import kotlin.math.hypot

internal val sharedLineRenderer = SharedLineRendererFactory(LineCanvasCachePolicy())

// Equal policies must not replace the remembered renderer on each scene rebuild.
internal data class SharedLineRendererFactory(val policy: LineCanvasCachePolicy) : () -> LineBatchRenderer {
    override fun invoke(): LineBatchRenderer = SharedLineRenderer(policy)
}

internal class SharedLineRenderer(private val policy: LineCanvasCachePolicy) : LineBatchRenderer {
    // The public renderer SPI does not carry a rotation. Only BatchCanvas can
    // opt into tighter bounds when its actual camera has no rotation.
    var axisAligned = false

    private class Entry(val id: String, var points: List<UnitPoint>, var index: Int) {
        var path = Path()
        var edges: LocalLineEdges? = null
        var gap: IntRange? = null
        var window: Rect? = null

        fun update(line: LineStroke, local: Plane, view: ContourView) {
            val nextGap = (line.renderGroup as? LineGap)?.segments
            val route = line.points as? ProjectedRoute
            val priorWindow = window
            window = null
            if (route == null) {
                edges = null
                local.project(line, path)
            } else {
                val commands = edges ?: LocalLineEdges().also { edges = it }
                val unchanged = commands.update(route, local)
                if (nextGap == null && route.first() == route.last()) {
                    val bounds = view.padded()
                    if (points.size > route.size) path = Path() else path.rewind()
                    if (commands.appendContour(path, bounds)) window = bounds
                    else commands.append(path, 0, route.lastIndex)
                } else {
                    val previousEnd = gap?.first ?: points.lastIndex
                    val end = nextGap?.first ?: route.lastIndex
                    // A culled contour is never a complete prefix of a gapped line.
                    val keep = priorWindow == null && previousEnd <= unchanged && previousEnd <= end
                    if (!keep) {
                        if (points.size > route.size) path = Path() else path.rewind()
                    }
                    commands.append(path, if (keep) previousEnd else 0, end, keep)
                }
            }
            points = line.points
            gap = nextGap
        }
    }

    // The lookup table is only used while reconciling a changed scene. Camera-only
    // draws walk the sparse, ordered list, with no per-stroke hash lookups.
    private val byId = HashMap<String, Entry>()
    private val ordered = ArrayList<Entry>()
    private val paint = Paint().apply {
        style = PaintingStyle.Stroke
        strokeCap = StrokeCap.Round
        strokeJoin = StrokeJoin.Round
        isAntiAlias = true
    }
    private var previous: List<LineStroke>? = null
    private var plane: Plane? = null
    private var widest = 0f
    private val view = ContourView()
    private var hasContours = false

    override fun DrawScope.draw(
        lines: List<LineStroke>, grid: TileGrid, scale: Double, scrollX: Double, scrollY: Double
    ) {
        if (lines.isEmpty()) {
            byId.clear()
            ordered.clear()
            previous = null
            plane = null
            return
        }
        if (size.isEmpty() || scale <= 0.0) return
        if (previous !== lines) widest = lines.maxOf { it.width.value }
        val cx = (scrollX + size.width / 2) / scale
        val cy = (scrollY + size.height / 2) / scale
        // Include rotation and the entire stroke so clip endpoints stay outside the view.
        val radius = (size.width + size.height + widest * density).toDouble()
        val local = plane?.takeIf { it.covers(grid, cx, cy, scale, radius) }
            ?: Plane.create(grid, cx, cy, scale, radius)
        val factor = (scale / local.scale).toFloat()
        val dx = (local.x * scale - scrollX).toFloat()
        val dy = (local.y * scale - scrollY).toFloat()
        view.set(size.width, size.height, dx, dy, factor, widest * density, axisAligned)
        if (previous !== lines || local !== plane) {
            updatePaths(lines, local)
            previous = lines
            plane = local
        } else if (hasContours) {
            for (entry in ordered) {
                val window = entry.window ?: continue
                if (!view.coveredBy(window)) entry.update(lines[entry.index], local, view)
            }
        }

        withTransform({
            translate(dx, dy)
            scale(factor, factor, Offset.Zero)
        }) {
            drawIntoCanvas { canvas ->
                var next = 0
                var scratch: Path? = null
                for (index in lines.indices) {
                    val line = lines[index]
                    val entry = ordered.getOrNull(next)?.takeIf { it.index == index }
                    val path = if (entry != null) {
                        next++
                        entry.path
                    } else {
                        (scratch ?: Path().also { scratch = it }).also { local.project(line, it) }
                    }
                    paint.color = line.color
                    paint.strokeWidth = line.width.toPx() / factor
                    val gap = (line.renderGroup as? LineGap)?.segments
                    if (gap == null || gap.first > 0) canvas.drawPath(path, paint)
                    if (gap != null && gap.last + 1 < line.points.lastIndex) {
                        val tail = scratch ?: Path().also { scratch = it }
                        tail.rewind()
                        val start = gap.last + 1
                        entry?.edges?.append(tail, start, line.points.lastIndex)
                            ?: local.append(line, tail, start, line.points.lastIndex)
                        canvas.drawPath(tail, paint)
                    }
                }
            }
        }
    }

    private fun updatePaths(lines: List<LineStroke>, local: Plane) {
        if (policy.maxPaths == 0 || policy.maxVertices < 2) return
        hasContours = false
        var remaining = policy.maxVertices
        var resized: MutableMap<String, Entry>? = null
        if (ordered.isNotEmpty()) {
            // Reserve existing slots before admitting new lines. An insertion or z-order
            // change cannot evict an unchanged path just because it now paints later.
            for (entry in ordered) entry.index = -1
            var missing = ordered.size
            for (index in lines.indices) {
                val line = lines[index]
                val entry = byId[line.id] ?: continue
                // Reserve unchanged sizes first. Resized routes can reuse their edge
                // data if they still fit once all surviving slots are accounted for.
                if (entry.points.size == line.points.size) {
                    entry.index = index
                    remaining -= line.points.size
                } else if (entry.edges != null && line.points is ProjectedRoute) {
                    val candidates = resized ?: mutableMapOf<String, Entry>().also { resized = it }
                    candidates[line.id] = entry
                }
                if (--missing == 0) break
            }
            for (entry in ordered) if (entry.index < 0) byId.remove(entry.id)
            ordered.clear()
        }

        for (index in lines.indices) {
            if (ordered.size == byId.size && (remaining < 2 || ordered.size == policy.maxPaths)) break
            val line = lines[index]
            val entry = byId[line.id]
            if (entry != null) {
                // ProjectionCache returns the same immutable points for equal source
                // geometry. Style, click handlers and rank are not geometry versions.
                if (local !== plane || entry.points !== line.points ||
                    entry.gap != (line.renderGroup as? LineGap)?.segments ||
                    entry.window?.let { !view.coveredBy(it) } == true
                ) entry.update(line, local, view)
                if (entry.window != null) hasContours = true
                ordered.add(entry)
            } else if (byId.size < policy.maxPaths && line.points.size <= remaining) {
                val added = resized?.get(line.id) ?: Entry(line.id, line.points, index)
                added.index = index
                added.update(line, local, view)
                if (added.window != null) hasContours = true
                remaining -= line.points.size
                byId[line.id] = added
                ordered.add(added)
            }
        }
    }
}

// Bounds in the exact Float plane passed to Canvas. The map rotates around the
// viewport centre. Its half diagonal covers every angle without changing the SPI.
private class ContourView {
    private var x = 0f
    private var y = 0f
    private var halfWidth = 0f
    private var halfHeight = 0f

    fun set(
        width: Float, height: Float, dx: Float, dy: Float, factor: Float, stroke: Float, axisAligned: Boolean
    ) {
        x = (width * .5f - dx) / factor
        y = (height * .5f - dy) / factor
        // Include round joins and caps plus two screen pixels for anti-aliasing.
        val diagonal = if (axisAligned) 0f else hypot(width, height)
        halfWidth = (((if (axisAligned) width else diagonal) + stroke) * .5f + 2f) / factor
        halfHeight = (((if (axisAligned) height else diagonal) + stroke) * .5f + 2f) / factor
    }

    // Small pans reuse the path. Refit after zooming in instead of retaining
    // all commands from the previous overview indefinitely.
    fun padded(): Rect = Rect(
        x - halfWidth * 1.125f, y - halfHeight * 1.125f,
        x + halfWidth * 1.125f, y + halfHeight * 1.125f
    )

    fun coveredBy(bounds: Rect): Boolean =
        bounds.width <= halfWidth * 4f && bounds.height <= halfHeight * 4f &&
            x - halfWidth >= bounds.left && x + halfWidth <= bounds.right &&
            y - halfHeight >= bounds.top && y + halfHeight <= bounds.bottom
}

// Small images can use full-resolution coordinates directly. Rebase large maps near
// the camera before converting to Float, including when zoomed into a small image.
internal class Plane(
    val grid: TileGrid, val x: Double, val y: Double, val scale: Double, val edge: Double,
    val wholeGrid: Boolean = false
) {
    fun covers(next: TileGrid, cx: Double, cy: Double, zoom: Double, radius: Double): Boolean {
        if (grid != next || wholeGrid != useWholeGrid(next, zoom)) return false
        return wholeGrid || (zoom / scale in 0.25..4.0 &&
            (maxOf(abs(x - cx), abs(y - cy)) + radius / zoom) * scale <= edge)
    }

    @OptIn(ExperimentalLineRendering::class)
    fun project(line: LineStroke, path: Path) {
        val gap = (line.renderGroup as? LineGap)?.segments
        if (gap == null) {
            path.setProjectedLine(line.points, grid, x, y, scale, edge)
        } else {
            path.rewind()
            append(line, path, 0, gap.first)
        }
    }

    fun append(line: LineStroke, path: Path, first: Int, end: Int) {
        path.appendProjectedLegs(line.points, grid, x, y, scale, edge, first, end)
    }

    companion object {
        // Preserve the engine's rasterization for small images even when zoomed far out.
        // UnitPoint is normalized, so this branch never clips a leg or needs to rebase.
        private fun useWholeGrid(grid: TileGrid, zoom: Double) =
            maxOf(grid.widthPx, grid.heightPx) <= 65_536 && zoom <= 1.0

        fun create(grid: TileGrid, cx: Double, cy: Double, scale: Double, radius: Double): Plane {
            if (useWholeGrid(grid, scale)) {
                return Plane(grid, 0.0, 0.0, 1.0, 65_536.0, wholeGrid = true)
            }
            return Plane(grid, cx, cy, scale, maxOf(8192.0, radius * 2))
        }
    }
}
