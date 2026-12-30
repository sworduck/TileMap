package dev.tilemap.roads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.tilemap.TileMapState
import dev.tilemap.spi.LineStroke
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Opt-in cache for panning a dense road layer. A stationary map uses the recorded
 * vector commands. A translated preview can change antialiasing during motion.
 * A scale change or an unavailable preview falls back to regular road rendering.
 * The spatial index and the original segments are used for every tap.
 *
 * @property minRoads Minimum number of selected roads, including overscan. At least two.
 * @property padding Requested extra distance on each side of the cached image, in dp. Positive and finite.
 *     This does not change which roads are selected. Set the layer's overscan separately.
 * @property maxBytes Maximum estimated ARGB pixel bytes per layer, including padding.
 *     Must be positive. This excludes vector commands, temporary objects and driver allocations.
 * @property minPadding Smallest acceptable padding on each side, in dp. By default (null) the
 *     full [padding] must fit. A positive, finite value up to [padding] lets the cache shrink
 *     the margin to fit [maxBytes] and the texture size limit. Both margins round up to pixels.
 *     If the minimum cannot fit, drawing continues without a cache. The map keeps its resolution.
 */
@Immutable
data class RoadPanCache(
    val minRoads: Int = 5_000,
    val padding: Dp = 48.dp,
    val maxBytes: Long = 16L * 1024 * 1024,
    val minPadding: Dp? = null
) {
    init {
        require(minRoads >= 2) { "minRoads must be at least 2" }
        require(padding.value.isFinite() && padding.value > 0f) { "padding must be positive and finite" }
        require(maxBytes > 0) { "maxBytes must be positive" }
        require(minPadding == null || (minPadding.value.isFinite() &&
            minPadding.value > 0f && minPadding <= padding)) {
            "minPadding must be null or positive, finite and no greater than padding"
        }
    }
}

internal data class PanSize(val width: Int, val height: Int, val margin: Int) {
    val padded = IntSize(width + margin * 2, height + margin * 2)
}

private const val MAX_PAN_SIDE = 8192

internal fun RoadPanCache.sizeFor(size: Size, density: Float): PanSize? {
    if (!size.isSpecified || size.isEmpty() || !size.width.isFinite() || !size.height.isFinite() ||
        !density.isFinite() || density <= 0f) return null
    // Bound both dimensions before narrowing. Even extreme Dp and density values are valid inputs.
    if (size.width > MAX_PAN_SIDE || size.height > MAX_PAN_SIDE) return null
    val width = ceil(size.width).toInt()
    val height = ceil(size.height).toInt()
    val limit = (MAX_PAN_SIDE - maxOf(width, height)) / 2
    val requested = ceil(padding.value.toDouble() * density)
    val minimum = minPadding?.let { ceil(it.value.toDouble() * density) } ?: requested
    if (minimum > limit) return null

    fun fits(margin: Int): Boolean =
        (width + 2L * margin) * (height + 2L * margin) * 4L <= maxBytes

    var high = minOf(requested, limit.toDouble()).toInt()
    if (fits(high)) return PanSize(width, height, high)
    var low = minimum.toInt()
    if (low == high || !fits(low)) return null
    // The required byte count increases monotonically with the symmetric margin.
    while (low < high) {
        val mid = (low + high + 1) / 2
        if (fits(mid)) low = mid else high = mid - 1
    }
    return PanSize(width, height, low)
}

@Composable
internal fun rememberPanStore(state: TileMapState<*>, config: RoadPanCache): PanStore {
    val graphics = LocalGraphicsContext.current
    val scope = rememberCoroutineScope()
    val store = remember(state, graphics, config) { PanStore(config, graphics, scope) }
    DisposableEffect(store) { onDispose { store.dispose() } }
    return store
}

/** The renderer replaces this identity whenever paint order, geometry or style changes. */
internal class PanRun(val start: Int, val end: Int, val owner: RoadMotion)

// Cache each uninterrupted layer once. An interleaved layer must not jump over another
// layer or an ordinary polyline. In that case use the existing sorted renderer.
internal fun panRuns(lines: List<LineStroke>): List<PanRun> {
    val runs = mutableMapOf<RoadMotion, PanRun?>()
    var start = 0
    while (start < lines.size) {
        val owner = lines[start].roadOwner as? RoadMotion
        var end = start + 1
        while (end < lines.size && lines[end].renderGroup === lines[start].renderGroup) end++
        val store = owner?.pan
        if (store != null) {
            store.clear()
            runs[owner] = if (owner in runs || end - start < store.config.minRoads) null
                else PanRun(start, end, owner)
        }
        start = end
    }
    return runs.values.filterNotNull()
}

