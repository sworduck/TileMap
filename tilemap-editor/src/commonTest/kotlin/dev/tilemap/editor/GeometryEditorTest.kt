package dev.tilemap.editor

import dev.tilemap.GeoPoint
import dev.tilemap.PixelPoint
import kotlin.test.*
import dev.tilemap.editor.EditResult.*

class GeometryEditorTest {
    private val a = GeoPoint(55.0, 35.0)
    private val b = GeoPoint(54.0, 36.0)
    private val c = GeoPoint(55.0, 37.0)
    private val line = EditGeometry.line(listOf(a, b, c))

    @Test fun inputsAndOldSnapshotsAreIsolated() {
        val points = mutableListOf(a, b, c, a)
        val editor = GeometryEditor(EditGeometry.line(points))
        val before = editor.geometry
        points.clear()
        assertEquals(listOf(a, b, c, a), before.main.points)
        assertFalse(before.main.vertices is MutableList<*>)
        assertFalse(before.paths is MutableList<*>)
        assertEquals(Applied, editor.move(before.main.vertices[0].id, c))
        assertEquals(a, before.main.points.first())
        assertEquals(c, editor.geometry.main.points.first())
        assertEquals(4, editor.geometry.main.vertices.map { it.id }.distinct().size)
    }

    @Test fun rejectsInvalidImportsAndBadIds() {
        assertFailsWith<IllegalArgumentException> { EditGeometry.line(listOf(a)) }
        assertFailsWith<IllegalArgumentException> { EditGeometry.line(listOf(a, a)) }
        assertFailsWith<IllegalArgumentException> { EditGeometry.polygon(listOf(a, b, a)) }
        assertFailsWith<IllegalArgumentException> { EditGeometry.polygon(listOf(a,b,c), listOf(listOf(a,b))) }
        assertFailsWith<IllegalArgumentException> { Vertex(" ", a) }
        assertFailsWith<IllegalArgumentException> { GeometryEditor(line, historyLimit = -1) }
        val raw = listOf(Vertex("x", a), Vertex("y", b), Vertex("z", c))
        val outer = VertexPath("outer", raw)
        assertFailsWith<IllegalArgumentException> { EditGeometry.polygon(outer, listOf(VertexPath("h", raw))) }
        val other = VertexPath("outer", raw.map { it.copy(id = "h" + it.id) })
        assertFailsWith<IllegalArgumentException> { EditGeometry.polygon(outer, listOf(other)) }
        assertFailsWith<IllegalArgumentException> { EditGeometry.line(VertexPath("l", raw + raw.first())) }
        assertEquals(raw, EditGeometry.polygon(VertexPath("r", raw + raw.first())).main.vertices)
        assertFailsWith<IllegalArgumentException> {
            EditGeometry.polygon(VertexPath("r", raw + Vertex("different", a)))
        }
    }

    @Test fun pathSelectionRingClosureAndIndependentHoles() {
        fun square(x: Double, side: Double) = listOf(
            PixelPoint(x, x), PixelPoint(x+side, x), PixelPoint(x+side, x+side), PixelPoint(x, x+side),
            PixelPoint(x, x)
        )
        val base = EditGeometry.polygon(square(0.0, 100.0), listOf(square(10.0, 20.0), square(50.0, 20.0)))
        val editor = GeometryEditor(base)
        val ring = base.holes.last()
        assertEquals(4, ring.vertices.size)
        val first = ring.vertices.first().id
        val last = ring.vertices.last().id
        val edge = EditSelection.Edge(last, first)
        assertEquals(Applied, editor.select(EditSelection.Path(ring.id)))
        assertEquals(UnknownTarget, editor.select(EditSelection.Path("missing")))
        assertEquals(UnknownTarget, editor.select(EditSelection.Edge(last, base.main.vertices.first().id)))
        assertEquals(Applied, editor.select(edge))
        assertEquals(Applied, editor.insertBetween(last, first, PixelPoint(50.0, 60.0)))
        assertSame(base.main, editor.geometry.main)
        assertSame(base.holes.first(), editor.geometry.holes.first())
        val inserted = editor.geometry.holes.last().vertices.last()
        assertEquals(EditSelection.Vertex(inserted.id), editor.selection)
        assertEquals(UnknownTarget, editor.insertBetween(last, first, PixelPoint(50.0, 65.0)))
        assertEquals(Applied, editor.undo())
        assertEquals(edge, editor.selection)
        assertEquals(Applied, editor.redo())
        assertEquals(inserted, editor.geometry.holes.last().vertices.last())
        assertEquals(Applied, editor.removeSelected())
        assertNull(editor.selection)
        assertFalse(editor.isDirty)
        assertTrue(editor.canUndo)
        assertEquals(Applied, editor.remove(first))
        assertEquals(TooFewVertices, editor.remove(last))
        assertEquals(Applied, editor.discard())
        assertSame(base, editor.geometry)
        assertFalse(editor.canUndo)
    }

