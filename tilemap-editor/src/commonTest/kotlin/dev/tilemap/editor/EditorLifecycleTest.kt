package dev.tilemap.editor

import dev.tilemap.*
import kotlin.test.*

class EditorLifecycleTest {
    private val space = PixelSpace("plan",2048,2048,4)
    private fun p(x: Int, y: Int) = PixelPoint(x.toDouble(),y.toDouble())
    private val route = EditGeometry.line(listOf(p(1,1),p(2,2),p(3,3)))
    private val id = route.main.vertices[0].id
    private fun newEditor() = GeometryEditor(route, baseRevision = 5)

    @Test fun checkpointKeepsBothStacksAndIdsAndInvalidatesOldCallbacks() {
        val editor = newEditor()
        val token = editor.version
        editor.select(EditSelection.Vertex(id))
        editor.move(id,p(9,7))
        editor.insertBetween(id,"line/1",p(5,4))
        val inserted = editor.geometry.main.vertices[1].id
        editor.undo()
        val saving = assertNotNull(editor.beginSave())
        val snapshot = editor.checkpoint("track", space.id)
        editor.saveFailed(saving,"error")
        editor.discard()
        val restored = snapshot.restore("track",space,5)
        assertEquals(1,restored.undoCount)
        assertEquals(1,restored.redoCount)
        assertNull(restored.pendingSave)
        assertEquals(EditSelection.Vertex(id),restored.selection)
        assertEquals(EditResult.Stale,restored.saved(saving,6))
        assertEquals(EditResult.Stale,restored.move(id,p(9,7),token))
        assertNotEquals(inserted,restored.newVertexId())
        restored.redo()
        assertEquals(inserted,restored.geometry.main.vertices[1].id)
        restored.undo()
        restored.undo()
        assertFalse(restored.isDirty)
        assertEquals(route.main.vertices,restored.geometry.main.vertices)
    }

    @Test fun recoveredHoleAndHistoryKeepTypedMetadataAndDirection() {
        fun ring(name: String, a: Int, b: Int) = VertexPath(name,
            listOf(p(a,a),p(a,b),p(b,b),p(b,a)).mapIndexed { i, point -> Vertex("$name$i",point,i) })
        val original = EditGeometry.polygon(ring("outer",10,200),listOf(ring("hole",90,110)))
        val model = GeometryEditor(original,polygonSpace = space)
        model.select(EditSelection.Vertex("hole3"))
        model.insertBetween("hole3","hole0",Vertex("custom",p(100,90),101))
        val revived = model.checkpoint("parcel",space.id).restore("parcel",space,0)
        assertEquals(EditSelection.Vertex("custom"),revived.selection)
        assertEquals(101,revived.geometry.holes.first().vertices.last().attributes)
        revived.undo()
        assertEquals(EditSelection.Vertex("hole3"),revived.selection)
        assertEquals(original.holes.first().vertices,revived.geometry.holes.first().vertices)
    }

    @Test fun readOnlyInvalidatesGesturesAndBlocksDirectCommands() {
        val editor = newEditor()
        val token = editor.version
        assertEquals(EditResult.Applied,editor.setReadOnly(true))
        assertEquals(EditResult.Busy,editor.move(id,p(5,3)))
        assertEquals(EditResult.Busy,editor.remove(id))
        assertEquals(EditResult.Busy,editor.select(EditSelection.Vertex(id)))
        assertEquals(EditResult.Busy,editor.discard())
        val restored = editor.checkpoint("track",space.id).restore("track",space,5)
        assertTrue(restored.isReadOnly)
        editor.setReadOnly(false)
        assertEquals(EditResult.Stale,editor.move(id,p(5,3),token))
        editor.move(id,p(5,3))
        assertEquals(EditResult.Busy,editor.setReadOnly(true))
        assertTrue(editor.isDirty)
    }

    @Test fun wrongObjectProjectionOrCorruptHistoryNeverOpensForEditing() {
        val snapshot = newEditor().checkpoint("track",space.id)
        assertFailsWith<IllegalArgumentException> { snapshot.restore("other",space,5) }
        assertFailsWith<IllegalArgumentException> { snapshot.restore("track",PixelSpace("other",2048,2048,4),5) }
        val broken = EditorCheckpoint("track",space.id,5,route,selection = EditSelection.Vertex("none"))
        assertFailsWith<IllegalArgumentException> { broken.restore("track",space,5) }
        val badPoint = EditorCheckpoint("track",space.id,5,route,
            undo = listOf(VertexChange(0,0,Vertex(id,p(3000,1)),route.main.vertices.first(),null)))
        assertFailsWith<IllegalArgumentException> { badPoint.restore("track",space,5) }
    }

    @Test fun noUnapprovedCandidateAndNoAutomaticOverwriteAfterExternalUpdate() {
        val model = GeometryEditor(route,baseRevision = 5,deferValidation = true)
        model.move(id,p(11,12))
        model.resolve(assertNotNull(model.pendingCheck))
        model.move(id,p(7,9))
        val pending = assertNotNull(model.pendingCheck)
        val revived = model.checkpoint("track",space.id).restore("track",space,7)
        assertEquals(p(11,12),revived.geometry.main.points.first())
        assertEquals(EditResult.Stale,revived.resolve(pending))
        assertEquals(7L,revived.conflictingRevision)
        assertTrue(revived.isDirty)
        assertFalse(revived.canEdit)
        assertNull(revived.beginSave())
    }

    @Test fun saveRevalidatesRulesAndCommittedSnapshotReopensClean() {
        var denied = false
        val editor = GeometryEditor(route) { if (denied) "outside" else null }
        editor.move(id,p(4,5))
        denied = true
        assertNull(editor.beginSave())
        assertEquals("outside",editor.errorMessage)
        assertTrue(editor.canUndo)
        denied = false
        assertNotNull(editor.beginSave())
        val reopened = editor.checkpoint("track",space.id).committed(1).restore("track",space,1)
        assertEquals(p(4,5),reopened.geometry.main.points.first())
        assertTrue(reopened.isReadOnly)
        assertFalse(reopened.isDirty)
        assertEquals(0,reopened.undoCount)
    }
}
