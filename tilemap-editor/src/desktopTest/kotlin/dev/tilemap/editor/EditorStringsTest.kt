@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.editor

import androidx.compose.runtime.*
import dev.tilemap.*
import dev.tilemap.sample.*
import kotlin.test.*

class EditorStringsTest {
    private val space = PixelSpace("plan",512,512,2)
    private val source = TileSource("plan",space) { null }
    private val points = listOf(PixelPoint(160.0,160.0), PixelPoint(352.0,160.0), PixelPoint(352.0,352.0))
    private class Translation : EditorStrings() {
        val labels = mutableSetOf<Int>()
        override fun vertex(number: Int): String {
            labels.add(number)
            return "Точка $number"
        }
        override val done = "Принять изменения"
        override val outsideMap = "За границей"
        override fun polygonIssue(kind: PolygonIssue.Kind) = "Проверка ${kind.name}"
    }

    @Test fun changingLanguageUpdatesDefaultLabelsAndKeepsTheOpenDocument() = onUi {
        var strings by mutableStateOf(EditorStrings())
        lateinit var state: PathEditorState<PixelPoint, Unit>
        val ui = scene {
            CompositionLocalProvider(LocalEditorStrings provides strings) {
                LineEditorMap(source, points, layer = { state = it; lineEditor(it) }) {}
            }
        }
        try {
            ui.frames(12)
            ui.until("ready") { state.canAct }
            val before = state
            state.selectAdjacent(true)
            assertEquals(EditResult.Applied, state.insertNextToSelected())
            val selected = state.selectedId
            val translation = Translation()
            strings = translation
            ui.until("updated accessible names") { translation.labels.isNotEmpty() }
            assertSame(before, state)
            assertEquals(selected,state.selectedId)
            assertTrue(state.canUndo)
            assertEquals("Принять изменения",state.strings.value.done)
            assertEquals("Undo",state.strings.value.undo)
        } finally { ui.close() }
    }

    @Test fun pendingErrorCanBeTranslatedWithoutReopening() {
        val translation = Translation()
        val draft = EditorDraft(space,false,listOf(points.first(),PixelPoint(900.0,10.0)),emptyList())
        assertTrue(draft.invalidInput)
        assertEquals("За границей",draft.message(translation))
        assertEquals("Point outside the map",draft.message)
        val polygon = EditorDraft(space,true,points.take(2),emptyList())
        assertEquals("Проверка TooShort",polygon.message(translation))
    }
}
