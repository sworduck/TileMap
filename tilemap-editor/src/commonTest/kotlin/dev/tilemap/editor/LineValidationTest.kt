package dev.tilemap.editor

import dev.tilemap.*
import kotlin.test.*

class LineValidationTest {
    private val space = PixelSpace("plan", 512, 512, 2)
    private val a = PixelPoint(0.0, 0.0)
    private val b = PixelPoint(256.0, 200.0)
    private val c = PixelPoint(512.0, 512.0)
    private val outside = PixelPoint(513.0, 256.0)
    private val original = EditGeometry.line(listOf(a, b, c))

    @Test fun rejectedMoveAndInsertLeaveBothStacksAndSelectionIntact() {
        val model = GeometryEditor(original, lineSpace = space, baseRevision = 7)
        assertEquals(EditResult.Applied, model.move("line/0", PixelPoint(0.0, 512.0)))
        assertEquals(EditResult.Applied, model.move("line/2", PixelPoint(512.0, 0.0)))
        model.undo()
        model.select(EditSelection.Vertex("line/1"))
        val version = model.version
        val selection = model.selection
        val accepted = model.geometry
        for (position in listOf(outside, PixelPoint(1.0, 513.0), PixelPoint(900.0, 256.0))) {
            assertEquals(EditResult.Rejected, model.move("line/1", position))
            assertEquals(EditResult.Rejected, model.insertBetween("line/0","line/1",Vertex("id", position)))
            assertSame(accepted, model.geometry)
            assertSame(version, model.version)
            assertSame(selection, model.selection)
            assertEquals(1, model.undoCount)
            assertEquals(1, model.redoCount)
            assertTrue(model.isDirty)
            assertNull(model.pendingCheck)
            assertNotNull(model.errorMessage)
        }
        assertEquals(EditResult.Applied, model.redo())
        assertEquals(EditResult.Applied, model.insertBetween("line/0","line/1",Vertex("id", a)))
        val ticket = assertNotNull(model.beginSave())
        assertEquals(7L, ticket.baseRevision)
        assertNull(space.routeIssue(ticket.geometry.main.points))
        assertNotNull(space.routeBounds(ticket.geometry.main.points))
        assertEquals(EditResult.Applied, model.saved(ticket, 8))
        assertFalse(model.isDirty)
    }

    @Test fun restoreValidatesBothHistoryDirectionsAndKeepsTheProjectionForFutureEdits() {
        val loose = GeometryEditor(original)
        assertEquals(EditResult.Applied, loose.move("line/0", outside))
        assertFailsWith<IllegalArgumentException> { loose.checkpoint("a", space.id).restore("a", space, 0) }
        loose.undo()
        assertFailsWith<IllegalArgumentException> { loose.checkpoint("a", space.id).restore("a", space, 0) }
        loose.redo()
        loose.move("line/0", a)
        assertFailsWith<IllegalArgumentException> { loose.checkpoint("a", space.id).restore("a", space, 0) }

        val bound = GeometryEditor(original, lineSpace = space)
        bound.move("line/1", PixelPoint(40.0, 80.0))
        val restored = bound.checkpoint("a", space.id).restore("a", space, 0, deferValidation = true)
        assertEquals(EditResult.Rejected, restored.move("line/0", outside))
        assertNull(restored.pendingCheck)
        assertEquals(EditResult.Applied, restored.undo())
        assertEquals(EditResult.Applied, restored.redo())
        assertEquals(EditResult.Checking, restored.move("line/0", b))
        val check = assertNotNull(restored.pendingCheck)
        assertEquals(EditResult.Applied, restored.resolve(check))
        val reopened = restored.checkpoint("a", space.id).restore("a", space, 0)
        assertEquals(restored.geometry.main.points, reopened.geometry.main.points)
        assertEquals(reopened.geometry, assertNotNull(reopened.beginSave()).geometry)
    }

