package dev.tilemap

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import dev.tilemap.internal.scene.LineRendererHost
import dev.tilemap.internal.scene.addGappedLine

/**
 * Draw all polylines on one Compose canvas, including lines declared earlier in this map.
 * Useful when editing geometry that must appear in the same draw pass as the handles.
 * Paint order, widths, click handlers and hit tolerances still belong to each polyline.
 * Keep IDs stable and supply new point lists for geometry changes. The canvas can then
 * reuse individual paths across style changes, reordering and edits to other lines.
 *
 * Call inside TileMap content while the canvas is needed. Repeated requests are harmless.
 * An explicit renderer (for example, a roads layer) always takes precedence. Without any
 * request or renderer, ordinary maps keep their default path rendering.
 */
fun MapScope<*>.useLineCanvas() = requestCanvas(null)

/**
 * Limits for projected paths retained by one built-in line canvas. These limits do not
 * affect tile caches, hit testing or which lines are drawn. Zero in either field disables
 * path retention. No memory is preallocated based on these values.
 *
 * @property maxPaths Maximum number of paths to retain.
 * @property maxVertices Maximum total number of vertices in retained paths.
 */
data class LineCanvasCachePolicy(
    val maxPaths: Int = 512,
    val maxVertices: Int = 65_536
) {
    init {
        require(maxPaths >= 0) { "maxPaths must be non-negative" }
        require(maxVertices >= 0) { "maxVertices must be non-negative" }
    }
}

/**
 * Request the shared line canvas with map-wide caching limits. The last explicit policy
 * wins. Parameterless requests from editors preserve it regardless of declaration order.
 * External renderers such as roads own their caches and take precedence.
 *
 * @param cache Limits for the built-in renderer. Equal policies preserve the cache.
 */
fun MapScope<*>.useLineCanvas(cache: LineCanvasCachePolicy) = requestCanvas(cache)

private fun MapScope<*>.requestCanvas(cache: LineCanvasCachePolicy?) {
    val host = this as? LineRendererHost ?: error("Call useLineCanvas inside TileMap")
    host.requestLineCanvas(cache)
}

/**
 * Temporarily hide adjacent segments in a passive line, for example while drawing a
 * drag preview. Use the same ID and full coordinates as the regular [MapScope.polyline].
 * All edges must be valid in the current projection, including the hidden edges.
 * The built-in canvas keeps the full geometry. Other renderers receive visible fragments.
 *
 * @param id Stable line ID. Also reserves the ID followed by "/tail".
 * @param points Complete ordered line. Supply a new list for geometry changes.
 * @param hiddenSegments Nonempty inclusive range of segment indices. Segment i joins points i and i + 1.
 * @param color Stroke color for both visible fragments.
 * @param width Positive stroke width in dp.
 * @param zIndex Priority among other polylines.
 */
fun <P : Any> MapScope<P>.polylineWithGap(
    id: String,
    points: List<P>,
    hiddenSegments: IntRange,
    color: Color = style.lineColor,
    width: Dp = style.lineWidth,
    zIndex: Float = 0f
) = addGappedLine(id, points, hiddenSegments, color, width, zIndex)
