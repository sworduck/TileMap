@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.editor

import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.sample.*
import kotlin.test.*

class EditorBaseSwitchTest {
    private val space = PixelSpace("floor", 512, 512, 2)
    private fun base(id: String, version: String = "1", projection: PixelSpace = space) =
        TileSource(id, projection, revision = version) { null }
    private val points = listOf(PixelPoint(80.0,80.0), PixelPoint(430.0,80.0),
        PixelPoint(430.0,430.0), PixelPoint(80.0,430.0))
    private val outside = PixelPoint(900.0, 256.0)

    @Test fun simpleDocumentSurvivesReplacementButNotAnExplicitReopen() = onUi {
        var source by mutableStateOf(base("day"))
        var document by mutableStateOf("route")
        lateinit var state: PathEditorState<PixelPoint, Unit>
        val ui = scene {
            LineEditorMap(source, points, sessionKey = document, layer = { state = it; lineEditor(it) }) {
                fail("A base switch cannot publish a draft")
            }
        }
        try {
            ui.frames(10)
            ui.until("ready") { state.canAct }
            val initial = state
            val doc = state.editor
            state.selectAdjacent(true)
            assertEquals(EditResult.Applied, state.insertNextToSelected())
            val inserted = state.selectedId
            assertEquals(EditResult.Applied, state.undo())
            val selection = state.selectedId
            assertTrue(state.pickSelected())
            ui.until("reticle ready") { state.operation?.ready == true }
            val stale = assertNotNull(initial.operation)
            source = base("night", projection = PixelSpace("floor", 512, 512, 2))
            ui.until("different binding") { state !== initial && state.canAct }
            assertSame(doc, state.editor)
            assertEquals(selection, state.selectedId)
            assertEquals(EditResult.Busy, initial.redo())
            initial.finish(stale, PixelPoint(90.0, 90.0))
            assertEquals(points, state.path.points)
            assertTrue(state.canRedo)
            assertEquals(EditResult.Applied, state.redo())
            assertEquals(inserted, state.selectedId)
            assertTrue(state.canUndo)
            assertEquals(EditResult.Rejected, doc.move(inserted!!, outside))
            document = "another"
            ui.until("another document") { state.editor !== doc && state.canAct }
            assertEquals(points, state.path.points)
            assertFalse(state.canUndo || state.canRedo || state.editor.isDirty)
            assertNull(state.selectedId)
        } finally { ui.close() }
    }

    @Test fun sameLayerRevisionChangeDropsUnreleasedDragAndKeepsTheHole() = onUi {
        var source by mutableStateOf(base("city"))
        val hole = listOf(PixelPoint(130.0, 130.0), PixelPoint(300.0, 130.0), PixelPoint(200.0, 300.0))
        lateinit var state: PathEditorState<PixelPoint, Unit>
        val ui = scene {
            PolygonEditorMap(source, points, listOf(hole), sessionKey = "parcel", layer = {
                state = it
                polygonEditor(it)
            }) { _, _ -> fail("unexpected done") }
        }
        try {
            ui.frames(10)
            ui.until("ready") { state.canAct }
            val initial = state
            val doc = state.editor
            state.selectPath(doc.geometry.holes.single().id)
            state.selectAdjacent(true)
            assertEquals(EditResult.Applied, state.insertNextToSelected())
            val selected = state.selectedId
            val accepted = doc.geometry
            val vertex = state.path.vertices[1]
            val handle = LineHandle(1, vertex, null, vertex.point)
            state.start(handle, doc.version, listOf(handle))
            val drag = assertNotNull(state.operation)
            source = base("city", "2")
            ui.until("updated") { state !== initial && state.canAct }
            initial.finish(drag, PixelPoint(210.0,150.0))
            assertSame(accepted, state.editor.geometry)
            assertEquals(selected, state.selectedId)
            assertEquals(1, state.pathIndex)
            assertEquals(EditResult.Applied, state.undo())
            assertEquals(hole, state.path.points)
            assertEquals(points, doc.geometry.main.points)
        } finally { ui.close() }
    }

