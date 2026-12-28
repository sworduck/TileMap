package dev.tilemap.editor

import dev.tilemap.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.*

class ProjectedPolygonTest {
    private val plan = PixelSpace("grid",2048,2048,4)
    private fun p(x: Int,y: Int) = PixelPoint(x.toDouble(),y.toDouble())
    private fun box(x: Int,y: Int,w: Int) = listOf(p(x,y),p(x+w,y),p(x+w,y+w),p(x,y+w))
    private val shape = EditGeometry.polygon(box(20,20,1800),listOf(box(360,350,160),box(1200,960,210)))

    private fun <P : Any> compare(
        space: MapSpace<P>, cache: ProjectedPolygon<P, Unit>,
        r: Int, index: Int, point: P?, insert: Boolean = false
    ) {
        val edit = RingEdit(r,index,point==null)
        val rings = cache.geometry.paths.map { it.points.toMutableList() }
        when {
            point==null -> rings[r].removeAt(index)
            insert -> rings[r].add(index,point)
            else -> rings[r][index] = point
        }
        val actual = cache.inspect(edit,point,insert)
        val reference = inspectRings(space,rings,edit)
        assertEquals(reference,actual,"ring=$r index=$index point=$point insert=$insert")
        // A full sweep can report a different first pair of intersecting edges.
        assertEquals(inspectRings(space,rings)==null,actual==null)
    }

    @Test fun exactDiagnosticsAcrossShellHolesClosureAndNearCollinearEdges() {
        val random = Random(4202)
        repeat(40) { pass ->
            val n = 8 + random.nextInt(36)
            val outer = List(n) {
                val t = 2.0 * PI * it / n
                val radius = if (it%2 == 0) 970 else 760
                PixelPoint(1024+radius*cos(t),1024+radius*sin(t))
            }
            val holes = listOf(box(670,880,120),box(1100,940,60),box(1230,800,210))
            val geometry = EditGeometry.polygon(if (pass%2==0) outer else outer.reversed(),holes)
            assertNull(inspectRings(plan,geometry.paths.map { it.points }))
            val snapshot = ProjectedPolygon(plan,geometry)
            repeat(250) { i ->
                val r = random.nextInt(4)
                val ring = geometry.paths[r].points
                val j = when (i%5) {
                    0 -> 0
                    1 -> ring.lastIndex
                    else -> random.nextInt(ring.size)
                }
                val candidate = when (random.nextInt(8)) {
                    0 -> ring.random(random)
                    1 -> geometry.paths.random(random).points.random(random)
                    2 -> plan.midpoint(ring[j],ring[(j+1)%ring.size])
                    3 -> ring[j].copy(y=ring[j].y + 1e-12)
                    4 -> p(2049,910)
                    else -> p(random.nextInt(2049),random.nextInt(2049))
                }
                when (random.nextInt(3)) {
                    0 -> compare(plan,snapshot,r,j,candidate)
                    1 -> compare(plan,snapshot,r,j+1,candidate,true)
                    else -> compare(plan,snapshot,r,j,null)
                }
            }
        }
    }

    @Test fun meridianClippingDuplicatesAndRemovalPreserveIssuePrecedence() {
        val world = WebMercatorSpace()
        val valid = listOf(GeoPoint(0.0,-160.0),GeoPoint(10.0,0.0),GeoPoint(0.0,160.0),GeoPoint(-30.0,0.0))
        val geometry = EditGeometry.polygon(valid)
        assertNull(validatePolygon(world,valid))
        val snapshot = ProjectedPolygon(world,geometry)
        for (i in valid.indices) {
            compare(world,snapshot,0,i,null)
            for (lon in listOf(-180.0,-160.0,-20.0,0.0,20.0,160.0,180.0)) {
                for (lat in listOf(-90.0,-30.0,0.0,10.0,86.0,90.0)) {
                    compare(world,snapshot,0,i,GeoPoint(lat,lon))
                    compare(world,snapshot,0,i+1,GeoPoint(lat,lon),true)
                }
            }
        }
        val cap = ProjectedPolygon(world,EditGeometry.polygon(listOf(
            GeoPoint(86.0,0.0),GeoPoint(60.0,40.0),GeoPoint(60.0,-40.0))))
        compare(world,cap,0,1,GeoPoint(90.0,0.0))
        compare(world,cap,0,2,null)
    }

