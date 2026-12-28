package dev.tilemap

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tilemap.internal.scene.InteractiveLines

/**
 * Import `dev.tilemap.polyline` to call this extension with `onClick` inside [MapScope].
 * Without a callback, [MapScope.polyline] draws a passive line. Both use the supplied path.
 * Tap positions are in map coordinates. Markers take priority, then zIndex and distance.
 *
 * @param P Coordinate type of the tile source.
 * @param id Stable, non-blank ID unique across the map.
 * @param points Ordered coordinates in the source space. Use a new list for updates.
 * @param color Stroke color, taken from the map style by default.
 * @param width Positive stroke width in density-independent pixels.
 * @param zIndex Drawing priority among lines. Higher values draw on top.
 * @param hitTolerance Non-negative tolerance in dp for taps near the line.
 * @param onClick Receives the tapped map coordinate.
 */
fun <P : Any> MapScope<P>.polyline(
    id: String,
    points: List<P>,
    color: Color = style.lineColor,
    width: Dp = style.lineWidth,
    zIndex: Float = 0f,
    hitTolerance: Dp = 12.dp,
    onClick: (P) -> Unit
) {
    require(hitTolerance.value.isFinite() && hitTolerance.value >= 0)
    @Suppress("UNCHECKED_CAST")
    val renderer = this as? InteractiveLines<P> ?: error("Use interactive polylines inside TileMap")
    renderer.clickableLine(id,points,color,width,zIndex,hitTolerance,onClick)
}