private class PanFrame(
    val run: PanRun, val size: PanSize, val density: Float, val direction: LayoutDirection,
    val scale: Double, val x: Double, val y: Double, val layer: GraphicsLayer, val detail: TrackDetail?
) {
    var image: ImageBitmap? = null
}

/** UI-owned. The worker only receives immutable stroke data and builds private drawing objects. */
internal class PanStore(
    val config: RoadPanCache,
    private val graphics: GraphicsContext,
    private val scope: CoroutineScope
) {
    private var frame: PanFrame? = null
    private var job: Job? = null
    private var disposed = false
    private val blit = Paint().apply { filterQuality = FilterQuality.Low }

    // A store belongs to one immutable config. Reuse negative results during motion, too.
    private var lastSize = Size.Unspecified
    private var lastDensity = Float.NaN
    private var lastViewport: PanSize? = null

    private fun viewportFor(size: Size, density: Float): PanSize? {
        if (lastSize != size || lastDensity != density) {
            lastSize = size
            lastDensity = density
            lastViewport = config.sizeFor(size, density)
        }
        return lastViewport
    }

    internal val ready get() = frame?.image != null
    internal val recorded get() = frame?.layer

    fun clear() {
        job?.cancel()
        job = null
        frame?.let { graphics.releaseGraphicsLayer(it.layer) }
        frame = null
    }

    fun dispose() {
        disposed = true
        clear()
    }

    fun draw(
        scope: DrawScope, run: PanRun, lines: List<LineStroke>, local: LocalPlane,
        scale: Double, x: Double, y: Double, detail: TrackDetail?, record: DrawScope.(Float) -> Unit
    ): Boolean = with(scope) {
        if (disposed) return false
        val viewport = viewportFor(size, density)
        val moving = run.owner.moving
        var current = frame
        if (current != null && (current.run !== run || current.size != viewport || current.detail !== detail ||
                current.scale != scale || current.density != density || current.direction != layoutDirection)) {
            clear()
            current = null
        }
        if (viewport == null) return false
        val margin = viewport.margin.toFloat()
        if (current != null && (abs(current.x - x) > margin || abs(current.y - y) > margin)) {
            if (moving) return false
            clear()
            current = null
        }
        if (current == null) {
            if (moving) return false
            val layer = graphics.createGraphicsLayer()
            val next = PanFrame(run, viewport, density, layoutDirection, scale, x, y, layer, detail)
            try {
                // Use the explicit overload, including on Android 13.
                layer.record(scope, layoutDirection, viewport.padded) { record(margin) }
            } catch (failure: Throwable) {
                graphics.releaseGraphicsLayer(layer)
                throw failure
            }
            current = next
            frame = next
            val dpi = density
            job = this@PanStore.scope.launch {
                val image = withContext(Dispatchers.Default) {
                    renderPreview(lines, run.start, run.end, local, viewport, scale, x, y, dpi, detail)
                }
                ensureActive()
                // Publishing does not invalidate a stationary frame. The next pan reads it.
                if (frame === next) next.image = image
            }
        }
        val offset = Offset((current.x - x - margin).toFloat(), (current.y - y - margin).toFloat())
        if (moving) {
            val image = current.image ?: return false
            drawIntoCanvas { it.drawImage(image, offset, blit) }
        } else {
            current.layer.translationX = offset.x
            current.layer.translationY = offset.y
            drawLayer(current.layer)
        }
        true
    }
}

private suspend fun renderPreview(
    lines: List<LineStroke>, start: Int, end: Int, local: LocalPlane, size: PanSize,
    scale: Double, x: Double, y: Double, density: Float, detail: TrackDetail?
): ImageBitmap? {
    val context = currentCoroutineContext()
    context.ensureActive()
    // The preview is expendable. Never discard the vector layer on allocation failure.
    val image = try {
        ImageBitmap(size.padded.width, size.padded.height)
    } catch (_: OutOfMemoryError) {
        return null
    }
    val canvas = Canvas(image)
    val factor = (scale / local.scale).toFloat()
    canvas.translate((local.x * scale - x + size.margin).toFloat(), (local.y * scale - y + size.margin).toFloat())
    canvas.scale(factor, factor)
    val paint = roadPaint()
    for (i in start until end) {
        if (i and 31 == 0) context.ensureActive()
        val line = lines[i]
        paint.color = line.color
        paint.strokeWidth = line.width.value * density / factor
        canvas.drawPath(local.path(detail?.get(i)?.points ?: line.points), paint)
    }
    context.ensureActive()
    image.prepareToDraw()
    return image
}
