package dev.tilemap.spi

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import dev.tilemap.MapScope
import dev.tilemap.UnitPoint
import dev.tilemap.internal.scene.lineHost

/**
 * Adds a contiguous group of preprojected strokes to the shared renderer. The group
 * retains a single tap handler. Paint sorting never changes its candidate ordinals.
 *
 * @param P Map coordinate type.
 * @param T Renderer model, immutable for the lifetime of this scene.
 * @param items Lines in declaration order. Each must contain at least two points.
 * @param index Lookup using positions in [items].
 * @param renderGroup Optional renderer metadata shared by this group.
 * @param width Positive stroke width in dp.
 * @param hitTolerance Extra tap radius in dp.
 * @param key Unique map ID of a line.
 * @param points Immutable normalized points from [visitLinePoints] in this map's space.
 * @param color Stroke color, including alpha.
 * @param zIndex Finite drawing and hit priority.
 * @param onClick Optional handler receiving the current model and tap in map coordinates.
 */
@ExperimentalLineRendering
fun <P : Any, T : Any> MapScope<P>.projectedLines(
    items: List<T>, index: LineHitIndex, renderGroup: LineRenderGroup?, width: Dp, hitTolerance: Dp,
    key: (T) -> String, points: (T) -> List<UnitPoint>, color: (T) -> Color, zIndex: (T) -> Float,
    onClick: ((T, P) -> Unit)?
) {
    val host = lineHost()
    require(width.value.isFinite() && width.value > 0f)
    require(hitTolerance.value.isFinite() && hitTolerance.value >= 0f)
    host.projected(items, index, renderGroup, width, hitTolerance, key, points, color, zIndex, onClick)
}
