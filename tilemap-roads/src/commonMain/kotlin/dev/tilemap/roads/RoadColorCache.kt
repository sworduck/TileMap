package dev.tilemap.roads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import dev.tilemap.spi.LineRenderGroup
import dev.tilemap.spi.LineStroke
import kotlin.math.ceil

/**
 * Opts into caching one opaque, single-color road layer for repeated recoloring.
 * Use on the result of [rememberRoads] before passing it to [roads]. The cache warms
 * on a color change at a fixed camera. Subpixel edges may round differently when composited.
 * Individual paths remain the fallback during camera or geometry changes, for mixed colors,
 * for interleaved layers, and when a motion or simplification renderer takes precedence.
 * Hit testing and callbacks always use the current items and full geometry.
 *
 * @param P Map coordinate type.
 * @param T Application road model.
 * @param minRoads Minimum mounted road count to consider caching. At least two.
 * @param maxBytes Maximum estimated bytes for a single ARGB viewport, excluding driver
 *     allocations and recorded drawing commands. Must be positive.
 */
@Composable
fun <P : Any, T : Any> RoadLayer<P,T>.withColorCache(
    minRoads: Int = 5000, maxBytes: Long = 16L * 1024 * 1024
): RoadLayer<P,T> {
    require(minRoads >= 2 && maxBytes > 0) { "Invalid road color cache limits" }
    val graphics = LocalGraphicsContext.current
    val store = remember(graphics, minRoads, maxBytes) { TintStore(graphics, minRoads, maxBytes) }
    DisposableEffect(store) { onDispose { store.dispose() } }
    val groups = rememberSegmentGroups(motion, store, segments.limit, segments.polylines)
    return remember(this, store, groups) { RoadLayer(selected, index, width, hitTolerance, motion, store, groups) }
}

internal class TintRun(val store: TintStore, val start: Int, val end: Int, val color: Color)

// Do not combine separated pieces of a layer. The same store can never own two
// independent images, even when another layer sits between them in paint order.
internal fun tintRuns(lines: List<LineStroke>): List<TintRun> {
    val owners = mutableMapOf<TintStore, TintRun?>()
    var start = 0
    while (start < lines.size) {
        val first = lines[start]
        val owner = first.roadOwner as? TintStore
        if (owner == null) { start++; continue }
        var end = start + 1
        var uniform = first.color.alpha == 1f && first.color.colorSpace.isSrgb
        while (end < lines.size && lines[end].renderGroup === first.renderGroup) {
            if (lines[end].color != first.color) uniform = false
            end++
        }
        owners[owner] = if (uniform && owner !in owners && end - start >= owner.minimum)
            TintRun(owner, start, end, first.color) else null
        start = end
    }
    for ((owner, run) in owners) if (run == null) owner.clear()
    return owners.values.filterNotNull()
}

private class TintFrame(
    val paths: Any, val start: Int, val end: Int, val direction: LayoutDirection, val size: IntSize,
    val density: Float, val scale: Double, val x: Double, val y: Double, var color: Color
) {
    var layer: GraphicsLayer? = null
}

// The frame token never contains the previous scene or its application callbacks.
internal class TintStore(
    private val graphics: GraphicsContext, val minimum: Int, private val maxBytes: Long
) : LineRenderGroup {
    private var frame: TintFrame? = null
    private var disposed = false
    internal val recorded get() = frame?.layer

    fun clear() {
        frame?.layer?.let { graphics.releaseGraphicsLayer(it) }
        frame = null
    }

    fun dispose() {
        disposed = true
        clear()
    }

    fun draw(
        scope: DrawScope, run: TintRun, paths: Any, scale: Double, x: Double, y: Double,
        record: DrawScope.() -> Unit
    ): Boolean = with(scope) {
        if (disposed) return false
        val width = ceil(size.width.toDouble())
        val height = ceil(size.height.toDouble())
        if (width !in 1.0..8192.0 || height !in 1.0..8192.0 || width * height * 4 > maxBytes) {
            clear()
            return false
        }
        val viewport = IntSize(width.toInt(), height.toInt())
        val prior = frame
        if (prior == null || prior.paths !== paths || prior.scale != scale || prior.x != x || prior.y != y ||
            prior.size != viewport || prior.start != run.start || prior.end != run.end ||
            prior.direction != layoutDirection || prior.density != density) {
            clear()
            frame = TintFrame(paths, run.start, run.end, layoutDirection, viewport, density, scale, x, y, run.color)
            return false
        }
        val layer = prior.layer ?: run {
            if (prior.color == run.color) return false
            val mask = graphics.createGraphicsLayer()
            try {
                mask.record(scope, layoutDirection, viewport, record)
            } catch (failure: Throwable) {
                graphics.releaseGraphicsLayer(mask)
                throw failure
            }
            prior.layer = mask
            mask
        }
        if (prior.color != run.color) {
            layer.colorFilter = ColorFilter.tint(run.color)
            prior.color = run.color
        }
        drawLayer(layer)
        true
    }
}
