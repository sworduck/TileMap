@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package example.editor

import dev.tilemap.editor.*
import example.EditorFrame

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import dev.tilemap.*
import dev.tilemap.sample.*
import kotlin.test.*

class EditorKeyboardTest {
    @Test fun focusedPanelSelectsNudgesUndoesRedoesAndSaves() = onUi {
        val point = PixelPoint(1024.0,1024.0)
        val plan = PixelSpace("plan",2048,2048,4)
        val source = TileSource("city",plan) { null }
        val editor = GeometryEditor(EditGeometry.line(listOf(point,point.copy(x=1190.0))))
        var commits = 0
        val session = EditorSession(editor,"line",plan.id,this) { _,_ ->
            commits++
            WriteResult.Stored(1)
        }
        val focus = FocusRequester()
        lateinit var editing: PathEditorState<PixelPoint,Unit>
        var action: LinePlacement<PixelPoint>? = null
        val ui = scene(800) {
            val camera = rememberTileMapState(point,3.0)
            val state = rememberLineEditing(editor,camera)
            SideEffect { editing = state }
            EditorFrame("Трек",session,state,{ _,_ -> },{},{},{ "point" }) { modifier ->
                Box(modifier.focusRequester(focus).focusable()) {
                    TileMap(source,state = camera) {
                        lineEditor(state,picker = { action = it })
                    }
                }
            }
        }
        try {
            ui.frames(3)
            ui.until("ready") { editing.canAct }
            focus.requestFocus()
            ui.frames(3)
            suspend fun press(key: Key, alt: Boolean = false, ctrl: Boolean = false, shift: Boolean = false) {
                for (type in listOf(KeyEventType.KeyDown,KeyEventType.KeyUp)) {
                    ui.sendKeyEvent(KeyEvent(key,type,isAltPressed = alt,isCtrlPressed = ctrl,isShiftPressed = shift))
                }
                ui.frames(4)
            }
            press(Key.DirectionRight,alt = true)
            assertEquals("line/0",editing.selectedId)
            assertTrue(editing.pickSelected())
            ui.until("picker") { action?.enabled == true }
            press(Key.DirectionDown,alt = true)
            assertEquals(point.copy(y=1025.0),editing.camera.center)
            press(Key.Escape)
            assertFalse(editing.isPicking)
            assertEquals(0,editor.undoCount)
            assertEquals(EditResult.Applied,editing.insertNextToSelected())
            press(Key.Z,ctrl = true)
            assertEquals(2,editor.geometry.main.points.size)
            press(Key.Z,ctrl = true,shift = true)
            assertEquals(3,editor.geometry.main.points.size)
            press(Key.S,ctrl = true)
            assertTrue(editor.isReadOnly)
            assertEquals(1,commits)
        } finally { ui.close() }
    }
}
