package dev.tilemap.editor

import dev.tilemap.*
import dev.tilemap.editor.PolygonIssue.Kind
import kotlin.random.Random
import kotlin.test.*

class PolygonValidationTest {
    private val plan = PixelSpace("plan", 256, 256, 1)
    private fun pt(x: Int, y: Int) = PixelPoint(x.toDouble(), y.toDouble())
    private fun box(x: Int, y: Int, w: Int) = listOf(pt(x,y), pt(x+w,y), pt(x+w,y+w), pt(x,y+w))
    private val outer = box(40,40,160)
    private val first = box(60,60,36)
    private val second = box(144,144,32)
    private val holes = listOf(first, second)
    private val shape = EditGeometry.polygon(outer, holes)

    @Test fun preflightAcceptsClosureWindingPlanBoundaryAndSmallNonzeroArea() {
        assertNull(validatePolygon(plan, box(0,0,256), listOf(first.reversed(), second + second.first())))
        assertNull(validatePolygon(plan, outer.reversed() + outer.last(), holes))
        val a = PixelPoint(250.0, 250.0)
        assertNull(validatePolygon(plan, listOf(a, a.copy(x = 250.00000001), a.copy(y = 250.00000001))))
        assertEquals(Kind.OutOfBounds, validatePolygon(plan, outer + pt(257,30))?.kind)
    }

    @Test fun nonSquareProjectionDoesNotTurnCollinearPointsIntoATriangle() {
        val map = PixelSpace("non-square", 1500, 1000, 4)
        val diagonal = listOf(pt(200,200), pt(201,201), pt(202,202))
        assertEquals(Kind.Degenerate, validatePolygon(map, diagonal)?.kind)
        assertNull(validatePolygon(map, diagonal.dropLast(1) + PixelPoint(202.0,202.00000001)))
        val square = box(200,200,4)
        assertEquals(Kind.Backtrack, validatePolygon(map, listOf(square[0],pt(202,202),pt(201,201),
            square[1],square[2],square[3]))?.kind)
    }

    @Test fun singleEditCanSurroundAnEntireSecondHoleWithoutEdgeContact() {
        val large = listOf(pt(50,50),pt(170,50),pt(170,65),pt(50,65))
        val small = box(70,90,8)
        for (rings in listOf(listOf(large, small),listOf(small, large))) {
            val editor = GeometryEditor(EditGeometry.polygon(outer, rings), polygonSpace = plan)
            val moving = editor.geometry.holes.first { it.points == large }
            assertEquals(EditResult.Rejected, editor.move(moving.vertices.last().id,pt(50,165)))
            assertEquals(Kind.Nested,editor.polygonIssue?.kind)
            assertEquals(0,editor.undoCount)
        }
    }

    @Test fun selfCrossingsTangenciesOverlapsAndCollapsedRings() {
        fun kind(vararg points: PixelPoint) = validatePolygon(plan, points.toList())?.kind
        val (a,b,c,d) = outer
        assertEquals(Kind.TooShort, kind(a,b))
        assertEquals(Kind.Duplicate, kind(a,b,a,d))
        assertEquals(Kind.Degenerate, kind(a,pt(120,120),c))
        assertEquals(Kind.Backtrack, kind(a,b,pt(120,40),c,d))
        assertEquals(Kind.SelfContact, kind(a,c,b,d))
        assertEquals(Kind.SelfContact, kind(a,b,c,pt(120,40),d))
        assertNull(kind(a,pt(120,40),b,c,d))
    }

    @Test fun contactsEscapesAndContainmentInEitherDirection() {
        fun kind(vararg rings: List<PixelPoint>) = validatePolygon(plan, outer, rings.toList())?.kind
        assertEquals(Kind.Outside, kind(box(0,0,20)))
        assertEquals(Kind.RingContact, kind(box(40,50,10)))
        assertEquals(Kind.RingContact, kind(first, box(96,96,12)))
        assertEquals(Kind.RingContact, kind(first, box(80,55,32)))
        val tiny = box(65,65,8)
        assertEquals(Kind.Nested, kind(first,tiny))
        assertEquals(Kind.Nested, kind(tiny,first))
        assertNull(kind(first,box(97,97,8)))
        assertFailsWith<IllegalArgumentException> {
            GeometryEditor(EditGeometry.polygon(outer, listOf(tiny,first)), polygonSpace = plan)
        }
    }

