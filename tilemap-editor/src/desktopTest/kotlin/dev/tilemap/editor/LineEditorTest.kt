@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.editor

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.sample.*
import kotlin.test.*

private typealias Point = PixelPoint
private val a = Point(864.0, 1024.0)
private val b = Point(1024.0, 1024.0)
private val c = Point(1184.0, 1024.0)
private val mid = Point(944.0, 1024.0)
private val initial = listOf(a, b, c)
private val plan = PixelSpace("plan", 2048, 2048, 4)
private val source = TileSource("plan", plan) { null }
private val quick = TileMapBehavior(idleMillis = 30)
private val red = Color(0xFFCC260F)
private val shift = Offset(0f, -84f)

private class Fixture(val model: GeometryEditor<Point, Unit>) {
    lateinit var editing: LineEditorState<Point, Unit>
    lateinit var camera: TileMapState<Point>
    lateinit var ui: ImageComposeScene
    val results = mutableListOf<EditResult>()
    var placement: LinePlacement<Point>? = null
    var picker: LocationPickerState<Point>? = null
    var taps = 0
    var pans = 0
    var longPresses = 0
    fun cameraReady() = ::camera.isInitialized && camera.isViewportSettled
    val points get() = model.geometry.main.points
    fun project(point: Point) = checkNotNull(camera.pointToScreen(point))

    suspend fun begin(point: Point) {
        val center = project(point)
        ui.sendPointerEvent(PointerEventType.Press, center, type = PointerType.Touch)
        repeat(6) { i ->
            ui.frames(1)
            ui.sendPointerEvent(PointerEventType.Move, center + shift * ((i + 1) / 6f), type = PointerType.Touch)
        }
        ui.frames(3)
    }

    suspend fun release(point: Point) {
        ui.sendPointerEvent(PointerEventType.Release, project(point) + shift, type = PointerType.Touch)
        ui.frames(5)
    }

    suspend fun aim() {
        assertTrue(editing.pickSelected())
        ui.until("picker ready") { picker?.canConfirm == true && placement?.enabled == true }
        ui.frames(3)
    }
}

private fun exercise(
    deferred: Boolean = false,
    showMidpoints: Boolean = true,
    test: suspend Fixture.() -> Unit
) = onUi {
    val fixture = Fixture(GeometryEditor(EditGeometry.line(initial), deferValidation = deferred))
    fixture.ui = scene(512) {
        val camera = rememberTileMapState(b, 3.0)
        val editing = rememberLineEditing(fixture.model, camera, onResult = { fixture.results.add(it) })
        SideEffect { fixture.camera = camera; fixture.editing = editing }
        TileMap(
            source, state = camera, behavior = quick, onMapClick = { fixture.taps++ },
            onGestureStart = { fixture.pans++ }, onMapLongClick = { fixture.longPresses++ }
        ) {
            lineEditor(editing, previewColor = red, showMidpoints = showMidpoints, picker = { action ->
                locationPicker(
                    enabled = action.enabled, isAllowed = action.isAllowed, onCancel = action.cancel,
                    controls = { picker -> SideEffect { fixture.placement = action; fixture.picker = picker } },
                    onConfirm = action.confirm
                )
            })
        }
    }
    try {
        fixture.ui.until("map ready") { fixture.cameraReady() }
        fixture.ui.frames(4)
        fixture.test()
    } finally {
        fixture.ui.close()
    }
}

class LineEditorTest {
    @Test fun firstMiddleAndLastUpdateOnlyOnRelease() = exercise {
        for ((i, point) in initial.withIndex()) {
            val id = model.geometry.main.vertices[i].id
            begin(point)
            assertTrue(editing.isDragging)
            assertEquals(initial, points)
            assertEquals(0, model.undoCount)
            assertEquals(b, camera.center)
            val neighbor = if (i == 0) b else initial[i-1]
            val sample = (project(point) + shift + project(neighbor)) / 2f
            assertEquals(red.toArgb(), ui.pixel(sample.x.toInt(), sample.y.toInt()))
            release(point)
            assertFalse(editing.inProgress)
            assertEquals(Point(point.x, point.y-84), points[i])
            assertEquals(EditSelection.Vertex(id), model.selection)
            assertEquals(1, model.undoCount)
            assertEquals(EditResult.Applied, model.undo())
            assertEquals(initial, points)
            ui.frames(3)
        }
        assertEquals(0, taps + pans + longPresses)
    }

