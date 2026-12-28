@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.editor

import androidx.compose.runtime.*
import dev.tilemap.sample.frames
import dev.tilemap.sample.onUi
import dev.tilemap.sample.scene
import kotlin.test.*

class RememberEditorTest {
    @Test fun recomposeKeepsDraftAndRefreshesRulesWhileReopenGetsANewSession() = onUi {
        var key by mutableStateOf(1)
        var reject by mutableStateOf(false)
        var input by mutableStateOf(listOf(1, 2, 3))
        lateinit var editor: GeometryEditor<Int, Unit>
        var display = ""
        val ui = scene {
            val denied = reject
            val current = rememberLineEditor(key, input) { if (denied) "disabled" else null }
            val rendered = "${current.geometry.main.points.first()} ${current.canUndo} ${current.isDirty}"
            SideEffect { editor = current; display = rendered }
        }
        try {
            ui.frames(2)
            val original = editor
            val id = editor.geometry.main.vertices.first().id
            assertEquals(EditResult.Applied, editor.move(id, 4))
            ui.frames(2)
            assertEquals("4 true true", display)
            input = listOf(5, 6, 7)
            reject = true
            ui.frames(2)
            assertSame(original, editor)
            assertEquals("4 true true", display)
            assertEquals(EditResult.Rejected, editor.move(id, 8))
            key++
            ui.frames(2)
            assertNotSame(original, editor)
            assertEquals("5 false false", display)
            assertEquals(EditResult.Stale, editor.move(id, 8, original.version))
        } finally {
            ui.close()
        }
    }
}
