package dev.tilemap.roads

import androidx.compose.runtime.RememberObserver
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import dev.tilemap.TileGrid
import dev.tilemap.UnitPoint
import dev.tilemap.spi.ExperimentalLineRendering
import dev.tilemap.spi.setProjectedLine
import dev.tilemap.spi.LineBatchRenderer
import dev.tilemap.spi.LineStroke
import kotlin.math.abs

// The factory is shared across layers. Geometry and paint belong to one mounted map only.
internal val roadRenderer: () -> LineBatchRenderer = ::RoadRenderer

internal fun roadPaint() = Paint().apply {
    style = PaintingStyle.Stroke
    isAntiAlias = true
    strokeCap = StrokeCap.Round
    strokeJoin = StrokeJoin.Round
}

internal class RoadRenderer : LineBatchRenderer, RememberObserver {
    private val polylines = polylineRecorder?.let { PolylineCache(it) }
    private val blockPaint by lazy(LazyThreadSafetyMode.NONE) { roadPaint() }

    // BatchCanvas remembers the renderer for the lifetime of this map's line layer.
    override fun onRemembered() = Unit
    override fun onForgotten() { polylines?.clear() }
    override fun onAbandoned() { polylines?.clear() }

    private val paint = roadPaint()
    private var runs = emptyList<PanRun>()
    private var tints = emptyList<TintRun>()
    private var pathVersion = Any()
    private var tracks = emptyMap<RoadMotion, List<TrackInput>>()
    // Packed two-point roads submit their coordinates directly. Do not allocate a native
    // Path until a hit on a fallback (software canvas, clipping, grouping) actually needs it.
    private class Shape(val points: List<UnitPoint>) {
        private var cached: Path? = null
        fun path(local: LocalPlane): Path = cached ?: local.path(points).also { cached = it }
    }
    private var ordered = emptyList<Shape>()
    private var input: List<LineStroke>? = null
    private var widest = 0f
    private var plane: LocalPlane? = null
    private var motion: MotionPaths? = null
    private var packets: Array<SegmentBatch?>? = null

    // Paint-only updates keep the entire list. A change in the middle shares
    // both ends. Build a temporary ID lookup only for a reordered middle range.
    private fun updatePaths(lines: List<LineStroke>, local: LocalPlane) {
        val prior = if (local === plane) input.orEmpty() else emptyList()
        val common = minOf(lines.size, prior.size)
        fun same(i: Int, old: Int) = lines[i].points === prior[old].points && lines[i].id == prior[old].id
        var first = 0
        while (first < common && same(first, first)) first++
        if (first == lines.size && first == prior.size && local === plane) return
        var tail = 0
        while (tail < common - first && same(lines.lastIndex - tail, prior.lastIndex - tail)) tail++
        val paths = ArrayList<Shape>(lines.size)
        for (i in 0 until first) paths.add(ordered[i])
        var lookup: HashMap<String, Shape>? = null
        val end = prior.size - tail
        for (i in first until lines.size - tail) {
            val line = lines[i]
            val previous = when {
                first == end -> null
                i < end && prior[i].id == line.id -> ordered[i]
                else -> {
                    val table = lookup ?: HashMap<String, Shape>(end - first).also { map ->
                        for (j in first until end) map[prior[j].id] = ordered[j]
                        lookup = map
                    }
                    table[line.id]
                }
            }
            paths.add(if (previous != null && previous.points === line.points) previous
                else Shape(line.points))
        }
        for (i in end until prior.size) paths.add(ordered[i])
        ordered = paths
        plane = local
    }

