@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.editor

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.sample.*
import kotlin.math.roundToInt
import kotlin.test.*

private fun square(x: Double, width: Double) = listOf(
    PixelPoint(x,x), PixelPoint(x+width,x), PixelPoint(x+width,x+width), PixelPoint(x,x+width)
)

private val shell = square(800.0,448.0)
private val holes = listOf(square(880.0,128.0), square(1040.0,128.0))
private val center = PixelPoint(1024.0,1024.0)
private val land = Color(0xFF7AE170)
private val invalid = Color(0xFFBD1133)

private class Parcel(deferred: Boolean) {
    val space = PixelSpace("parcel", 2048, 2048, 4)
    val source = TileSource("city",space) { null }
    val model = GeometryEditor(EditGeometry.polygon(shell, holes), deferValidation = deferred, polygonSpace = space)
    lateinit var editing: PathEditorState<PixelPoint, Unit>
    lateinit var camera: TileMapState<PixelPoint>
    lateinit var ui: ImageComposeScene
    var picker: LocationPickerState<PixelPoint>? = null
    var placement: LinePlacement<PixelPoint>? = null
    var padding by mutableStateOf(PaddingValues(0.dp))
    val results = mutableListOf<EditResult>()
    var fill by mutableStateOf(PolygonFillPreview.Accepted)
    var tint by mutableStateOf(land)
    var mode by mutableStateOf(EditorPreviewMode.Overlay)
    var taps = 0
    var pans = 0
    fun ready() = ::camera.isInitialized && camera.isViewportSettled
    fun xy(point: PixelPoint) = checkNotNull(camera.pointToScreen(point))

    suspend fun focus(i: Int) {
        assertEquals(EditResult.Applied, editing.selectPath(model.geometry.paths[i].id))
        ui.frames(4)
        assertEquals(i, editing.pathIndex)
    }

    suspend fun tap(point: PixelPoint) {
        val pos = xy(point)
        ui.tap(pos.x.roundToInt(), pos.y.roundToInt())
    }

    suspend fun drag(point: PixelPoint, shift: Offset, preview: () -> Unit = {}) {
        val start = xy(point)
        ui.sendPointerEvent(PointerEventType.Press, start, type = PointerType.Touch)
        repeat(6) {
            ui.frames(1)
            ui.sendPointerEvent(PointerEventType.Move, start + shift * ((it+1)/6f), type = PointerType.Touch)
        }
        ui.frames(4)
        assertTrue(editing.isDragging)
        preview()
        ui.sendPointerEvent(PointerEventType.Release, start + shift, type = PointerType.Touch)
        ui.frames(6)
    }
}

private fun parcelTest(deferred: Boolean = false, run: suspend Parcel.() -> Unit) = onUi {
    val p = Parcel(deferred)
    p.ui = scene(512) {
        val camera = rememberTileMapState(center,3.0)
        val editing = rememberPolygonEditing(p.model,camera,onResult = { p.results.add(it) })
        SideEffect { p.camera = camera; p.editing = editing }
        TileMap(p.source, state = camera, contentPadding = p.padding, behavior = TileMapBehavior(idleMillis = 30),
            onMapClick = { p.taps++ }, onGestureStart = { p.pans++ }) {
            polygonEditor(editing, fillColor = land, errorColor = invalid, width = 5.dp,
                fillPreview = p.fill, previewFillColor = p.tint, previewMode = p.mode, picker = { action ->
                locationPicker(enabled = action.enabled, isAllowed = action.isAllowed, onCancel = action.cancel,
                    controls = { picker -> SideEffect { p.placement = action; p.picker = picker } },
                    onConfirm = action.confirm)
            })
        }
    }
    try {
        p.ui.until("map ready") { p.ready() }
        p.ui.frames(5)
        p.run()
    } finally {
        p.ui.close()
    }
}

