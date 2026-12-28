package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import dev.tilemap.TileGrid
import dev.tilemap.internal.engine.ui.state.ZoomPanRotateState
import dev.tilemap.internal.scene.LineBatch
import dev.tilemap.internal.scene.SharedLineRenderer
import dev.tilemap.internal.scene.SharedLineRendererFactory

@Composable
internal fun BatchCanvas(batch: LineBatch, grid: TileGrid, camera: ZoomPanRotateState) {
    if (batch.strokes.isEmpty()) return
    // A policy can be constructed inline in the map DSL. Compare its value, not
    // the identity of the factory allocated while building that scene.
    val key = (batch.factory as? SharedLineRendererFactory)?.policy ?: batch.factory
    val renderer = remember(key) { batch.factory() }
    // Stable sort. Signed zeros have equal tap priority and must also have equal paint priority.
    val lines = remember(batch.strokes) {
        val input = batch.strokes
        if ((1 until input.size).all { input[it - 1].zIndex <= input[it].zIndex }) input
        else input.sortedWith { a, b -> (a.zIndex + 0f).compareTo(b.zIndex + 0f) }
    }
    // Feedback and raster updates must not record every cached path again. Keep the
    // line display list in its own layer. Camera and line updates still invalidate it.
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        // Read the engine only in draw, in the same snapshot as the tile canvas.
        if (renderer is SharedLineRenderer) renderer.axisAligned = camera.rotation == 0f
        rotate(camera.rotation, Offset(camera.pivotX.toFloat(), camera.pivotY.toFloat())) {
            with(renderer) { draw(lines, grid, camera.scale, camera.scrollX, camera.scrollY) }
        }
    }
}