    @Test fun lineRemainsValidatedAcrossLoadingAndAnAccountChangeStartsFresh() = onUi {
        var source by mutableStateOf<TileSource<PixelPoint>?>(base("first"))
        var account by mutableStateOf(1)
        var deny by mutableStateOf(false)
        lateinit var model: GeometryEditor<PixelPoint, Unit>
        lateinit var state: LineEditorState<PixelPoint, Unit>
        val ui = scene {
            model = rememberLineEditor(account to "route", points, space) { if (deny) "locked" else null }
            source?.let { tile ->
                val camera = rememberTileMapState(points.first(), 1.0)
                state = rememberLineEditing(model, camera)
                TileMap(tile, state = camera) { lineEditor(state) }
            }
        }
        try {
            ui.frames(10)
            ui.until("ready") { state.canAct }
            val old = state
            val retained = model
            assertEquals(EditResult.Applied, retained.move("line/1", PixelPoint(180.0,155.0)))
            val accepted = retained.geometry
            source = null
            ui.frames(6)
            assertFalse(old.canAct)
            assertEquals(EditResult.Rejected, model.move("line/0", outside))
            deny = true
            source = base("second")
            ui.until("rebound") { state !== old && state.canAct }
            assertSame(retained, state.editor)
            assertSame(accepted, state.editor.geometry)
            assertTrue(state.canUndo)
            assertEquals(EditResult.Rejected, model.move("line/0", PixelPoint(100.0, 100.0)))
            assertEquals("locked", model.errorMessage)
            account++
            ui.until("new account") { model !== retained && state.canAct }
            assertEquals(points, model.geometry.main.points)
            assertFalse(state.canUndo)
        } finally { ui.close() }
    }

    @Test fun advancedEditorRejectsOutsideAndResetsForAnIncompatibleGrid() = onUi {
        var source by mutableStateOf(base("day"))
        lateinit var state: PathEditorState<PixelPoint, Unit>
        val ui = scene {
            val camera = rememberTileMapState(points.first(), 1.0)
            state = rememberLineEditorState("route", source, camera, points)
            TileMap(source, state = camera) { lineEditor(state) }
        }
        try {
            ui.frames(10)
            ui.until("attached") { state.canAct }
            val before = state
            val doc = before.editor
            assertEquals(EditResult.Rejected, doc.move("line/0", outside))
            assertNull(doc.beginSave())
            assertEquals(EditResult.Applied, doc.move("line/1", PixelPoint(90.0,100.0)))
            source = base("night")
            ui.until("compatible") { state !== before && state.canAct }
            assertSame(doc, state.editor)
            assertTrue(state.canUndo)
            val prior = state
            source = base("night", projection = PixelSpace("floor", 512, 512, 1, 512))
            ui.until("retiled plan") { state !== prior && state.canAct && state.camera.currentSpace?.grid == source.space.grid }
            assertSame(doc, state.editor)
            assertEquals(PixelPoint(90.0,100.0), state.path.points[1])
            assertTrue(state.canUndo)
            source = base("big", projection = PixelSpace("floor", 1024, 1024, 3))
            ui.until("new grid") { state.editor !== doc && state.canAct }
            assertEquals(points, state.path.points)
            assertFalse(state.canUndo)
        } finally { ui.close() }
    }

    private val shell = listOf(GeoPoint(2.0,-2.0), GeoPoint(2.0,2.0),
        GeoPoint(-2.0,2.0), GeoPoint(-2.0,-2.0))
    private val hole = listOf(GeoPoint(.5,-.5), GeoPoint(.5,.5), GeoPoint(-.5,0.0))
    private fun world(range: IntRange, tileSize: Int) =
        TileSource("world", WebMercatorSpace(range, tileSize)) { null }

    @Test fun geographicPyramidSwitchCancelsCaptureButKeepsHistoryAndHole() = onUi {
        var source by mutableStateOf(world(0..10, 256))
        lateinit var state: PathEditorState<GeoPoint, Unit>
        val ui = scene {
            PolygonEditorMap(source, shell, listOf(hole), sessionKey = "parcel", layer = {
                state = it
                polygonEditor(it)
            }) { _, _ -> fail("unexpected save") }
        }
        try {
            ui.frames(10)
            ui.until("ready") { state.canAct }
            val old = state
            val doc = old.editor
            old.selectPath(doc.geometry.holes.single().id)
            old.selectAdjacent(true)
            assertEquals(EditResult.Applied, old.insertNextToSelected())
            val selected = old.selectedId
            val accepted = doc.geometry
            assertTrue(old.pickSelected())
            ui.until("armed") { old.operation?.ready == true }
            val stale = assertNotNull(old.operation)
            source = world(2..9,512)
            ui.until("new grid") { state !== old && state.canAct && state.camera.currentSpace?.grid == source.space.grid }
            assertFalse(old.canAct)
            old.finish(stale, GeoPoint(.25,.25))
            assertSame(doc,state.editor)
            assertSame(accepted,doc.geometry)
            assertEquals(selected,state.selectedId)
            assertEquals(1,state.pathIndex)
            assertEquals(EditResult.Applied,state.undo())
            assertEquals(hole,state.path.points)
            assertEquals(EditResult.Applied,state.redo())
            assertEquals(accepted.main.points, doc.geometry.main.points)
            assertEquals(accepted.holes.single().points, doc.geometry.holes.single().points)
            assertEquals(accepted.holes.single().vertices.map { it.id }, state.path.vertices.map { it.id })
            assertEquals(selected, state.selectedId)
        } finally { ui.close() }
    }