    override fun DrawScope.draw(
        lines: List<LineStroke>, grid: TileGrid, scale: Double, scrollX: Double, scrollY: Double
    ) {
        if (lines !== input) widest = lines.maxOfOrNull { it.width.value } ?: 0f
        val cx = (scrollX + size.width / 2.0) / scale
        val cy = (scrollY + size.height / 2.0) / scale
        // Includes a full stroke outside the viewport, even during rotation or a resize.
        val radius = (size.width + size.height + widest * density).toDouble()
        val old = plane
        val local = roadPlane(old, grid, cx, cy, scale, radius, widest * density,
            legacyPathLimit(drawContext.canvas))

        if (lines !== input || local !== old) {
            val previous = ordered
            val before = input
            updatePaths(lines, local)
            if (segmentWriter != null) {
                packets = segmentBatches(lines, local, before, if (old === local) packets else null)
            }
            polylines?.update(lines, if (local === old) before else null)
            val cached = if (lines.any { it.roadOwner is TintStore }) tintRuns(lines) else emptyList()
            for (oldRun in tints) if (cached.none { it.store === oldRun.store }) oldRun.store.clear()
            tints = cached
            if (cached.isNotEmpty() && (ordered !== previous || before == null ||
                    lines.indices.any { before[it].width != lines[it].width || before[it].renderGroup !== lines[it].renderGroup })) pathVersion = Any()
            val hasMotion = lines.any { it.roadOwner is RoadMotion }
            for (owner in tracks.keys) owner.tracks?.clear()
            tracks = if (hasMotion && lines.any { (it.roadOwner as? RoadMotion)?.tracks != null })
                trackInputs(lines) else emptyMap()
            motion = if (hasMotion) MotionPaths(lines) else null
            runs = if (hasMotion && lines.any { (it.roadOwner as? RoadMotion)?.pan != null })
                panRuns(lines) else emptyList()
        }
        input = lines
        for ((owner, inputs) in tracks) {
            owner.tracks?.update(inputs, local, scale, owner.moving)
        }
        val batches = packets
        if (runs.isEmpty() && tints.isEmpty()) {
            val grouped = motion?.active(lines, local, scale, density) { ordered[it].path(local) }
            drawRange(lines, local, scale, scrollX, scrollY, 0, lines.size, grouped)
            return
        }

        // Only request grouping if a range actually needs the fallback. A cache hit
        // on a full layer must not run the grouping planner on the first pan.
        var planned = false
        var groups: Array<MotionPath?>? = null
        fun fallback(start: Int, end: Int) {
            if (start == end) return
            if (!planned) {
                groups = motion?.active(lines, local, scale, density) { ordered[it].path(local) }
                planned = true
            }
            var from = start
            for (tint in tints) {
                if (tint.start < start || tint.end > end) continue
                if (from < tint.start) drawRange(lines, local, scale, scrollX, scrollY, from, tint.start, groups)
                val saved = ordered
                val used = tint.store.draw(this, tint, pathVersion, scale, scrollX, scrollY) {
                    drawRange(lines, local, scale, scrollX, scrollY, tint.start, tint.end,
                        null, saved, recording = true, batches = batches)
                }
                if (!used) drawRange(lines, local, scale, scrollX, scrollY, tint.start, tint.end, null)
                from = tint.end
            }
            if (from < end) drawRange(lines, local, scale, scrollX, scrollY, from, end, groups)
        }
        var cursor = 0
        val shapes = ordered
        for (run in runs) {
            fallback(cursor, run.start)
            val detail = run.owner.tracks?.stationary
            val used = checkNotNull(run.owner.pan).draw(this, run, lines, local, scale, scrollX, scrollY, detail) { margin ->
                drawRange(lines, local, scale, scrollX - margin, scrollY - margin,
                    run.start, run.end, null, shapes, detail, recording = true, batches = batches)
            }
            if (!used) fallback(run.start, run.end)
            cursor = run.end
        }
        fallback(cursor, lines.size)
    }

