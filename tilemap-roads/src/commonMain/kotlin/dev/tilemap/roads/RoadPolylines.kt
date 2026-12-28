package dev.tilemap.roads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Canvas
import dev.tilemap.spi.LineStroke

/**
 * Controls ordered recording of dense polyline networks on hardware-accelerated Android API 29+.
 * Each road keeps its original path, joins, alpha and hit geometry. Recording is enabled by default.
 * Other platforms, isolated long tracks, ordinary map polylines and layers with another active
 * drawing policy keep their existing rendering. Independent two-point roads use [withSegmentBatching].
 *
 * @param P Map coordinate type.
 * @param T Road model type.
 * @param enabled Set to false to bypass polyline recording for this layer.
 * @param minRoads Minimum consecutive eligible roads with the same layer and z-index, at least two.
 * @param maxRoadsPerBlock Maximum paths in a recording, from 2 to 256. Smaller blocks can reduce
 *     the cost of refreshing one road at the expense of more draw commands.
 */
@Composable
fun <P : Any, T : Any> RoadLayer<P,T>.withPolylineBatching(
    enabled: Boolean = true,
    minRoads: Int = 512,
    maxRoadsPerBlock: Int = 256
): RoadLayer<P,T> {
    require(minRoads >= 2) { "minRoads must be at least 2" }
    require(maxRoadsPerBlock in 2..256) { "maxRoadsPerBlock must be in 2..256" }
    val policy = if (enabled) PolylinePolicy(minRoads, maxRoadsPerBlock) else null
    val groups = rememberSegmentGroups(motion, tint, segments.limit, policy)
    return remember(this, groups) {
        RoadLayer(selected, index, width, hitTolerance, motion, tint, groups)
    }
}

internal data class PolylinePolicy(val minimum: Int, val limit: Int)
internal val DefaultPolylines = PolylinePolicy(512, 256)

internal interface PolylineRecording {
    fun draw(canvas: Canvas, width: Int, height: Int, stroke: Float, record: (Canvas) -> Unit): Boolean
    fun release()
}

internal expect val polylineRecorder: (() -> PolylineRecording)?

internal class PolylineBlock(val end: Int, val recording: PolylineRecording)

// Bound the number of native display lists and their input geometry per map. Remaining roads
// use the ordinary renderer without changing order. Never split a long track at a block boundary.
private const val MAX_BLOCKS = 128
private const val MAX_VERTICES = 262144
private const val MAX_PATH_POINTS = 256

internal class PolylineCache(private val create: () -> PolylineRecording) {
    var blocks: Array<PolylineBlock?>? = null
        private set

    fun clear() {
        blocks?.forEach { it?.recording?.release() }
        blocks = null
    }

    // Called only for a changed immutable scene or a new local projection. A shared identity
    // proves that the same projected path is still available. No scene or callbacks are retained.
    fun update(lines: List<LineStroke>, prior: List<LineStroke>?) {
        val old = blocks
        var next: Array<PolylineBlock?>? = null
        var remaining = MAX_VERTICES
        var count = 0
        var start = 0
        while (start < lines.lastIndex && count < MAX_BLOCKS) {
            val first = lines[start]
            val group = first.renderGroup as? SegmentGroup
            val policy = group?.polylines
            if (policy == null || group.owner != null || first.points.size !in 3..MAX_PATH_POINTS) {
                start++
                continue
            }
            var end = start + 1
            while (end < lines.size) {
                val line = lines[end]
                if (line.renderGroup !== group || line.zIndex != first.zIndex || line.width != first.width ||
                    line.points.size !in 3..MAX_PATH_POINTS) break
                end++
            }
            if (end - start >= policy.minimum) {
                while (start + 1 < end && count < MAX_BLOCKS) {
                    val stop = start + minOf(end - start, policy.limit)
                    var vertices = 0
                    for (i in start until stop) vertices += lines[i].points.size
                    if (vertices > remaining) break
                    remaining -= vertices
                    val cached = old?.getOrNull(start)
                    val reuse = cached?.end == stop && prior != null && (start until stop).all { i ->
                        val a = prior[i]
                        val b = lines[i]
                        a === b || (a.id == b.id && a.points === b.points && a.color == b.color &&
                            a.width == b.width && a.zIndex == b.zIndex && a.renderGroup === b.renderGroup)
                    }
                    if (next == null) next = arrayOfNulls(lines.size)
                    next[start] = if (reuse) cached else PolylineBlock(stop, create())
                    count++
                    start = stop
                }
            }
            start = end
        }
        old?.forEachIndexed { i, block ->
            if (block != null && next?.getOrNull(i) !== block) block.recording.release()
        }
        blocks = next
    }
}