    @Test fun polygonModelOutlivesLoadingButNotAnotherAccountOrProjection() = onUi {
        var source by mutableStateOf<TileSource<GeoPoint>?>(world(0..10,256))
        var account by mutableStateOf(1)
        val fallback = WebMercatorSpace()
        lateinit var model: GeometryEditor<GeoPoint, Unit>
        lateinit var state: PathEditorState<GeoPoint, Unit>
        val ui = scene {
            model = rememberPolygonEditor(account to "parcel", shell, listOf(hole), space = source?.space ?: fallback)
            source?.let { tile ->
                val camera = rememberTileMapState(shell.first(),5.0)
                state = rememberPolygonEditing(model,camera)
                TileMap(tile,state = camera) { polygonEditor(state) }
            }
        }
        try {
            ui.frames(10)
            ui.until("ready") { state.canAct }
            val old = state
            val doc = model
            old.selectPath(doc.geometry.holes.single().id)
            old.selectAdjacent(true)
            assertEquals(EditResult.Applied,old.insertNextToSelected())
            val accepted = doc.geometry
            source = null
            ui.frames(5)
            assertFalse(old.canAct)
            assertSame(doc,model)
            source = world(2..9,512)
            ui.until("restored") { state !== old && state.canAct }
            assertSame(accepted,model.geometry)
            assertTrue(state.canUndo)
            assertEquals(1,state.pathIndex)
            account++
            ui.until("new user") { model !== doc && state.canAct }
            assertFalse(state.canUndo)
            assertEquals(hole,model.geometry.holes.single().points)
        } finally { ui.close() }
    }

    @Test fun domainCompatibilityIsNotJustAStringComparison() {
        assertTrue(space.supportsDocument(PixelSpace("floor",512,512,1,512)))
        assertFalse(space.supportsDocument(PixelSpace("other",512,512,2)))
        assertFalse(space.supportsDocument(PixelSpace("floor",1024,512,2)))
        val custom = object : MapSpace<PixelPoint> by space {}
        assertFalse(space.supportsDocument(custom))
        assertFalse(custom.supportsDocument(object : MapSpace<PixelPoint> by PixelSpace("floor",512,512,1,512) {}))
        assertTrue(WebMercatorSpace(0..10).supportsDocument(WebMercatorSpace(3..12,512)))
    }

    @Test fun sharedHandleSettingsAndIndividualOverridesKeepTheSameDocument() = onUi {
        val source = base("plan")
        var limit by mutableStateOf(2)
        var override by mutableStateOf(false)
        var count = 0
        lateinit var state: PathEditorState<PixelPoint, Unit>
        val ui = scene {
            val settings = EditorHandleSettings(limit, showMidpoints = false, minHandleSpacing = 0.dp)
            CompositionLocalProvider(LocalEditorHandleSettings provides settings) {
                LineEditorMap(source, points, layer = { current ->
                    state = current
                    count = 0
                    val name: (LineHandle<PixelPoint, Unit>) -> String = {
                        check(!it.isMidpoint)
                        count++
                        it.key
                    }
                    if (override) lineEditor(current, maxVertexHandles = 1, label = name)
                    else lineEditor(current, label = name)
                }) {}
            }
        }
        try {
            ui.until("two handles") { count == 2 }
            val initial = state
            state.selectAdjacent(true)
            assertEquals(EditResult.Applied, state.insertNextToSelected())
            limit = 4
            ui.until("updated defaults") { count == 4 }
            override = true
            ui.until("explicit limit") { count == 1 }
            assertSame(initial, state)
            assertTrue(state.canUndo)
        } finally { ui.close() }
    }
}
