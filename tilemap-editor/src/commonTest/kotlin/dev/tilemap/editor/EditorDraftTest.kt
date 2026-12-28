package dev.tilemap.editor

import dev.tilemap.*
import kotlin.test.*

class EditorDraftTest {
    private val space = PixelSpace("plan", 256, 256, 1)
    private val a = PixelPoint(0.0, 0.0)
    private val b = PixelPoint(220.0, 0.0)
    private val c = PixelPoint(220.0, 220.0)
    private val d = PixelPoint(0.0, 220.0)
    private val hole = listOf(PixelPoint(10.0, 10.0), PixelPoint(45.0, 10.0), PixelPoint(20.0, 35.0))

    @Test fun newRouteBranchesAndReviewsWithoutLosingAnIntentionalReturn() {
        val draft = EditorDraft(space, false, emptyList(), emptyList())
        assertFalse(draft.review())
        draft.append(a)
        draft.append(a)
        assertNotNull(draft.message)
        assertFalse(draft.review())
        draft.append(b)
        draft.undo()
        assertTrue(draft.canRedo)
        draft.redo()
        draft.append(c)
        draft.undo()
        draft.append(a)
        assertFalse(draft.canRedo)
        assertTrue(draft.review())
        val editor = assertNotNull(draft.model)
        val snapshot = editor.geometry.main.points
        assertEquals(listOf(a, b, a), snapshot)
        assertFalse(editor.isDirty)
        assertFalse(draft.review())
        draft.append(c)
        assertEquals(EditResult.Applied, editor.move("line/1", d))
        assertEquals(b, snapshot[1])
        assertEquals(d, editor.geometry.main.points[1])
    }

    @Test fun invalidDrawnRingCanBeCorrectedBeforeEditing() {
        val draft = EditorDraft(space, true, emptyList(), emptyList())
        listOf(a, c, b, d).forEach(draft::append)
        assertFalse(draft.review())
        assertNotNull(draft.message)
        assertNull(draft.model)
        draft.undo()
        draft.append(a)
        assertNotNull(draft.message)
        assertTrue(draft.review())
        assertNull(draft.message)
        assertSame(space, draft.model?.polygonSpace)
        assertEquals(listOf(a, c, b), draft.model?.geometry?.main?.points)
    }

    @Test fun closesExactlyOnceAndCopiesInputsIncludingHoles() {
        val shell = mutableListOf(a, b, c, d, a)
        val holes = mutableListOf(hole + hole.first())
        val draft = EditorDraft(space, true, shell, holes)
        shell.clear()
        holes.clear()
        val geometry = assertNotNull(draft.model).geometry
        assertEquals(listOf(a,b,c,d), geometry.main.points)
        assertEquals(hole, geometry.holes.single().points)
    }

    @Test fun invalidImportsAreNeverSilentlyReplacedByANewObject() {
        val outside = PixelPoint(400.0, 350.0)
        for (draft in listOf(
            EditorDraft(space, false, listOf(a), emptyList()),
            EditorDraft(space, false, listOf(a, a), emptyList()),
            EditorDraft(space, false, listOf(a, outside), emptyList()),
            EditorDraft(space, true, emptyList(), listOf(hole)),
            EditorDraft(space, true, listOf(a, b, outside), emptyList()),
            EditorDraft(space, true, listOf(a, b, c, d), listOf(hole, hole))
        )) {
            assertTrue(draft.invalidInput)
            assertNotNull(draft.message)
            draft.append(a)
            assertFalse(draft.review())
            assertNull(draft.model)
        }
    }

    @Test fun feedbackBelongsToTheSelectionWithoutExtraEvents() {
        val draft = EditorDraft(space, false, listOf(a, b, c), emptyList())
        val model = assertNotNull(draft.model)
        model.select(EditSelection.Vertex("line/0"))
        draft.report(EditResult.Rejected)
        assertNotNull(draft.message)
        model.select(EditSelection.Vertex("line/1"))
        assertNull(draft.message)
        draft.report(EditResult.Rejected)
        assertNotNull(draft.message)
    }

    @Test fun rejectsCrossingDuringDrawingImportAndDeletion() {
        val mercator = WebMercatorSpace(0..3)
        val west = GeoPoint(2.0, -140.0)
        val middle = GeoPoint(3.0, 0.0)
        val east = GeoPoint(4.0, 150.0)
        assertTrue(EditorDraft(mercator, false, listOf(west, east), emptyList()).invalidInput)
        val draft = EditorDraft(mercator, false, emptyList(), emptyList())
        draft.append(west)
        draft.append(east)
        assertFalse(draft.review())
        draft.append(middle)
        draft.append(east)
        assertTrue(draft.review())
        val model = assertNotNull(draft.model)
        assertEquals(EditResult.Rejected, model.remove("line/1"))
        assertFalse(model.canUndo)
    }
}
