@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package example.editor

import dev.tilemap.editor.*

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import dev.tilemap.*
import dev.tilemap.roads.rememberRoads
import dev.tilemap.roads.roads
import dev.tilemap.sample.*
import kotlin.test.*

class CapturePreviewTest {
    private val center = PixelPoint(1024.0, 1024.0)
    private val plan = PixelSpace("capture", 2048, 2048, 4)
    private val source = TileSource("capture", plan) { null }

    @Test fun selectedRingVertexMovesWithoutRebuildingTheScene() = exercise(true, EditorPreviewMode.Overlay)
    @Test fun unselectedLineVertexSplitsOnlyOnce() = exercise(false, EditorPreviewMode.Overlay)
    @Test fun polygonSupportsPathOrdering() = exercise(true, EditorPreviewMode.Polyline)
    @Test fun lineSupportsPathOrdering() = exercise(false, EditorPreviewMode.Polyline)

    @Test fun lineCanKeepTheMapRenderer() =
        exercise(false, EditorPreviewMode.Overlay, EditorLineRendering.MapDefault)

    @Test fun ringCanKeepTheMapRenderer() =
        exercise(true, EditorPreviewMode.Overlay, EditorLineRendering.MapDefault)

    private fun exercise(
        ring: Boolean, mode: EditorPreviewMode, rendering: EditorLineRendering? = null
    ) = onUi {
        val top = listOf(PixelPoint(864.0, 1024.0), center, PixelPoint(1184.0, 1024.0))
        val initial = if (ring) EditGeometry.polygon(top +
            listOf(PixelPoint(1184.0, 1184.0), PixelPoint(864.0, 1184.0))) else EditGeometry.line(top)
        val model = GeometryEditor(initial, polygonSpace = if (ring) plan else null)
        if (ring) model.select(EditSelection.Vertex(initial.main.vertices[1].id))
        var editing: PathEditorState<PixelPoint, Unit>? = null
        var builds = 0
        val ui = scene(512) {
            val camera = rememberTileMapState(center, 3.0)
            val state = if (ring) rememberPolygonEditing(model, camera) else rememberLineEditing(model, camera)
            SideEffect { editing = state }
            TileMap(source, state = camera) {
                builds++
                if (rendering != null) {
                    if (ring) polygonEditor(state, previewColor = Color.Red, showMidpoints = false, lineRendering = rendering)
                    else lineEditor(state, previewColor = Color.Red, showMidpoints = false, lineRendering = rendering)
                } else if (ring) polygonEditor(state, previewColor = Color.Red, previewMode = mode, showMidpoints = false)
                else lineEditor(state, previewColor = Color.Red, previewMode = mode, showMidpoints = false)
            }
        }
        try {
            ui.until("camera") { editing?.camera?.isViewportSettled == true }
            ui.frames(5)
            val state = checkNotNull(editing)
            val anchor = checkNotNull(state.camera.pointToScreen(center))
            val before = builds
            ui.sendPointerEvent(PointerEventType.Press, anchor, type = PointerType.Touch)
            ui.frames(1)
            var atCapture = 0
            for (dy in listOf(72, 100, 128)) {
                ui.sendPointerEvent(PointerEventType.Move, anchor - Offset(0f, dy.toFloat()), type = PointerType.Touch)
                ui.frames(5)
                assertTrue(state.isDragging)
                assertEquals(Color.Red.toArgb(), ui.pixel(336, 256 - dy / 2))
                if (dy == 72) atCapture = builds
                if (mode == EditorPreviewMode.Overlay) {
                    assertEquals(atCapture, builds)
                    if (ring) assertEquals(before, builds)
                }
            }
            ui.sendPointerEvent(PointerEventType.Release, anchor - Offset(0f, 128f), type = PointerType.Touch)
            ui.frames(6)
            assertFalse(state.inProgress)
            assertEquals(1, model.undoCount)
            assertEquals(PixelPoint(1024.0, 896.0), model.geometry.main.points[1])
            assertNotEquals(Color.Red.toArgb(), ui.pixel(336, 192))
            assertEquals(EditResult.Applied, model.undo())
            ui.frames(5)
            assertEquals(center, model.geometry.main.points[1])
            assertNotEquals(Color.Red.toArgb(), ui.pixel(336, 192))
        } finally {
            ui.close()
        }
    }

    @Test fun roadsAndEditorShareOneRendererInEitherOrder() = onUi {
        val top = listOf(PixelPoint(864.0, 1024.0), center, PixelPoint(1184.0, 1024.0))
        val streets = listOf(listOf(PixelPoint(864.0, 1136.0), PixelPoint(1184.0, 1136.0)))
        val model = GeometryEditor(EditGeometry.line(top))
        var first by mutableStateOf(true)
        var hits = 0
        val ui = scene(512) {
            val camera = rememberTileMapState(center, 3.0)
            val state = rememberLineEditing(model, camera)
            val layer = rememberRoads(camera, streets, { "street" }, { it })
            TileMap(source, state = camera) {
                if (first) lineEditor(state, color = Color.Blue, showMidpoints = false)
                roads(layer, color = { Color.Green }) { _, _ -> hits++ }
                if (!first) lineEditor(state, color = Color.Blue, showMidpoints = false)
            }
        }
        try {
            ui.until("road and editor") { ui.pixel(256, 368) == Color.Green.toArgb() }
            assertEquals(Color.Blue.toArgb(), ui.pixel(336, 256))
            ui.tap(256, 368)
            assertEquals(1, hits)
            first = false
            ui.frames(4)
            val start = Offset(256f, 256f)
            val end = Offset(256f, 128f)
            ui.sendPointerEvent(PointerEventType.Press, start, type = PointerType.Touch)
            ui.frames(2)
            ui.sendPointerEvent(PointerEventType.Move, end, type = PointerType.Touch)
            ui.frames(4)
            ui.sendPointerEvent(PointerEventType.Release, end, type = PointerType.Touch)
            ui.frames(6)
            assertEquals(PixelPoint(1024.0, 896.0), model.geometry.main.points[1])
            assertEquals(Color.Blue.toArgb(), ui.pixel(336, 192))
            assertEquals(Color.Green.toArgb(), ui.pixel(256, 368))
            ui.tap(256, 368)
            assertEquals(2, hits)
        } finally { ui.close() }
    }

    @Test fun drawingOrderAndRemovalFollowTheScene() = onUi {
        var first by mutableStateOf(Color.Red)
        var second by mutableStateOf(true)
        var ready = false
        var builds = 0
        val ui = scene(512) {
            val camera = rememberTileMapState(center, 3.0)
            val settled = camera.isViewportSettled
            SideEffect { ready = settled }
            TileMap(source, state = camera) {
                builds++
                drawOverlay("base") { drawRect(first) }
                if (second) drawOverlay("cover") { drawCircle(Color.Green, 20f) }
            }
        }
        try {
            ui.until("camera") { ready }
            ui.frames(4)
            val initial = builds
            assertEquals(Color.Green.toArgb(), ui.pixel(256, 256))
            first = Color.Blue
            ui.frames(3)
            assertEquals(Color.Blue.toArgb(), ui.pixel(40, 40))
            assertEquals(initial, builds)
            second = false
            ui.frames(3)
            assertEquals(Color.Blue.toArgb(), ui.pixel(256, 256))
        } finally { ui.close() }
    }
}
