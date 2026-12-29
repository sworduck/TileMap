@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.*
import dev.tilemap.*
import dev.tilemap.sample.*
import kotlin.test.*

class EditorWidthTest {
    @Test fun handleSymbolsSurviveLargeFontsAndMultipleDigits() = onUi {
        var scale by mutableFloatStateOf(1f)
        var index by mutableIntStateOf(0)
        val screen = scene(64) {
            CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    DefaultLineHandle(index, index == -1, Color.Black)
                }
            }
        }
        try {
            for (font in listOf(1f, 1.5f, 2f)) for (value in listOf(-1, 0, 41, 998, 9999)) {
                scale = font
                index = value
                screen.frames(3)
                val marked = screen.frame { bitmap ->
                    (26..37).sumOf { x -> (26..37).count { y ->
                        val intensity = bitmap.getColor(x, y) and 255
                        if (value == -1) intensity < 100 else intensity > 140
                    } }
                }
                assertTrue(marked >= 3, "Empty handle for index $value at scale $font")
            }
        } finally { screen.close() }
    }

    @Test fun narrowWidthsAndLargeFontsNeverCompressFiveActionsIntoTinyTargets() {
        for (width in 48..1024) for (scale in listOf(.75f, 1f, 1.5f, 2f)) for (count in 2..5) {
            val n = editorColumns(width.dp, scale, count)
            assertTrue(n in 1..count)
            assertTrue((width - (n - 1) * 6) / n >= 48)
        }
        assertEquals(5, editorColumns(512.dp, 1f, 5))
        assertEquals(2, editorColumns(300.dp, 2f, 5))
    }

    @Test fun changingDirectionAndFontKeepsTheActiveDraftAndHistory() = onUi {
        val plan = TileSource("local", PixelSpace("plan",512,512,2)) { null }
        val points = listOf(PixelPoint(120.0,120.0),PixelPoint(360.0,360.0))
        var large by mutableStateOf(false)
        var current: PathEditorState<PixelPoint,Unit>? = null
        val screen = scene(300) {
            CompositionLocalProvider(
                LocalLayoutDirection provides if (large) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalDensity provides Density(1f, if (large) 2f else 1f)
            ) {
                LineEditorMap(plan, points, onCancel = {}, layer = { current = it; lineEditor(it) }) {}
            }
        }
        try {
            screen.until("ready") { current?.canAct == true }
            val state = checkNotNull(current)
            state.selectAdjacent(true)
            assertEquals(EditResult.Applied, state.insertNextToSelected())
            large = true
            screen.frames(12)
            screen.until("after layout") { current.canAct }
            assertSame(state.editor,current.editor)
            assertEquals(EditResult.Applied, current.undo())
            assertEquals(points,current.path.points)
        } finally { screen.close() }
    }
}
