package dev.tilemap

import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.tilemap.internal.scene.addDrawing

/**
 * Draw transient geometry in map-local pixels above paths and below markers.
 * Drawings are clipped to the map, painted in declaration order and receive no input.
 * Read changing snapshot state inside [draw] to invalidate drawing without rebuilding
 * the map scene. Use [TileMapState.pointToScreen] with the state supplied to [TileMap]
 * for points that follow the camera. Provide accessible actions separately.
 *
 * @param id Stable, non-blank ID unique among all objects in this map.
 * @param draw Synchronous Compose drawing commands. Avoid blocking work or changing state here.
 */
fun MapScope<*>.drawOverlay(id: String, draw: DrawScope.() -> Unit) {
    addDrawing(id, draw)
}