class PolygonEditorTest {
    @Test fun dynamicInsertionRemovesAreaAndCanBeSwitchedOffDuringDrag() = parcelTest {
        val mid = PixelPoint(800.0,1024.0)
        val start = xy(mid)
        val end = start + Offset(56f,0f)
        val initial = model.geometry
        ui.sendPointerEvent(PointerEventType.Press, start, type = PointerType.Touch)
        ui.frames(1)
        ui.sendPointerEvent(PointerEventType.Move, end, type = PointerType.Touch)
        ui.frames(4)
        assertTrue(editing.isDragging)
        assertEquals(land.toArgb(), ui.pixel(56,250))
        fill = PolygonFillPreview.Dynamic
        ui.frames(4)
        assertNotEquals(land.toArgb(), ui.pixel(56,250))
        assertEquals(land.toArgb(), ui.pixel(144,250))
        assertSame(initial, model.geometry)
        fill = PolygonFillPreview.Accepted
        ui.frames(4)
        assertEquals(land.toArgb(), ui.pixel(56,250))
        fill = PolygonFillPreview.Dynamic
        ui.frames(3)
        ui.sendPointerEvent(PointerEventType.Release, end, type = PointerType.Touch)
        ui.frames(6)
        assertEquals(1,model.undoCount)
        assertEquals(5,model.geometry.main.points.size)
        assertNotEquals(land.toArgb(), ui.pixel(56,250))
        assertEquals(EditResult.Applied, model.undo())
        ui.frames(5)
        assertEquals(land.toArgb(), ui.pixel(56,250))
    }

    @Test fun movingHoleShowsItsNewAreaAndPreservesOtherHole() = parcelTest {
        fill = PolygonFillPreview.Dynamic
        tint = Color.Magenta
        focus(1)
        val initial = model.geometry
        assertNotEquals(land.toArgb(),ui.pixel(133,137))
        drag(holes[0][0], Offset(56f,40f)) {
            assertNull(editing.previewIssue)
            assertEquals(tint.toArgb(),ui.pixel(133,137))
            assertNotEquals(tint.toArgb(),ui.pixel(330,330))
            assertNotEquals(tint.toArgb(),ui.pixel(196,198))
            assertSame(initial, model.geometry)
        }
        assertEquals(land.toArgb(),ui.pixel(133,137))
        assertEquals(1,model.undoCount)
        assertEquals(initial.holes[1].points,model.geometry.holes[1].points)
    }

    @Test fun invalidDynamicFillRevertsAndDoesNotOverrideErrorEdges() = parcelTest {
        fill = PolygonFillPreview.Dynamic
        tint = Color.Cyan
        focus(1)
        drag(holes[0][0], Offset(-100f,0f)) {
            assertEquals(PolygonIssue.Kind.RingContact, editing.previewIssue?.kind)
            assertEquals(land.toArgb(), ui.pixel(78,144))
            assertEquals(invalid.toArgb(), ui.pixel(70,112))
        }
        assertEquals(0,model.undoCount)
    }

    @Test fun deferredDropLeavesOnlyAcceptedFillEvenWithPolylineEdges() = parcelTest(true) {
        fill = PolygonFillPreview.Dynamic
        mode = EditorPreviewMode.Polyline
        focus(1)
        drag(holes[0][0], Offset(56f,40f)) {
            assertEquals(land.toArgb(),ui.pixel(133,137))
        }
        assertNotEquals(land.toArgb(),ui.pixel(133,137))
        assertEquals(EditResult.Applied,model.resolve(assertNotNull(model.pendingCheck)))
        ui.frames(5)
        assertEquals(land.toArgb(),ui.pixel(133,137))
    }