    @Test fun midpointTransfersToNewVertexOnlyAfterDropAndReplaysSameId() = exercise {
        val old = model.geometry.main.vertices.map { it.id }
        begin(mid)
        assertTrue(editing.isDragging)
        assertEquals(3, points.size)
        release(mid)
        assertEquals(listOf(a, Point(944.0, 940.0), b, c), points)
        val result = model.geometry.main.vertices
        assertEquals(old, result.filterIndexed { i,_ -> i != 1 }.map { it.id })
        assertEquals(1, model.undoCount)
        model.undo()
        assertEquals(initial, points)
        model.redo()
        assertEquals(result, model.geometry.main.vertices)
        assertEquals(0, taps + pans + longPresses)
    }

    @Test fun cancelInsertionAndStaleDropLeaveHistoryAlone() = exercise {
        val id = model.geometry.main.vertices[1].id
        model.move(id, Point(1024.0, 1050.0))
        model.undo()
        ui.frames(3)
        begin(mid)
        assertTrue(editing.cancel())
        release(mid)
        assertEquals(initial, points)
        assertTrue(model.canRedo)
        begin(b)
        model.discard()
        ui.frames(3)
        release(b)
        assertEquals(initial, points)
        assertTrue(results.isEmpty())
        assertFalse(editing.inProgress)
    }

    @Test fun midpointClickAndLastVertexToolbarInsertion() = exercise {
        ui.tap(176, 256)
        assertEquals(listOf(a, mid, b, c), points)
        model.undo()
        ui.frames(4)
        ui.tap(416, 256)
        assertEquals(EditResult.Applied, editing.insertNextToSelected())
        assertEquals(listOf(a, b, Point(1104.0, 1024.0), c), points)
        assertFalse(model.canRedo)
        assertEquals(0, taps + pans + longPresses)
    }

    @Test fun hiddenMidpointsLetMapClicksThrough() = exercise(showMidpoints = false) {
        ui.tap(176, 256)
        assertEquals(1, taps)
        assertEquals(initial, points)
    }

    @Test fun reticleOwnsInputAndCommitsOnlyExplicitConfirmation() = exercise {
        assertFalse(editing.pickSelected())
        ui.tap(96, 256)
        val id = model.geometry.main.vertices.first().id
        aim()
        assertEquals(a, camera.center)
        assertTrue(editing.isPicking)
        assertFalse(editing.canAct)
        assertEquals(EditResult.Busy, editing.insertNextToSelected())
        // Drag the background from the crosshair. No draggable vertex may intercept this.
        val start = project(a)
        ui.sendPointerEvent(PointerEventType.Press, start, type = PointerType.Touch)
        repeat(8) { i ->
            ui.frames(2)
            ui.sendPointerEvent(PointerEventType.Move, start + Offset(-10f*(i+1), 0f), type = PointerType.Touch)
        }
        ui.frames(10)
        ui.sendPointerEvent(PointerEventType.Release, start + Offset(-80f, 0f), type = PointerType.Touch)
        ui.until("pan settled") { camera.center.x > a.x + 20 && picker?.canConfirm == true }
        val expected = camera.center
        assertEquals(initial, points)
        assertEquals(0, model.undoCount)
        assertTrue(checkNotNull(picker).confirm())
        ui.frames(4)
        assertFalse(editing.isPicking)
        assertEquals(expected, points.first())
        assertEquals(EditSelection.Vertex(id), model.selection)
        assertEquals(1, model.undoCount)
        assertEquals(0, taps + longPresses)
        assertTrue(pans > 0)
    }

    @Test fun cancelPickerAndStaleActionsNeverMoveAReopenedSelection() = exercise {
        ui.tap(256, 256)
        aim()
        val old = checkNotNull(placement)
        camera.moveTo(Point(1024.0, 1080.0))
        ui.frames(4)
        old.cancel()
        ui.frames(4)
        assertFalse(editing.isPicking)
        assertEquals(initial, points)
        model.select(EditSelection.Vertex(model.geometry.main.vertices[2].id))
        aim()
        old.confirm(a)
        old.cancel()
        assertTrue(editing.isPicking)
        assertEquals(initial, points)
        assertTrue(checkNotNull(picker).confirm())
        assertEquals(0, model.undoCount)
        assertEquals(EditResult.NoChange, results.last())
        ui.frames(4)
        aim()
        val action = checkNotNull(placement)
        model.sourceChanged(4)
        ui.frames(3)
        action.confirm(Point(1220.0, 1010.0))
        assertFalse(editing.inProgress)
        assertFalse(editing.pickSelected())
        assertEquals(initial, points)
    }

    @Test fun deferredDropCanBeRejectedWithoutMovingTheDraft() = exercise(deferred = true) {
        begin(b)
        release(b)
        assertEquals(EditResult.Checking, results.single())
        assertFalse(editing.canAct)
        assertEquals(initial, points)
        assertEquals(0, model.undoCount)
        model.resolve(checkNotNull(model.pendingCheck), "Denied")
        assertEquals(initial, points)
        assertTrue(editing.canAct)
        assertEquals("Denied", model.errorMessage)
    }

