package dev.tilemap.roads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Paint
import dev.tilemap.spi.LineRenderGroup
import dev.tilemap.spi.LineStroke

/**
 * Controls Android Canvas.drawLines for adjacent two-point roads of the same style.
 * Hardware-accelerated Android maps on API 29+ batch up to 256 segments by default. Other targets and
 * unsupported strokes keep their existing rendering. Matching colors include alpha.
 * Below API 29, enabling batching explicitly may change opaque edge pixels on legacy GPUs.
 * Translucent segments always use paths there. Selection, order and hits are unchanged.
 * This option is independent of [RoadGrouping], [RoadPanCache] and [withColorCache].
 *
 * @param P Map coordinate type.
 * @param T Road model type.
 * @param enabled Set to false to use the previous path renderer for this layer.
 * @param maxSegments Maximum number of independent segments per Android draw call, from 2 to 256.
 */
@Composable
fun <P : Any, T : Any> RoadLayer<P,T>.withSegmentBatching(
    enabled: Boolean = true,
    maxSegments: Int = 256
): RoadLayer<P,T> {
    require(maxSegments in 2..256) { "maxSegments must be in 2..256" }
    val limit = if (enabled) maxSegments else 0
    val groups = rememberSegmentGroups(motion, tint, limit, segments.polylines)
    return remember(this, groups) {
        RoadLayer(selected, index, width, hitTolerance, motion, tint, groups)
    }
}

// A stable layer identity separates adjacent layers even when neither has a cache.
// Keep it across item updates so unchanged LineStroke instances remain reusable.
internal class SegmentGroup(
    val owner: LineRenderGroup?, val limit: Int, val polylines: PolylinePolicy? = null
) : LineRenderGroup

internal class SegmentGroups(
    motion: RoadMotion?, tint: TintStore?, val limit: Int, val polylines: PolylinePolicy?
) {
    private fun token(owner: LineRenderGroup?): LineRenderGroup? =
        if (segmentWriter == null || (limit == 0 && (polylines == null || polylineRecorder == null))) owner
        else SegmentGroup(owner, limit, polylines)

    private val plain = token(tint)
    private val passive = if (motion == null) plain else token(motion)
    private val interactive = if (motion?.interactive === motion) passive else token(motion?.interactive)

    fun forLayer(active: Boolean, clickable: Boolean): LineRenderGroup? = when {
        !active -> plain
        clickable -> interactive
        else -> passive
    }
}

@Composable
internal fun rememberSegmentGroups(
    motion: RoadMotion?, tint: TintStore?, limit: Int = if (hasExactSegmentBatching) 256 else 0,
    polylines: PolylinePolicy? = DefaultPolylines
) = remember(motion, tint, limit, polylines) { SegmentGroups(motion, tint, limit, polylines) }

internal val LineStroke.roadOwner: LineRenderGroup?
    get() = when (val group = renderGroup) {
        is SegmentGroup -> group.owner
        else -> group
    }

internal fun interface SegmentWriter {
    fun draw(canvas: Canvas, points: FloatArray, paint: Paint): Boolean
}

internal expect val segmentWriter: SegmentWriter?
internal expect val hasExactSegmentBatching: Boolean

internal class SegmentBatch(val end: Int, val points: FloatArray) {
    // Grouped motion paths can start in the middle of a packet and end beyond it.
    fun canDraw(start: Int, limit: Int, motion: Array<MotionPath?>?): Boolean {
        if (end > limit) return false
        if (motion != null) {
            for (i in start until end) if (motion[i]?.owner?.moving == true) return false
        }
        return true
    }
}

/** Build once per sorted scene or plane. Never join separate contours or reorder by style. */
internal fun segmentBatches(
    lines: List<LineStroke>, plane: LocalPlane,
    prior: List<LineStroke>?, cached: Array<SegmentBatch?>?,
    allowTranslucent: Boolean = hasExactSegmentBatching
): Array<SegmentBatch?>? {
    var result: Array<SegmentBatch?>? = null
    var start = 0
    while (start < lines.lastIndex) {
        val first = lines[start]
        val group = first.renderGroup as? SegmentGroup
        if (group == null || group.limit == 0 || first.points.size != 2 ||
            (!allowTranslucent && first.color.alpha != 1f) || !first.color.colorSpace.isSrgb) {
            start++
            continue
        }
        var end = start + 1
        while (end < lines.size && end - start < group.limit) {
            val line = lines[end]
            if (line.renderGroup !== group || line.color != first.color || line.width != first.width ||
                line.zIndex != first.zIndex || line.points.size != 2) break
            end++
        }
        if (end == start + 1) {
            start++
            continue
        }
        val old = cached?.getOrNull(start)
        val reuse = old?.end == end && prior != null && (start until end).all { i ->
            prior[i].points === lines[i].points
        }
        val batch = if (reuse) old else projectBatch(lines, plane, start, end)
        if (batch != null) {
            if (result == null) result = arrayOfNulls(lines.size)
            result[start] = batch
        }
        start = end
    }
    return result
}

private fun projectBatch(lines: List<LineStroke>, plane: LocalPlane, start: Int, end: Int): SegmentBatch? {
    val buffer = FloatArray((end - start) * 4)
    for (i in start until end) {
        val points = lines[i].points
        val offset = (i - start) * 4
        // A clipped or degenerate pair keeps the original Path semantics for this packet.
        if (!plane.writeSegment(points, buffer, offset)) return null
    }
    return SegmentBatch(end, buffer)
}