    private fun DrawScope.drawRange(
        lines: List<LineStroke>, local: LocalPlane, scale: Double, scrollX: Double, scrollY: Double,
        start: Int, end: Int, grouped: Array<MotionPath?>?, shapes: List<Shape> = ordered,
        detail: TrackDetail? = null, recording: Boolean = false,
        batches: Array<SegmentBatch?>? = packets
    ) {
        val factor = (scale / local.scale).toFloat()
        withTransform({
            translate((local.x * scale - scrollX).toFloat(), (local.y * scale - scrollY).toFloat())
            scale(factor, factor, Offset.Zero)
        }) {
            drawIntoCanvas { canvas ->
                val blocks = if (recording) null else polylines?.blocks
                var previous: LineStroke? = null
                var index = start
                while (index < end) {
                    val line = lines[index]
                    if (previous == null || line.color != previous.color) paint.color = line.color
                    if (previous == null || line.width != previous.width) paint.strokeWidth = line.width.toPx() / factor
                    val part = grouped?.get(index)
                    val batch = batches?.get(index)
                    val block = blocks?.get(index)
                    if (batch != null && batch.canDraw(index, end, grouped) &&
                        segmentWriter?.draw(canvas, batch.points, paint) == true) {
                        index = batch.end
                    } else if (block != null && block.end <= end &&
                        block.recording.draw(canvas, size.width.toInt(), size.height.toInt(), paint.strokeWidth) { output ->
                            // A separate paint keeps the outer loop's color comparison valid on cache hits and misses.
                            val brush = blockPaint
                            brush.strokeWidth = paint.strokeWidth
                            for (i in index until block.end) {
                                brush.color = lines[i].color
                                output.drawPath(shapes[i].path(local), brush)
                            }
                        }) {
                        index = block.end
                    } else if (part != null && part.owner.moving) {
                        canvas.drawPath(part.path, paint)
                        index = part.end
                    } else {
                        val reduced = when {
                            recording -> detail
                            tracks.isEmpty() -> null
                            else -> (line.roadOwner as? RoadMotion)?.tracks?.active
                        }
                        canvas.drawPath(reduced?.get(index)?.path ?: shapes[index].path(local), paint)
                        index++
                    }
                    previous = line
                }
            }
        }
    }
}

internal expect fun legacyPathLimit(canvas: Canvas): Int

// The projection clips legs in Double and emits disconnected contours in a single Path.
// Leave headroom for stroke expansion, antialiasing and integer texture alignment. For
// large windows reduce local units and compensate with the existing Canvas transform.
internal fun roadPlane(
    old: LocalPlane?, grid: TileGrid, cx: Double, cy: Double, scale: Double,
    radius: Double, strokePx: Float, textureLimit: Int
): LocalPlane {
    val budget = textureLimit * .5 - 8.0
    if (old != null && old.covers(grid, cx, cy, scale, radius) &&
        (textureLimit == 0 || old.edge + 3.0 * strokePx * old.scale / scale <= budget)) return old
    if (textureLimit == 0) return LocalPlane(grid, cx, cy, scale, maxOf(8192.0, radius * 2.0))
    val ratio = minOf(1.0, budget / (radius * 1.25 + 6.0 * strokePx))
    return LocalPlane(grid, cx, cy, scale * ratio, budget - 6.0 * strokePx * ratio)
}

/**
 * Cache coordinates in local display pixels. The same paths survive small pans and zooms.
 * Clip exceptionally long legs in Double before sending them to the Float rasterizer.
 * A clipped endpoint always lies beyond the visible canvas including the stroke.
 */
internal class LocalPlane(
    val grid: TileGrid, val x: Double, val y: Double, val scale: Double, val edge: Double
) {
    fun covers(next: TileGrid, cx: Double, cy: Double, zoom: Double, radius: Double): Boolean =
        grid == next && zoom / scale in 0.25..4.0 &&
            (maxOf(abs(x - cx), abs(y - cy)) + radius / zoom) * scale <= edge

    // Keep the same Double subtraction and scaling as setProjectedLine. Use the original
    // clipping implementation for anything leaving the local plane, including long crossings.
    fun writeSegment(points: List<UnitPoint>, target: FloatArray, offset: Int): Boolean {
        for (i in 0..1) {
            val point = points[i]
            val px = (point.x * grid.widthPx - x) * scale
            val py = (point.y * grid.heightPx - y) * scale
            if (!(abs(px) <= edge && abs(py) <= edge)) return false
            target[offset + 2*i] = px.toFloat()
            target[offset + 2*i + 1] = py.toFloat()
        }
        return target[offset] != target[offset+2] || target[offset+1] != target[offset+3]
    }

    @OptIn(ExperimentalLineRendering::class)
    fun path(points: List<UnitPoint>): Path = Path().apply {
        setProjectedLine(points, grid, x, y, scale, edge)
    }
}
