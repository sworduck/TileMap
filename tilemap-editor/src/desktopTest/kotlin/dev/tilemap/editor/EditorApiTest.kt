@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.editor

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import dev.tilemap.*
import dev.tilemap.sample.*
import kotlin.test.*

class EditorApiTest {
    private val space = PixelSpace("plan", 512, 512, 2)
    private val source = TileSource("local", space) { null }
    private val points = listOf(PixelPoint(160.0, 160.0), PixelPoint(352.0, 160.0),
        PixelPoint(352.0, 352.0), PixelPoint(160.0, 352.0))

    @Test fun drawAtTheEdgesOfAnAutomaticallyFramedPlanAndUseTheCurrentCallback() = onUi {
        val tile = TileSource("large", PixelSpace("plan", 2048, 2048, 4)) { null }
        var current: PathEditorState<PixelPoint, Unit>? = null
        var accepted: List<PixelPoint>? = null
        var latest by mutableStateOf(false)
        val ui = scene {
            val allowed = latest
            LineEditorMap(tile, layer = {
                current = it
                lineEditor(it)
            }) { points ->
                assertTrue(allowed, "Review must not call Done or capture an outdated callback")
                accepted = points
            }
        }
        try {
            ui.frames(40)
            // Both taps are outside the unframed 256 px level on the 512 px test screen.
            ui.tap(100, 170)
            ui.tap(394, 170)
            ui.tap(420, 480)
            ui.until("two points reviewed") { current?.canAct == true }
            assertNull(accepted)
            val edited = assertNotNull(current)
            assertEquals(2, edited.path.points.size)
            latest = true
            ui.frames(3)
            ui.tap(420, 480)
            assertEquals(edited.path.points, accepted)
        } finally { ui.close() }
    }

    @Test fun openingValuesAreStableAndCurrentLayerCanReplaceTheDefault() = onUi {
        var session by mutableStateOf(1)
        var input by mutableStateOf(points)
        var current: PathEditorState<PixelPoint, Unit>? = null
        val ui = scene {
            LineEditorMap(source, input, sessionKey = session, layer = {
                current = it
                lineEditor(it, color = Color.Blue, showMidpoints = false)
            }) { fail("Layer updates must never publish a draft") }
        }
        try {
            ui.until("ready") { current?.canAct == true }
            val state = current!!
            state.selectAdjacent(true)
            assertEquals(EditResult.Applied, state.insertNextToSelected())
            input = points.take(2)
            ui.frames(4)
            assertSame(state.editor, current.editor)
            assertEquals(5, state.path.vertices.size)
            session++
            ui.until("reopen") { current !== state && current.canAct }
            assertEquals(2, current.path.vertices.size)
            assertEquals(EditResult.Busy, state.undo())
        } finally { ui.close() }
    }

    @Test fun polygonToolbarRespectsCaptureConflictAndSwitchingHoles() = onUi {
        val hole = listOf(PixelPoint(200.0, 200.0), PixelPoint(300.0, 200.0), PixelPoint(230.0, 280.0))
        var current: PathEditorState<PixelPoint, Unit>? = null
        val ui = scene {
            val camera = rememberTileMapState(PixelPoint(256.0, 256.0), 1.0)
            val state = rememberPolygonEditorState(1, source, camera, points, listOf(hole))
            SideEffect { current = state }
            TileMap(source, state = camera) { polygonEditor(state) }
        }
        try {
            ui.until("ready") { current?.canAct == true }
            val state = current!!
            val model = state.editor
            assertSame(space, model.polygonSpace)
            state.selectPath(model.geometry.holes.single().id)
            state.selectAdjacent(true)
            assertFalse(state.canRemove)
            assertEquals(EditResult.Applied, state.insertNextToSelected())
            assertTrue(state.canUndo && state.canRemove && state.canSave)
            assertTrue(state.pickSelected())
            assertFalse(state.canUndo || state.canSave || state.canRemove)
            assertEquals(EditResult.Busy, state.undo())
            assertEquals(EditResult.Busy, state.removeSelected())
            assertEquals(EditResult.Busy, state.discard())
            assertTrue(state.cancel())
            assertEquals(EditResult.Applied, state.undo())
            assertTrue(state.canRedo)
            assertEquals(hole, state.path.points)
            assertEquals(EditResult.Applied, state.redo())
            assertEquals(1, state.pathIndex)
            model.sourceChanged(9)
            assertFalse(state.canSave || state.canUndo || state.canRedo)
            assertEquals(EditResult.Busy, state.undo())
        } finally { ui.close() }
    }

    @Test fun currentValidationAndCommandFeedbackAreUsedWithoutReopening() = onUi {
        var reject by mutableStateOf(true)
        var current: PathEditorState<PixelPoint, Unit>? = null
        val events = mutableListOf<Pair<Boolean, EditResult>>()
        val ui = scene {
            val camera = rememberTileMapState(points.first(), 1.0)
            val blocked = reject
            val state = rememberLineEditorState(1, source, camera, points,
                validate = { if (blocked) "locked" else null },
                onResult = { events.add(blocked to it) })
            SideEffect { current = state }
            TileMap(source, state = camera) { lineEditor(state) }
        }
        try {
            ui.until("ready") { current?.canAct == true }
            val state = current!!
            state.selectAdjacent(true)
            assertTrue(events.isEmpty(), "Programmatic selection must not notify the handle callback")
            assertEquals(EditResult.Rejected, state.removeSelected())
            assertEquals("locked", state.editor.errorMessage)
            reject = false
            ui.frames(3)
            assertSame(state, current)
            assertEquals(EditResult.Applied, state.removeSelected())
            assertEquals(EditResult.Applied, state.undo())
            assertEquals(EditResult.Applied, state.redo())
            assertEquals(EditResult.Applied, state.discard())
            assertFalse(state.canUndo || state.canRedo || state.canSave)
            assertEquals(points, state.path.points)
            assertEquals(listOf(true to EditResult.Rejected) + List(4) { false to EditResult.Applied }, events)
        } finally { ui.close() }
    }
}