    @Test fun repeatedLinePointsAndEndpointRules() {
        val editor = GeometryEditor(EditGeometry.line(listOf(a, b, a)))
        val (first, middle, last) = editor.geometry.main.vertices
        assertEquals(UnknownTarget, editor.insertBetween(last.id, first.id, c))
        assertEquals(UnknownTarget, editor.select(EditSelection.Edge(middle.id, first.id)))
        assertEquals(Applied, editor.select(EditSelection.Vertex(middle.id)))
        assertFalse(editor.canRemove)
        assertEquals(DuplicatePoint, editor.removeSelected())
        assertEquals(Applied, editor.remove(first.id))
        assertEquals(TooFewVertices, editor.remove(last.id))
        assertEquals(UnknownTarget, editor.move(first.id, c))
        assertEquals(Applied, editor.undo())
        assertEquals(EditSelection.Vertex(middle.id), editor.selection)
        assertEquals(DuplicatePoint, editor.move(first.id, b))
        assertEquals(NoChange, editor.move(last.id, a))
        assertEquals(Applied, editor.redo())
        assertEquals(listOf(b, a), editor.geometry.main.points)
    }

    @Test fun historyLimitAndDiscardHaveSeparateLifetimes() {
        for (limit in listOf(0, 1, 3)) {
            val editor = GeometryEditor(line, historyLimit = limit)
            val id = line.main.vertices.first().id
            repeat(7) { i -> assertEquals(Applied, editor.move(id, a.copy(latitude = 40.0 + i))) }
            assertEquals(limit, editor.undoCount)
            repeat(limit) { assertEquals(Applied, editor.undo()) }
            assertEquals(NoChange, editor.undo())
            assertTrue(editor.isDirty)
            assertEquals(limit, editor.redoCount)
            editor.discard()
            assertSame(line, editor.geometry)
            assertFalse(editor.isDirty)
            assertFalse(editor.canRedo)
            assertNull(editor.beginSave())
        }
    }

    @Test fun dirtyDependsOnDataAndNotSelectionOrHistorySize() {
        val editor = GeometryEditor(line)
        val id = line.main.vertices.first().id
        editor.select(EditSelection.Vertex(id))
        assertFalse(editor.isDirty)
        editor.move(id, c)
        assertTrue(editor.canSave)
        editor.move(id, a)
        assertFalse(editor.isDirty)
        assertEquals(2, editor.undoCount)
        editor.undo()
        assertTrue(editor.isDirty)
        editor.undo()
        assertFalse(editor.canSave)
    }

    @Test fun rejectedAndNoOpEditsKeepRedoButNewEditsBranch() {
        val editor = GeometryEditor(line) { if (it.main.points.first().latitude < 53) "outside" else null }
        val (first, second) = line.main.vertices
        editor.insertBetween(first.id, second.id, a.copy(latitude = 57.0))
        val oldId = editor.geometry.main.vertices[1].id
        editor.undo()
        assertEquals(Rejected, editor.move(first.id, a.copy(latitude = 51.0)))
        assertEquals("outside", editor.errorMessage)
        assertEquals(NoChange, editor.move(first.id, a))
        assertEquals(DuplicateId, editor.insertBetween(first.id, second.id, Vertex(oldId, c)))
        assertTrue(editor.canRedo)
        assertEquals(Applied, editor.insertBetween(first.id, second.id, c))
        assertNull(editor.errorMessage)
        assertNotEquals(oldId, editor.geometry.main.vertices[1].id)
        assertEquals(NoChange, editor.redo())
    }

