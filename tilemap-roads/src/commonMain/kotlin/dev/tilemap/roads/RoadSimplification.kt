package dev.tilemap.roads

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Path
import dev.tilemap.UnitPoint
import dev.tilemap.spi.LineStroke
import kotlinx.coroutines.*
import kotlin.math.ceil
import kotlin.math.log2
import kotlin.math.pow

/**
 * Reduces the number of vertices drawn for long, opaque, passive tracks.
 * Optional and disabled by default in [rememberRoads]. A non-null [roads] click handler
 * always disables simplification for that layer. The original paths remain in the index.
 *
 * @property tolerancePx Maximum projected centerline deviation in physical screen pixels.
 *     Must be positive and finite. Antialiasing may change the colors of edge pixels.
 * @property minSegments Minimum original segment count per track, at least two.
 * @property onlyWhileMoving Restore every original vertex when the camera stops.
 *     Set to false to allow reduced geometry on stationary frames as well.
 */
@Immutable
data class RoadSimplification(
    val tolerancePx: Double = 0.25,
    val minSegments: Int = 256,
    val onlyWhileMoving: Boolean = true
) {
    init {
        require(tolerancePx.isFinite() && tolerancePx > 0.0) { "tolerancePx must be positive and finite" }
        require(minSegments >= 2) { "minSegments must be at least 2" }
    }
}

private const val SPAN = 256

// Iterative Douglas-Peucker. Anchoring each block bounds worst-case work per vertex
// and keeps cancellation responsive, including for an adversarial zigzag.
internal fun reduceTrack(
    points: List<UnitPoint>, sx: Double, sy: Double, tolerance: Double,
    checkActive: () -> Unit = {}
): List<UnitPoint> {
    if (points.size < 3) return points
    val stack = IntArray(2 * (SPAN + 1))
    val reduced = ArrayList<UnitPoint>()
    reduced.add(points.first())
    val limit = tolerance * tolerance
    for (start in 0 until points.lastIndex step SPAN) {
        checkActive()
        var n = 0
        stack[n++] = start
        stack[n++] = start + minOf(points.lastIndex - start, SPAN)
        while (n > 0) {
            val end = stack[--n]
            val begin = stack[--n]
            val a = points[begin]
            val dx = (points[end].x - a.x) * sx
            val dy = (points[end].y - a.y) * sy
            val length2 = dx * dx + dy * dy
            var largest = limit
            var split = -1
            for (i in begin + 1 until end) {
                val x = (points[i].x - a.x) * sx
                val y = (points[i].y - a.y) * sy
                val t = if (length2 == 0.0) 0.0 else ((x * dx + y * dy) / length2).coerceIn(0.0, 1.0)
                val ex = x - t * dx
                val ey = y - t * dy
                val error = ex * ex + ey * ey
                if (error > largest) {
                    largest = error
                    split = i
                }
            }
            if (split == -1) {
                reduced.add(points[end])
            } else {
                // Visit the left half first, so no sorting or per-point keep array is needed.
                stack[n++] = split
                stack[n++] = end
                stack[n++] = begin
                stack[n++] = split
            }
        }
    }
    return if (reduced.size == points.size) points else reduced
}

// The upper end of a zoom band bounds the error at every smaller scale in the band.
internal fun trackScaleCeiling(scale: Double): Double {
    val power = 2.0.pow(ceil(log2(scale)))
    return if (power < scale) power * 2 else power
}

internal class ReducedTrack(val points: List<UnitPoint>, val path: Path)
internal typealias TrackDetail = Map<Int, ReducedTrack>
internal class TrackInput(val index: Int, val points: List<UnitPoint>)

internal fun LineStroke.trackStore(): TrackStore? {
    val store = (roadOwner as? RoadMotion)?.tracks ?: return null
    return store.takeIf { points.lastIndex >= it.config.minSegments && color.alpha == 1f }
}

@Composable
internal fun rememberTrackStore(config: RoadSimplification): TrackStore {
    val scope = rememberCoroutineScope()
    val store = remember(config) { TrackStore(config, scope) }
    DisposableEffect(store) { onDispose { store.clear() } }
    return store
}

/** One worker and one scale band per passive layer. No mutable UI path goes to the worker. */
internal class TrackStore(val config: RoadSimplification, private val scope: CoroutineScope) {
    private class Request(val upper: Double, val inputs: List<TrackInput>) {
        val key = Any()
        var result: TrackDetail? = null
    }

    // Observe a state created with the layer, never a new state born inside a draw.
    // A fast worker can finish before Compose has registered such a new draw dependency.
    private var published by mutableStateOf<Any?>(null, referentialEqualityPolicy())
    private var request: Request? = null
    private var job: Job? = null
    var active: TrackDetail? = null
        private set
    val ready get() = request?.result != null
    val stationary get() = if (config.onlyWhileMoving) null else active

    fun clear() {
        job?.cancel()
        job = null
        request = null
        active = null
    }

    fun update(inputs: List<TrackInput>, plane: LocalPlane, scale: Double, moving: Boolean) {
        var current = request
        if (current == null || current.inputs !== inputs || scale > current.upper || scale <= current.upper * .5) {
            clear()
            val upper = trackScaleCeiling(scale)
            val next = Request(upper, inputs)
            request = next
            current = next
            job = scope.launch {
                val prepared = withContext(Dispatchers.Default) {
                    val context = currentCoroutineContext()
                    val sx = plane.grid.widthPx * upper
                    val sy = plane.grid.heightPx * upper
                    buildMap {
                        for (input in inputs) {
                            val points = reduceTrack(input.points, sx, sy, config.tolerancePx) {
                                context.ensureActive()
                            }
                            if (points !== input.points) {
                                context.ensureActive()
                                put(input.index, ReducedTrack(points, plane.path(points)))
                            }
                        }
                    }
                }
                ensureActive()
                if (request === next) {
                    next.result = prepared
                    published = next.key
                }
            }
        }
        // Skipping the state read at rest also avoids a redraw when preparation finishes.
        active = if ((!config.onlyWhileMoving || moving) && published === current.key)
            current.result?.takeIf { it.isNotEmpty() } else null
    }
}

internal fun trackInputs(lines: List<LineStroke>): Map<RoadMotion, List<TrackInput>> {
    val layers = mutableMapOf<RoadMotion, MutableList<TrackInput>>()
    for (i in lines.indices) {
        val line = lines[i]
        if (line.trackStore() == null) continue
        val owner = line.roadOwner as RoadMotion
        layers.getOrPut(owner) { mutableListOf() }.add(TrackInput(i, line.points))
    }
    return layers
}
