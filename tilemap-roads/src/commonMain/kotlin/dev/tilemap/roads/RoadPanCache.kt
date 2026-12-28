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
 * @property padding Extra distance on each side of the cached image, in dp. Positive and finite.
 *     This does not change which roads are selected. Set the layer's overscan separately.
 * @property maxBytes Maximum estimated ARGB pixel bytes per layer, including padding.
 *     Must be positive. This excludes vector commands, temporary objects and driver allocations.
 *     If the image does not fit, rendering continues without a cache.
 */
@Immutable
data class RoadPanCache(
    val minRoads: Int = 5_000,
    val padding: Dp = 48.dp,
    val maxBytes: Long = 16L * 1024 * 1024
) {
    init {
        require(minRoads >= 2) { "minRoads must be at least 2" }
        require(padding.value.isFinite() && padding.value > 0f) { "padding must be positive and finite" }
        require(maxBytes > 0) { "maxBytes must be positive" }
    }
}

internal data class PanSize(val width: Int, val height: Int, val margin: Int) {
    val padded = IntSize(width + margin * 2, height + margin * 2)
}

// Check in Double before narrowing, even for user-supplied extreme Dp and byte limits.
internal fun RoadPanCache.sizeFor(size: Size, density: Float): PanSize? {
    if (!size.isSpecified || !size.width.isFinite() || !size.height.isFinite() || size.isEmpty() || !density.isFinite() || density <= 0f) return null
    val margin = ceil(padding.value.toDouble() * density)
    val w = ceil(size.width.toDouble())
    val h = ceil(size.height.toDouble())
    val width = w + margin * 2
    val height = h + margin * 2
    // Stay within a conservative texture dimension and avoid Int overflow on all backends.
    if (width > 8192 || height > 8192 || width * height * 4 > maxBytes) return null
    return PanSize(w.toInt(), h.toInt(), margin.toInt())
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
        val viewport = config.sizeFor(size, density)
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