    @Test fun projectionAndDateline() {
        val geo = WebMercatorSpace()
        val start = GeoPoint(55.0,30.0)
        val end = GeoPoint(65.0,40.0)
        val center = geo.midpoint(start, end)
        assertEquals(60.38127774, center.latitude, 1e-7)
        assertEquals(35.0, center.longitude, 1e-7)
        assertFalse(geo.fitsSegment(GeoPoint(0.0,179.0), GeoPoint(0.0,-179.0)))
        assertTrue(geo.fitsSegment(GeoPoint(0.0,-90.0), GeoPoint(0.0,90.0)))
        assertEquals(mid, plan.midpoint(a, b))
    }

    @Test fun typedMidpointDragCreatesOneVertexAndRetainsAttributes() = onUi {
        val model = GeometryEditor(EditGeometry.line(VertexPath("track", listOf(
            Vertex("a/x", a, 20), Vertex("x/b", b, 40), Vertex("b", c, 80)
        ))))
        var calls = 0
        lateinit var camera: TileMapState<Point>
        val ui = scene {
            val map = rememberTileMapState(b, 3.0)
            val editing = rememberLineEditing(model, map, createVertex = { left, right, point ->
                calls++
                Vertex("custom", point, (left.attributes + right.attributes) / 2)
            })
            SideEffect { camera = map }
            TileMap(source, state = map, behavior = quick) {
                lineEditor(editing, label = { it.key })
            }
        }
        try {
            ui.frames(8)
            ui.until("map ready") { camera.isViewportSettled }
            ui.frames(4)
            val pos = checkNotNull(camera.pointToScreen(mid))
            ui.sendPointerEvent(PointerEventType.Press, pos, type = PointerType.Touch)
            repeat(5) {
                ui.frames(2)
                ui.sendPointerEvent(PointerEventType.Move, pos + shift * ((it+1)/5f), type = PointerType.Touch)
            }
            ui.frames(3)
            assertEquals(0, calls)
            ui.sendPointerEvent(PointerEventType.Release, pos + shift, type = PointerType.Touch)
            ui.frames(4)
            assertEquals(1, calls)
            assertEquals(1, model.undoCount)
            assertEquals(Vertex("custom", Point(944.0,940.0), 30), model.geometry.main.vertices[1])
            model.undo()
            model.redo()
            assertEquals(1, calls)
            assertEquals(listOf(20,30,40,80), model.geometry.main.vertices.map { it.attributes })
        } finally { ui.close() }
    }

    @Test fun zeroSpacingKeepsConsecutiveWindowWithoutChangingData() = onUi {
        val path = List(10_000) { Point(it / 5.0, 1024.0) }
        val model = GeometryEditor(EditGeometry.line(path))
        lateinit var editing: LineEditorState<Point, Unit>
        var lastHandles = emptyList<Int>()
        val ui = scene {
            val map = rememberTileMapState(b, 3.0)
            val current = rememberLineEditing(model, map)
            SideEffect { editing = current }
            TileMap(source, state = map, behavior = quick) {
                val rendered = mutableListOf<Int>()
                lineEditor(current, maxVertexHandles = 9, minHandleSpacing = 0.dp, label = {
                    rendered.add(it.index)
                    "point ${it.index}"
                })
                lastHandles = rendered
            }
        }
        try {
            ui.until("first window") { lastHandles.size == 9 }
            assertEquals((5116..5124).toList(), lastHandles)
            editing.camera.moveTo(Point(1400.0, 1024.0))
            ui.until("next window") { 7000 in lastHandles }
            assertEquals((6996..7004).toList(), lastHandles)
            assertEquals(path, model.geometry.main.points)
        } finally { ui.close() }
    }

    @Test fun duplicateAndUnsafePreviewEdgesAreRejected() {
        val line = EditGeometry.line(initial)
        val vertex = line.main.vertices[1]
        val operation = LineOperation(LineHandle(1, vertex, null, b), DraftVersion(0), plan, line.main, false)
        assertFalse(operation.allowed(a))
        assertFalse(operation.allowed(c))
        val geo = EditGeometry.line(listOf(GeoPoint(0.0, 177.0), GeoPoint(0.0,179.0)))
        val end = geo.main.vertices.last()
        val moving = LineOperation(LineHandle(1, end, null, end.point), DraftVersion(0),
            WebMercatorSpace(), geo.main, false)
        assertFalse(moving.allowed(GeoPoint(0.0,-179.0)))
        assertTrue(moving.allowed(GeoPoint(0.0,178.0)))
    }
}