    @Test fun dynamicReticleTracksCameraAndCancellation() = parcelTest {
        fill = PolygonFillPreview.Dynamic
        tint = Color.Magenta
        focus(1)
        tap(holes[0][0])
        assertTrue(editing.pickSelected())
        ui.until("picker ready") { placement?.enabled == true && picker?.canConfirm == true }
        camera.moveTo(PixelPoint(936.0,920.0),3.0)
        ui.until("valid") { editing.previewIssue == null && picker?.canConfirm == true }
        ui.frames(5)
        val sample = xy(PixelPoint(901.0,905.0))
        assertEquals(tint.toArgb(),ui.pixel(sample.x.roundToInt(),sample.y.roundToInt()))
        checkNotNull(placement).cancel()
        ui.frames(6)
        assertNotEquals(tint.toArgb(),ui.pixel(sample.x.roundToInt(),sample.y.roundToInt()))
        assertEquals(0,model.undoCount)
    }

    @Test fun previewDoesNotReuseAnotherProjectionWithTheSameIdAndGrid() = parcelTest {
        val vertex = model.geometry.main.vertices.first()
        val handle = LineHandle(0,vertex,null,vertex.point)
        val other = object : MapSpace<PixelPoint> by space {
            override fun project(point: PixelPoint): UnitPoint {
                require(point != shell[2])
                return space.project(point)
            }
        }
        fun operation(projection: MapSpace<PixelPoint>) =
            LineOperation(handle,model.version,projection,model.geometry.main,false,closed=true)
        val candidate = PixelPoint(810.0,810.0)
        assertNull(editing.issueAt(operation(space),candidate))
        assertEquals(PolygonIssue(PolygonIssue.Kind.OutOfBounds,0,2),
            editing.issueAt(operation(other),candidate))
        assertNull(editing.issueAt(operation(space),candidate))
        assertEquals(0,model.undoCount)
    }

    @Test fun rejectedHoleDragShowsErrorAndKeepsAcceptedFill() = parcelTest {
        focus(1)
        val initial = model.geometry
        val version = model.version
        assertEquals(land.toArgb(), ui.pixel(78,144))
        assertNotEquals(land.toArgb(), ui.pixel(176,176))
        drag(holes[0][0], Offset(-100f,0f)) {
            assertEquals(PolygonIssue.Kind.RingContact, editing.previewIssue?.kind)
            assertSame(initial, model.geometry)
            assertEquals(land.toArgb(), ui.pixel(78,144))
            assertEquals(invalid.toArgb(), ui.pixel(70,112))
            assertEquals(EditResult.Busy, editing.selectPath("outer"))
        }
        assertSame(initial, model.geometry)
        assertSame(version, model.version)
        assertEquals(PolygonIssue.Kind.RingContact, model.polygonIssue?.kind)
        assertEquals(EditResult.Rejected, results.single())
        assertEquals(0, model.undoCount)
        assertEquals(center, camera.center)
        assertEquals(0,taps+pans)
        drag(holes[0][0], Offset(40f,12f)) { assertNull(editing.previewIssue) }
        assertNull(model.polygonIssue)
        assertEquals(PixelPoint(920.0,892.0), model.geometry.holes[0].points.first())
        assertEquals(1,model.undoCount)
    }

    @Test fun closingMidpointSupportsDragClickToolbarUndoAndRedo() = parcelTest {
        val mid = PixelPoint(800.0,1024.0)
        drag(mid,Offset(42f,0f)) {
            assertEquals(4, editing.path.vertices.size)
            assertNull(editing.previewIssue)
        }
        assertEquals(shell + PixelPoint(842.0,1024.0),editing.path.points)
        focus(2)
        val last = holes[1].last()
        tap(last)
        assertEquals(EditResult.Applied,editing.insertNextToSelected())
        val added = editing.path.vertices.last()
        assertEquals(PixelPoint(1040.0,1104.0),added.point)
        model.undo()
        assertEquals(2,editing.pathIndex)
        assertEquals("hole/1/3",editing.selectedId)
        model.redo()
        assertEquals(added,editing.path.vertices.last())
        assertEquals(2,model.undoCount)
        model.undo()
        ui.frames(4)
        tap(added.point)
        assertEquals(holes[1]+added.point,editing.path.points)
        assertEquals(holes[0],model.geometry.holes.first().points)
        assertEquals(0,taps+pans)
    }