    @Test fun rejectBeforeRulesAndDeferAndDoNotSwallowApplicationExceptions() {
        var count = 0
        val editor = GeometryEditor(original, lineSpace = space, deferValidation = true) {
            count++
            if (count == 2) throw IllegalArgumentException("application")
            "disabled"
        }
        assertEquals(EditResult.Rejected, editor.move("line/1", outside))
        assertEquals(0, count)
        assertFalse(editor.isDirty)
        assertNull(editor.beginSave())
        assertEquals(EditResult.Rejected, editor.move("line/1", PixelPoint(24.0, 24.0)))
        assertEquals("disabled", editor.errorMessage)
        assertEquals("application", assertFailsWith<IllegalArgumentException> {
            editor.move("line/1", PixelPoint(20.0, 30.0))
        }.message)
        assertSame(original, editor.geometry)
        assertNull(editor.pendingCheck)
    }

    @Test fun drawingRejectsInvalidPointsWithoutLosingRedoAndReviewBindsTheSpace() {
        assertTrue(EditorDraft(space, false, listOf(outside, b), emptyList()).invalidInput)
        assertFailsWith<IllegalArgumentException> {
            GeometryEditor(EditGeometry.line(listOf(a, outside)), lineSpace = space)
        }
        assertFailsWith<IllegalArgumentException> {
            GeometryEditor(EditGeometry.polygon(listOf(a,b,c)), lineSpace = space)
        }
        val draft = EditorDraft(space, false, emptyList(), emptyList())
        draft.append(a)
        draft.append(c)
        draft.undo()
        draft.append(outside)
        assertEquals(listOf(a), draft.points)
        assertNotNull(draft.message)
        assertTrue(draft.canRedo)
        draft.redo()
        assertTrue(draft.review())
        assertEquals(EditResult.Rejected, assertNotNull(draft.model).move("line/0", outside))
    }

    @Test fun bothSidesOfEditedPointAndNewEdgeAfterRemovalRespectWorldSeam() {
        val map = WebMercatorSpace()
        fun point(lon: Int) = GeoPoint(0.0,lon.toDouble())
        val model = GeometryEditor(EditGeometry.line(listOf(point(-170), point(0), point(170))), lineSpace = map)
        assertEquals(EditResult.Rejected, model.move("line/1",point(-11)))
        assertEquals(EditResult.Rejected, model.move("line/1",point(11)))
        assertEquals(EditResult.Rejected, model.insertBetween("line/0","line/1",point(11)))
        assertEquals(EditResult.Rejected, model.insertBetween("line/1","line/2",point(-11)))
        assertEquals(EditResult.Rejected, model.remove("line/1"))
        assertEquals(EditResult.Applied, model.move("line/1",point(10))) // exactly 180 degrees
        assertEquals(EditResult.Applied, model.remove("line/2"))
        model.undo()
        assertEquals(EditResult.Applied, model.remove("line/0"))
        assertNotNull(map.routeBounds(assertNotNull(model.beginSave()).geometry.main.points))
    }

    @Test fun onlyNewVertexIsProjectedDuringAnEditAndSaveChecksAllTenThousand() {
        var projections = 0
        val custom = object : MapSpace<PixelPoint> by space {
            override fun project(point: PixelPoint): UnitPoint {
                projections++
                require(point.x != 111.0)
                return space.project(point)
            }
        }
        val points = List(10_000) { PixelPoint(it / 100.0, 50.0) }
        val model = GeometryEditor(EditGeometry.line(points), lineSpace = custom)
        assertEquals(10_000, projections)
        projections = 0
        assertEquals(EditResult.Rejected, model.move("line/5000", PixelPoint(111.0, 5.0)))
        assertEquals(1, projections)
        assertEquals(EditResult.Applied, model.move("line/5000", a))
        assertEquals(2, projections)
        assertEquals(EditResult.Applied, model.insertBetween("line/0","line/1",Vertex("insert",b)))
        assertEquals(3, projections)
        assertEquals(EditResult.Applied, model.remove("insert"))
        assertEquals(3, projections)
        projections = 0
        assertNotNull(model.beginSave())
        assertEquals(10_000, projections)
    }
}
