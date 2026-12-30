@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.editor

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.sample.*
import kotlin.random.Random
import kotlin.test.*

class AdaptiveHandlesTest {
    private fun choose(
        points: List<Offset>, limit: Int = 64, selected: Int = -1,
        spacing: Float = 48f, edge: Float? = null, closed: Boolean = false
    ) = adaptiveHandles(points.size,closed,limit,spacing,edge,Offset.Zero,Offset(512f,512f),
        Offset(256f,256f),selected,points::get)

    @Test fun selectedWinsEvenInTightGroupsAndOutsideTheOldWindow() {
        val points = listOf(Offset(256f,256f),Offset(257f,257f),Offset(289f,289f),
            Offset(305f,257f),Offset(480f,22f),Offset(540f,240f))
        assertEquals(listOf(1,3,4),choose(points,selected=1).map { it.index })
        assertEquals(listOf(4),choose(points,limit=1,selected=4).map { it.index })
        assertEquals(listOf(0),choose(points,limit=1,selected=5).map { it.index })
        assertTrue(choose(listOf(points.last(),points.last())).isEmpty())
        // The last vertex of a closed ring is adjacent to the first.
        val ring = listOf(Offset(256f,256f),Offset(400f,10f),Offset(100f,50f),Offset(5f,300f))
        assertEquals(listOf(0,3),choose(ring,limit=2,closed=true).map { it.index })
    }

    @Test fun noSyntheticEdgeOrDuplicateTargetsAndClosingEdgeIsReal() {
        val points = listOf(Offset(20f,16f),Offset(40f,16f),Offset(240f,16f),Offset(240f,300f))
        val open = choose(points,edge=96f)
        assertEquals(listOf(1,2),open.filter { it.midpoint }.map { it.index })
        assertEquals(listOf(1,2,3),choose(points,edge=96f,closed=true).filter { it.midpoint }.map { it.index })
        val across = listOf(Offset(-50f,200f),Offset(550f,200f))
        assertEquals(listOf(HandleIndex(0,true)),choose(across,edge=96f))
        assertTrue(choose(across,edge=601f).isEmpty())
        val crowded = listOf(Offset(10f,200f),Offset(410f,200f),Offset(210f,205f))
        assertFalse(choose(crowded,edge=0f).any { it.midpoint && it.index==0 })
    }

    @Test fun diagonalMidpointIsAvailableWhenItsCenterClearsBothVertices() {
        // Matches the second edge of the Android demo at 420 dpi.
        val segment = listOf(Offset(0f,0f), Offset(234f,238f))
        val result = choose(segment,spacing=126f,edge=252f)
        assertEquals(listOf(HandleIndex(0), HandleIndex(0,true), HandleIndex(1)),result)
        assertTrue(choose(segment,spacing=168f,edge=252f).none { it.midpoint })
    }

    @Test fun denseTrackUsesFullViewportAndEachProjectionOnce() {
        var projections = 0
        val points = List(10_000) { i -> Offset(i * 0.05f, 240f) }
        val handles = adaptiveHandles(points.size,false,64,48f,96f,Offset.Zero,
            Offset(512f,512f),Offset(256f,256f),5000) { i ->
            projections++
            points[i]
        }
        assertEquals(points.size,projections)
        assertTrue(handles.size in 9..11)
        assertTrue(handles.any { it.index==5000 })
        assertTrue(handles.first().index < 1000 && handles.last().index > 9000)
        assertTrue(handles.none { it.midpoint })
        assertTrue(handles.zipWithNext().all { (a,b) -> points[b.index].x - points[a.index].x >= 48f })
        assertTrue(choose(points,spacing=96f).size < handles.size)
        assertEquals(3,choose(points,limit=3).size)
        assertEquals(1,choose(points,spacing=600f).size)
    }