    @Test fun lastVertexAndFirstVertexWrapWithoutDuplicateClosingPoint() = parcelTest {
        focus(1)
        drag(holes[0].last(),Offset(-36f,16f))
        assertEquals(PixelPoint(844.0,1024.0),editing.path.points.last())
        assertEquals("hole/0/3",editing.selectedId)
        tap(editing.path.points.last())
        assertNull(editing.selectedId)
        assertEquals(1,editing.pathIndex)
        drag(holes[0].first(),Offset(20f,16f))
        assertEquals(4,editing.path.points.size)
        assertEquals(2,model.undoCount)
        assertEquals(EditResult.Applied,model.removeSelected())
        assertEquals(1,editing.pathIndex)
        assertFalse(model.canRemove)
        assertEquals(3,editing.path.points.size)
        assertEquals(0,taps+pans)
    }

    @Test fun reticleRefusesCrossingAndCommitsOnlyAfterValidPlacementWithPadding() = parcelTest {
        focus(2)
        tap(holes[1].last())
        assertTrue(editing.pickSelected())
        ui.until("picker ready") { picker?.canConfirm == true && placement?.enabled == true }
        padding = PaddingValues(start = 32.dp, bottom = 48.dp)
        ui.frames(8)
        camera.moveTo(PixelPoint(990.0,990.0),2.5)
        ui.until("outside") { editing.previewIssue != null && picker?.canConfirm == false }
        assertFalse(checkNotNull(picker).confirm())
        assertEquals(0,model.undoCount)
        val target = PixelPoint(1024.0,1196.0)
        camera.moveTo(target,2.5)
        ui.until("valid") { editing.previewIssue == null && picker?.canConfirm == true }
        val expected = camera.center
        assertTrue((xy(expected) - Offset(272f,232f)).getDistance() < 1f)
        assertTrue(checkNotNull(picker).confirm())
        ui.frames(5)
        assertEquals(expected,editing.path.points.last())
        assertEquals(2,editing.pathIndex)
        assertEquals(1,model.undoCount)
        assertEquals(holes.first(),model.geometry.holes.first().points)
    }

    @Test fun deferralAndCancellationKeepOriginalGeometryAndStaleCallbacksInactive() = parcelTest(true) {
        focus(1)
        val original = model.geometry
        drag(holes.first().last(),Offset(-32f,0f))
        assertSame(original,model.geometry)
        assertFalse(editing.canAct)
        val ticket = assertNotNull(model.pendingCheck)
        assertEquals(EditResult.Rejected,model.resolve(ticket,"Denied"))
        assertSame(original,model.geometry)
        ui.frames(4)
        tap(holes.first().last())
        assertTrue(editing.pickSelected())
        ui.until("picker ready") { picker?.canConfirm == true && placement?.enabled == true }
        val old = checkNotNull(placement)
        old.cancel()
        focus(2)
        old.confirm(PixelPoint(864.0,944.0))
        assertSame(original,model.geometry)
        assertNull(model.pendingCheck)
        assertEquals(0,model.undoCount)
        assertEquals(2,editing.pathIndex)
    }

    @Test fun cancelAndExternalSelectionDuringCaptureDoNotInsertIntoAnotherRing() = parcelTest {
        focus(1)
        val mid = PixelPoint(880.0,944.0)
        drag(mid,Offset(-24f,0f)) { assertTrue(editing.cancel()) }
        drag(mid,Offset(-28f,0f)) { model.select(EditSelection.Path("hole/1")) }
        assertEquals(2,editing.pathIndex)
        assertEquals(holes,model.geometry.holes.map { it.points })
        assertEquals(0,model.undoCount)
    }
}
