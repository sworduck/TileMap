package dev.tilemap.spi

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import dev.tilemap.MapScope
import dev.tilemap.TileGrid
import dev.tilemap.UnitPoint
import dev.tilemap.internal.scene.LineRendererHost

/** Extension point for renderer modules. Applications using a module need no opt-in. */
@RequiresOptIn("This extension point for TileMap renderer modules may change.")
@Retention(AnnotationRetention.BINARY)
annotation class ExperimentalLineRendering

/** Renderer-owned layer identity. Keep it stable across frames. Never store per-item actions here. */
interface LineRenderGroup

/**
 * A projected line without gesture handlers. The point list is immutable.
 *
 * @property id Stable map object ID.
 * @property points Coordinates relative to the full map dimensions, in drawing order.
 * @property color Stroke color including alpha.
 * @property width Constant display width in dp.
 * @property zIndex Paint priority, with later declarations above earlier ties.
 * @property renderGroup Optional layer identity supplied by the renderer module. Survives sorting.
 */
@ConsistentCopyVisibility
data class LineStroke internal constructor(
    val id: String, val points: List<UnitPoint>, val color: Color, val width: Dp, val zIndex: Float,
    val renderGroup: LineRenderGroup? = null
)

/** One renderer instance belongs to one mounted map. Calls run on its drawing thread. */
fun interface LineBatchRenderer {
    /**
     * Draw the visible collection in a clipped map canvas. Use round joins and caps.
     * Subtract scroll in Double before converting large coordinates to Float.
     *
     * @param lines Immutable strokes in paint order, shared across camera-only frames.
     * @param grid Full-resolution pixel dimensions and tile levels.
     * @param scale Current display pixels per full-resolution pixel.
     * @param scrollX Horizontal scroll in display pixels before rotation.
     * @param scrollY Vertical scroll in display pixels before rotation.
     */
    fun DrawScope.draw(lines: List<LineStroke>, grid: TileGrid, scale: Double, scrollX: Double, scrollY: Double)
}

/**
 * Selects one renderer for all lines in this map snapshot, including ordinary polylines.
 * TileMap retains control of projection, ordering and input. Without registration TileMap uses
 * its built-in renderer. Multiple layers may register the same factory.
 *
 * @param factory Stable factory creating a fresh renderer per map.
 */
@ExperimentalLineRendering
fun MapScope<*>.useLineRenderer(factory: () -> LineBatchRenderer) {
    val host = this as? LineRendererHost ?: error("Use a line renderer inside TileMap")
    host.useRenderer(factory)
}