    @Test fun closingEdgeAndClippedCoordinatesAreCheckedInDrawingProjection() {
        val world = WebMercatorSpace()
        val wrap = listOf(GeoPoint(12.0,-170.0), GeoPoint(30.0,0.0), GeoPoint(20.0,170.0))
        assertEquals(PolygonIssue(Kind.Antimeridian,0,2), validatePolygon(world, wrap))
        val pole = listOf(GeoPoint(86.0,0.0), GeoPoint(90.0,0.0), GeoPoint(50.0,10.0))
        assertEquals(Kind.Duplicate, validatePolygon(world, pole)?.kind)
        val valid = listOf(GeoPoint(10.0,0.0),GeoPoint(30.0,180.0),GeoPoint(10.0,180.0))
        assertNull(validatePolygon(world, valid))
        val model = GeometryEditor(EditGeometry.polygon(valid), polygonSpace = world)
        assertEquals(EditResult.Rejected, model.move("outer/0", GeoPoint(10.0,-1.0)))
        assertFalse(model.canSave)
    }

    @Test fun topologyPrecedesCustomValidationAndProtectsBothHistoryStacks() {
        var checked = 0
        val editor = GeometryEditor(shape, polygonSpace = plan, deferValidation = true) { checked++; null }
        val id = "hole/0/3"
        editor.select(EditSelection.Vertex(id))
        assertEquals(EditResult.Checking, editor.move(id, pt(54,96)))
        editor.resolve(assertNotNull(editor.pendingCheck))
        editor.undo()
        val version = editor.version
        val snapshot = editor.geometry
        assertEquals(EditResult.DuplicatePoint, editor.move(id, first.first()))
        assertEquals(Kind.Duplicate, editor.polygonIssue?.kind)
        assertEquals(EditResult.Rejected, editor.move(id, pt(40,96)))
        assertEquals(Kind.RingContact, editor.polygonIssue?.kind)
        assertEquals(EditResult.Rejected, editor.insertBetween(id, "hole/0/0", pt(10,75)))
        assertEquals(EditResult.Rejected, editor.remove("outer/0"))
        assertEquals(Kind.Outside, editor.polygonIssue?.kind)
        assertSame(snapshot, editor.geometry)
        assertSame(version, editor.version)
        assertEquals(1, checked)
        assertNull(editor.pendingCheck)
        assertFalse(editor.canSave)
        assertEquals(EditResult.Applied, editor.redo())
        assertNull(editor.polygonIssue)
        assertEquals(pt(54,96), editor.beginSave()?.geometry?.holes?.first()?.points?.last())
    }

    @Test fun removalKeepsRingAndForbidsDeletingTriangle() {
        val editor = GeometryEditor(shape, polygonSpace = plan)
        editor.select(EditSelection.Vertex("hole/1/0"))
        assertEquals(EditResult.Applied, editor.removeSelected())
        assertEquals(EditSelection.Path("hole/1"), editor.selection)
        editor.select(EditSelection.Vertex("hole/1/1"))
        assertFalse(editor.canRemove)
        assertEquals(EditResult.TooFewVertices, editor.removeSelected())
        assertEquals(Kind.TooShort, editor.polygonIssue?.kind)
        editor.undo()
        assertEquals(EditSelection.Vertex("hole/1/0"), editor.selection)
        editor.redo()
        assertEquals(EditSelection.Path("hole/1"), editor.selection)
        assertEquals(1, editor.undoCount)
    }

    @Test fun localEdgeChecksAgreeWithFullChecksForRandomSingleVertexEdits() {
        val random = Random(303)
        repeat(4000) {
            val rings = listOf(outer, first, second).map { it.toMutableList() }
            val r = random.nextInt(rings.size)
            val ring = rings[r]
            val i = random.nextInt(ring.size)
            val point = pt(random.nextInt(257), random.nextInt(257))
            val edit = when (random.nextInt(3)) {
                0 -> { ring[i] = point; RingEdit(r,i) }
                1 -> { ring.add(i+1,point); RingEdit(r,i+1) }
                else -> { ring.removeAt(i); RingEdit(r,i,true) }
            }
            assertEquals(inspectRings(plan, rings) == null, inspectRings(plan, rings, edit) == null)
        }
    }
}