    @Test fun aStaleGestureCannotChangeAnotherDraftEvenAtTheSameRevision() {
        val editor = GeometryEditor(line)
        val id = line.main.vertices.first().id
        val version = editor.version
        assertEquals(Applied, editor.move(id, c, version))
        assertEquals(Stale, editor.move(id, a, version))
        editor.undo()
        assertEquals(Stale, editor.remove(id, version))
        val other = GeometryEditor(line)
        assertEquals(Stale, other.move(id, c, version))
        assertEquals(0, other.undoCount)
        val beforeDiscard = editor.version
        editor.discard()
        assertEquals(Stale, editor.remove(id, beforeDiscard))
    }

    @Test fun asynchronousChecksBlockEditingAndRejectLateCompletions() {
        val editor = GeometryEditor(line, deferValidation = true)
        val id = line.main.vertices.first().id
        assertEquals(Checking, editor.move(id, c))
        val abandoned = assertNotNull(editor.pendingCheck)
        assertEquals(c, abandoned.candidate.main.points.first())
        assertSame(line, editor.geometry)
        assertEquals(Busy, editor.remove(id))
        assertEquals(Busy, editor.undo())
        assertEquals(Busy, editor.select(null))
        assertEquals(Applied, editor.cancelCheck())
        assertEquals(Checking, editor.move(id, c))
        val active = assertNotNull(editor.pendingCheck)
        assertEquals(Stale, editor.resolve(abandoned))
        assertSame(active, editor.pendingCheck)
        assertEquals(Applied, editor.resolve(active))
        assertEquals(Stale, editor.resolve(active))
        assertEquals(1, editor.undoCount)
        editor.undo()
        editor.move(id, c)
        assertEquals(Rejected, editor.resolve(assertNotNull(editor.pendingCheck), "denied"))
        assertEquals("denied", editor.errorMessage)
        assertTrue(editor.canRedo)
        editor.move(id, c)
        val pending = assertNotNull(editor.pendingCheck)
        assertEquals(Applied, editor.discard())
        assertEquals(Stale, editor.resolve(pending))
        assertSame(line, editor.geometry)
        assertNull(editor.errorMessage)
    }

    @Test fun savingFreezesOneSnapshotAndFailedWriteCanBeRetried() {
        val editor = GeometryEditor(line, baseRevision = 7)
        val id = line.main.vertices.first().id
        editor.move(id, c)
        val save = assertNotNull(editor.beginSave())
        assertEquals(7L, save.baseRevision)
        assertSame(editor.geometry, save.geometry)
        assertNull(editor.beginSave())
        assertEquals(Busy, editor.undo())
        assertEquals(Busy, editor.discard())
        assertEquals(Busy, editor.move(id, a))
        assertEquals(Rejected, editor.saveFailed(save, "offline"))
        assertEquals("offline", editor.errorMessage)
        assertTrue(editor.canUndo)
        val retry = assertNotNull(editor.beginSave())
        assertEquals(Stale, editor.saved(save, 8))
        assertEquals(Stale, editor.saveConflict(save, 10))
        assertSame(retry, editor.pendingSave)
        assertEquals(Applied, editor.saved(retry, 9))
        assertEquals(9L, editor.baseRevision)
        assertFalse(editor.canUndo)
        assertFalse(editor.isDirty)
        editor.move(id, a)
        editor.discard()
        assertSame(retry.geometry, editor.geometry)
        assertEquals(c, editor.geometry.main.points.first())
    }

    @Test fun sourceConflictKeepsDraftAndInvalidatesCallbacks() {
        val editor = GeometryEditor(line, baseRevision = 1, deferValidation = true)
        val id = line.main.vertices.first().id
        editor.move(id, c)
        val check = assertNotNull(editor.pendingCheck)
        assertEquals(NoChange, editor.sourceChanged(1))
        assertEquals(Conflict, editor.sourceChanged(2))
        assertEquals(Stale, editor.resolve(check))
        assertEquals(Conflict, editor.move(id, c))
        val another = GeometryEditor(line)
        another.move(id, c)
        val request = assertNotNull(another.beginSave())
        assertEquals(Conflict, another.saveConflict(request, 3))
        assertSame(request.geometry, another.geometry)
        assertTrue(another.isDirty)
        assertNull(another.pendingSave)
        assertEquals(Stale, another.saved(request, 4))
        assertEquals(Stale, another.saveFailed(request, "late"))
        assertNull(another.beginSave())
        assertEquals(Applied, another.discard())
        assertFalse(another.canEdit)
        assertEquals(3L, another.conflictingRevision)
        assertSame(line, another.geometry)
    }
}