    @Test fun invalidSettingsFailBeforeAnyProjection() {
        for (bad in listOf((-1).dp, Dp.Unspecified, Dp.Infinity)) {
            assertFailsWith<IllegalArgumentException> { EditorHandleSettings(8,true,96.dp,bad) }
            assertFailsWith<IllegalArgumentException> { EditorHandleSettings(8,true,bad,48.dp) }
        }
        assertFailsWith<IllegalArgumentException> { EditorHandleSettings(0,false,0.dp,0.dp) }
    }

    @Test fun coincidentVerticesKeepDistinctIdsAndLabelsAtEveryFontScale() = onUi {
        val center = PixelPoint(1024.0, 1024.0)
        val points = listOf(center, center.copy(x = 1152.0), center, center.copy(y = 896.0))
        val model = GeometryEditor(EditGeometry.line(points))
        val vertices = model.geometry.main.vertices
        val source = TileSource("coincident", PixelSpace("grid", 2048, 2048, 4)) { null }
        var scale by mutableFloatStateOf(1f)
        lateinit var editing: LineEditorState<PixelPoint, Unit>
        var labels = emptyList<String>()
        val ui = scene {
            CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                val camera = rememberTileMapState(center, 3.0)
                val state = rememberLineEditing(model, camera)
                SideEffect { editing = state }
                TileMap(source, state = camera) {
                    val visible = mutableListOf<String>()
                    lineEditor(state, showMidpoints = false, label = {
                        state.strings.value.vertex(it.index + 1).also { text -> visible.add(text) }
                    })
                    labels = visible
                }
            }
        }
        try {
            ui.until("ready") { editing.canAct && labels.isNotEmpty() }
            assertNotEquals(vertices[0].id, vertices[2].id)
            for (font in listOf(1f, 1.5f, 2f)) {
                scale = font
                ui.frames(3)
                for (index in listOf(0, 1, 2, 3)) {
                    assertEquals(EditResult.Applied, editing.selectAdjacent(true))
                    assertEquals(vertices[index].id, editing.selectedId)
                    ui.until("Vertex ${index + 1} at $font") {
                        "Vertex ${index + 1}" in labels &&
                            !(index == 0 && "Vertex 3" in labels) &&
                            !(index == 2 && "Vertex 1" in labels)
                    }
                }
            }
            assertEquals(points, model.geometry.main.points)
            assertEquals(0, model.undoCount)
        } finally { ui.close() }
    }

    @Test fun denseSelectionSurvivesZoomPaddingAndKeyboardTraversal() = onUi {
        val points = List(21) { PixelPoint(624.0+40*it,1024.0) }
        val model = GeometryEditor(EditGeometry.line(points))
        val source = TileSource("adaptive",PixelSpace("grid",2048,2048,4)) { null }
        lateinit var editing: LineEditorState<PixelPoint,Unit>
        var seen = emptyList<Int>()
        var padding by mutableStateOf(0.dp)
        var limit by mutableIntStateOf(64)
        val ui = scene {
            val camera = rememberTileMapState(points[10],3.0)
            val state = rememberLineEditing(model,camera)
            SideEffect { editing=state }
            TileMap(source,state=camera,contentPadding=PaddingValues(start=padding)) {
                val labels = mutableListOf<Int>()
                lineEditor(state, maxVertexHandles=limit, label = { labels.add(it.index); it.key })
                seen = labels
            }
        }
        try {
            ui.until("visible range") { seen.size==7 && editing.camera.isViewportSettled }
            assertEquals(listOf(4,6,8,10,12,14,16),seen)
            model.select(EditSelection.Vertex(model.geometry.main.vertices[10].id))
            assertEquals(EditResult.Applied,editing.selectAdjacent(true))
            ui.until("hidden neighbour now selected") { 11 in seen && 10 !in seen }
            assertEquals(model.geometry.main.vertices[11].id,editing.selectedId)
            editing.camera.moveTo(points[10],2.0)
            ui.until("zoom changes density") { editing.camera.isViewportSettled && seen.size==7 && 2 in seen }
            padding=192.dp
            ui.until("padding clips handles") { seen.size < 7 && 11 in seen }
            assertTrue(seen.all { checkNotNull(editing.camera.pointToScreen(points[it])).x >= 192f })
            limit=1
            ui.until("selected handle only") { seen==listOf(11) }
            assertEquals(0,model.undoCount)
            assertEquals(points,model.geometry.main.points)
        } finally { ui.close() }
    }

    @Test fun capturedMidpointKeepsItsRealEdgeWhenSettingsChange() = onUi {
        val points = listOf(PixelPoint(864.0,1024.0),PixelPoint(1024.0,1024.0),PixelPoint(1184.0,1024.0))
        val model = GeometryEditor(EditGeometry.line(points))
        val source = TileSource("grid",PixelSpace("grid",2048,2048,4)) { null }
        var compact by mutableStateOf(false)
        var labels = emptyList<String>()
        lateinit var editing: LineEditorState<PixelPoint,Unit>
        val ui = scene {
            val camera = rememberTileMapState(points[1],3.0)
            val state = rememberLineEditing(model,camera)
            SideEffect { editing=state }
            TileMap(source,state=camera) {
                val keys = mutableListOf<String>()
                lineEditor(state, maxVertexHandles=if (compact) 1 else 64, showMidpoints=!compact,
                    minHandleSpacing=if (compact) 0.dp else 48.dp, label = { keys.add(it.key); it.key })
                labels = keys
            }
        }
        try {
            ui.until("ready") { labels.size==5 && editing.camera.isViewportSettled }
            val original = labels
            val start = checkNotNull(editing.camera.pointToScreen(PixelPoint(944.0,1024.0)))
            ui.sendPointerEvent(PointerEventType.Press,start,type=PointerType.Touch)
            repeat(6) {
                ui.frames(2)
                ui.sendPointerEvent(PointerEventType.Move,start-Offset(0f,14f*(it+1)),type=PointerType.Touch)
                if (it==2) {
                    assertTrue(editing.isDragging)
                    compact=true
                }
            }
            ui.frames(2)
            assertEquals(original,labels)
            assertTrue(editing.isDragging)
            assertEquals(0,model.undoCount)
            ui.sendPointerEvent(PointerEventType.Release,start-Offset(0f,84f),type=PointerType.Touch)
            ui.until("deferred settings") { labels.size==1 && !editing.inProgress }
            assertEquals(1,model.undoCount)
            assertEquals(PixelPoint(944.0,940.0),model.geometry.main.points[1])
            assertEquals(EditResult.Applied,model.undo())
            assertEquals(points,model.geometry.main.points)
        } finally { ui.close() }
    }

    @Test fun randomizedLayoutsKeepSpacingBudgetAndOriginalEdgeIdentity() {
        val random = Random(41)
        repeat(120) { pass ->
            val closed = pass % 2 == 0
            val limit = 1 + pass % 25
            val points = List(90) {
                Offset(random.nextInt(-80,590).toFloat(),random.nextInt(-80,590).toFloat())
            }
            val selected = random.nextInt(points.size)
            val spacing = 12f + pass % 67
            val handles = choose(points,limit,selected,spacing,edge=32f,closed=closed)
            assertEquals(handles.distinct(),handles)
            assertEquals(handles,choose(points,limit,selected,spacing,edge=32f,closed=closed))
            assertTrue(handles.count { !it.midpoint } <= limit)
            assertTrue(handles.count { it.midpoint } <= limit)
            val chosen = points[selected]
            if (chosen.x in 0f..512f && chosen.y in 0f..512f) assertTrue(HandleIndex(selected) in handles)
            val positions = handles.map {
                val a = points[it.index]
                if (!it.midpoint) a else {
                    assertTrue(closed || it.index < points.lastIndex)
                    val b = points[(it.index + 1) % points.size]
                    assertTrue((a-b).getDistance() >= 32f)
                    (a+b)/2f
                }
            }
            for ((i,point) in positions.withIndex()) {
                assertTrue(point.x in 0f..512f && point.y in 0f..512f)
                for (j in 0 until i) {
                    val diff = positions[j] - point
                    assertTrue(diff.getDistance() >= spacing)
                }
            }
        }
    }
}