    @Test fun customSpaceHandlesSignedZerosAndRejectedCoordinates() {
        val custom = object : MapSpace<PixelPoint> by plan {
            override fun project(point: PixelPoint): UnitPoint {
                require(point.x != 100.0)
                return if (point.x==1.0) UnitPoint(-0.0,0.0) else plan.project(point)
            }
        }
        val snapshot = ProjectedPolygon(custom, EditGeometry.polygon(box(0,0,256)))
        for (i in 0..3) {
            compare(custom,snapshot,0,i,p(1,0))
            compare(custom,snapshot,0,i+1,p(1,0),true)
            compare(custom,snapshot,0,i,p(100,10))
        }
    }

    @Test fun onlyExactReleaseReusesValidationAndApplicationCanStillReject() {
        var projected = 0
        var callbacks = 0
        val space = object : MapSpace<PixelPoint> by plan {
            override fun project(point: PixelPoint) = plan.project(point).also { projected++ }
        }
        val editor = GeometryEditor(shape,polygonSpace=space) { callbacks++; "Denied" }
        val point = p(540,350)
        assertNull(editor.inspectEdit(RingEdit(1,1),point,false))
        val atMove = projected
        assertEquals(EditResult.Rejected, editor.move("hole/0/1",point))
        assertEquals(atMove,projected)
        assertEquals(1,callbacks)
        assertEquals(EditResult.DuplicatePoint, editor.move("hole/0/1",p(360,350)))
        assertEquals(atMove+1,projected)
        assertEquals(1,callbacks)
        assertSame(shape,editor.geometry)
        assertEquals(0,editor.undoCount)

        val cache = ProjectedPolygon(space,shape)
        assertNull(cache.inspect(RingEdit(1,1),point,false))
        val count = projected
        cache.inspect(RingEdit(1,1),point,true)
        cache.inspect(RingEdit(1,2),point,true)
        cache.inspect(RingEdit(2,2),point,true)
        assertEquals(count+3,projected)
    }

    @Test fun openingFeedsProjectionCacheAndUnchangedPreviewUsesOneProjection() {
        var calls = 0
        val counter = object : MapSpace<PixelPoint> by plan {
            override fun project(point: PixelPoint) = plan.project(point).also { calls++ }
        }
        val editor = GeometryEditor(shape,polygonSpace=counter)
        val total = shape.paths.sumOf { it.vertices.size }
        assertEquals(total,calls)
        val edit = RingEdit(1,1)
        repeat(50) { assertNull(editor.inspectEdit(edit,p(530+it,355),false)) }
        assertEquals(total+50,calls)
        assertEquals(EditResult.DuplicatePoint,editor.move("hole/0/1",p(360,350)))
        assertEquals(total+51,calls)
        assertSame(shape,editor.geometry)
        assertEquals(EditResult.Applied,editor.move("hole/0/1",p(640,355)))
        assertEquals(total+52,calls)
        assertNotNull(editor.beginSave())
        assertEquals(total*2+52,calls)
    }

    @Test fun pendingRejectedAndRestoredChangesCannotPoisonTheNextGesture() {
        val editor = GeometryEditor(shape,polygonSpace=plan,deferValidation=true)
        val next = p(540,350)
        val old = p(520,350)
        val target = "hole/0/1"
        fun duplicate(editor: GeometryEditor<PixelPoint,Unit>, point: PixelPoint) =
            editor.inspectEdit(RingEdit(1,0),point,false)?.kind == PolygonIssue.Kind.Duplicate
        fun state(moved: Boolean) {
            assertEquals(moved,duplicate(editor,next))
            assertEquals(!moved,duplicate(editor,old))
        }
        state(false)
        assertEquals(EditResult.Checking,editor.move(target,next))
        editor.resolve(assertNotNull(editor.pendingCheck),"blocked")
        state(false)
        assertEquals(EditResult.Checking,editor.move(target,next))
        editor.cancelCheck()
        state(false)
        assertEquals(EditResult.Checking,editor.move(target,next))
        editor.resolve(assertNotNull(editor.pendingCheck))
        state(true)
        editor.undo()
        state(false)
        editor.redo()
        state(true)
        val restored = editor.checkpoint("polygon",plan.id).restore("polygon",plan,0)
        assertTrue(duplicate(restored,next))
        editor.discard()
        state(false)
        assertTrue(duplicate(restored,next))
        assertEquals(EditResult.Applied,restored.insertBetween("hole/0/3","hole/0/0",p(340,410)))
        assertTrue(duplicate(restored,p(340,410)))
        assertEquals(EditResult.Applied,restored.remove("hole/0/1"))
        assertFalse(duplicate(restored,next))
    }
}
