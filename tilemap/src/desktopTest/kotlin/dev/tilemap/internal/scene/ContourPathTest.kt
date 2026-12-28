package dev.tilemap.internal.scene

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.*
import dev.tilemap.*
import dev.tilemap.spi.LineBatchRenderer
import dev.tilemap.spi.LineStroke
import kotlin.math.*
import kotlin.test.*

class ContourPathTest {
    private val grid = TileGrid(4096, 4096, 256, 0..4)
    private val canvas = sharedLineRenderer()
    private val full = SharedLineRendererFactory(LineCanvasCachePolicy(maxPaths = 0))()

    private fun pt(x: Double, y: Double) = UnitPoint(.5 + x/4096, .5 + y/4096)
    private val wave = List(9997) { i ->
        val x = (i-4998) * .38
        pt(x, 36.0 * sin(x/45.0))
    }.let { it + listOf(pt(1900.0, 700.0), pt(-1900.0, 700.0), it.first()) }

    private fun stroke(route: ProjectedRoute, width: Float = 6f, gap: IntRange? = null) =
        listOf(LineStroke("ring", route, Color(0x865A29B1), width.dp, 1f, gap?.let(::LineGap)))

    private fun compare(
        lines: List<LineStroke>, pan: Double = 0.0, top: Double = 0.0, zoom: Double = 1.0,
        angle: Float = 0f, density: Float = 1f, width: Int = 256, height: Int = 152,
        plane: TileGrid = grid
    ): Int {
        fun render(renderer: LineBatchRenderer): IntArray {
            val bitmap = ImageBitmap(width, height)
            val size = Size(width.toFloat(), height.toFloat())
            CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, Canvas(bitmap), size) {
                if (renderer is SharedLineRenderer) renderer.axisAligned = angle == 0f
                rotate(angle) {
                    with(renderer) {
                        draw(lines, plane, zoom, (plane.widthPx*.5+pan)*zoom-width*.5,
                            (plane.heightPx*.5+top)*zoom-height*.5)
                    }
                }
            }
            return IntArray(width*height).also { bitmap.readPixels(it) }
        }
        val reference = render(full)
        val actual = render(canvas)
        val different = actual.indices.count { actual[it]!=reference[it] }
        assertEquals(0, different, "pan=$pan y=$top zoom=$zoom rotation=$angle width=$width")
        return actual.count { it != 0 }
    }

    @Test fun zoomPanRotateResizeAndDensityKeepPixelsAndRevealPreviouslyHiddenEdges() {
        val lines = stroke(ProjectedRoute(wave))
        assertTrue(compare(lines, zoom = .0625) > 0)
        assertTrue(compare(lines) > 0)
        for (x in listOf(5.5, 1012.25, -1404.0, 1895.0, 2024.0, 0.0)) {
            compare(lines, x, angle = 37f)
            compare(lines, x, angle = 90f, width = 105, height = 481, density = 2.25f)
        }
        assertTrue(compare(lines, top = 700.0) > 0)
        assertEquals(0, compare(lines, top = -550.0))
        assertTrue(compare(lines, zoom = .5) > 0)
        compare(lines, zoom = 2.0)
        compare(lines, zoom = .91, angle = 163f)
    }

    @Test fun crossingEdgesOutsideExcursionsAndChangingStrokeMargin() {
        val a = pt(-540.0, 0.0)
        val ring = ProjectedRoute(listOf(a, pt(540.0, 0.0), pt(500.0, 480.0), pt(-500.0, 480.0)) +
            List(1050) { pt(-500.0, 480.0-it*.4) } + a)
        val thin = stroke(ring, 1f)
        assertTrue(compare(thin) > 0)
        assertEquals(0, compare(thin, top = 240.0))
        assertTrue(compare(stroke(ring, 142f), top = 240.0, density = 2.5f) > 0)
        assertEquals(0, compare(thin, top = 240.0))
        assertTrue(compare(thin, top = 480.0) > 0)
    }

    @Test fun partialUpdatesClosureReorderingCancellationAndGaps() {
        val initial = ProjectedRoute(wave)
        val old = stroke(initial)
        compare(old)
        val moved = initial.moved(4998, pt(0.0, -52.0), RouteChange(initial.version, 4998, 5001, false))
        compare(stroke(moved))
        compare(stroke(moved, gap = 4997..4998))
        compare(stroke(moved))
        val closed = moved.moved(0, pt(-1880.0, 20.0), RouteChange(moved.version, 0, 9998, true))
        compare(stroke(closed), pan = -1820.0)
        val other = stroke(initial).single().copy(id = "background", color = Color.Red)
        val both = stroke(closed) + other
        compare(both, pan = -1820.0)
        compare(both.reversed(), pan = 1810.0)
        compare(old)
        compare(stroke(ProjectedRoute(wave.dropLast(1))))
        compare(old)
        compare(emptyList())
        compare(old)
    }

    @Test fun largePlaneKeepsBreaksDuringRebaseAndClipping() {
        val large = TileGrid(1 shl 20, 1 shl 20, 256, 0..12)
        val line = stroke(ProjectedRoute(wave))
        for (x in listOf(0.0, 31000.0, -23000.75, 0.0)) {
            compare(line, x, 36*256*sin(x/256/45), plane = large, angle = 21f)
        }
    }

    @Test fun fractionalPansAcrossImageAndMapGrids() {
        for (n in listOf(4096, 32768, 131072, 1048576)) {
            val plane = TileGrid(n, n, 256, 0..4)
            val k = n/4096.0
            val points = ProjectedRoute(wave)
            for (j in 0 until 13) {
                val x = (j-6)*54.71
                compare(stroke(points, if (j % 2 == 0) 1.5f else 6f), x*k, 36*k*sin(x/45),
                    plane = plane, angle = j*17f, zoom = 0.55+.043*j)
            }
        }
    }

    @Test fun boundaryEditCanBringPreviouslyInvisibleBlocksBackIntoTheViewport() {
        // Both segments adjacent to point 64 come from different hidden blocks.
        val points = List(4096) { i -> pt(-920.0 + i * .06, 124.0 * sin(i / 60.0)) }
        val ring = ProjectedRoute(points + points.first())
        assertEquals(0, compare(stroke(ring)))
        val moved = ring.moved(64, pt(40.0, 5.0), RouteChange(ring.version, 64, ring.size - 65, false))
        assertTrue(compare(stroke(moved)) > 0)
        val restored = moved.moved(64, ring[64], RouteChange(moved.version, 64, ring.size - 65, false))
        assertEquals(0, compare(stroke(restored)))

        val withExtra = restored.toMutableList().apply { add(128, pt(55.0, -8.0)) }
        val inserted = ProjectedRoute(withExtra, RouteChange(restored.version, 128, restored.size - 128, false))
        assertTrue(compare(stroke(inserted)) > 0)
        val deleted = ProjectedRoute(restored, RouteChange(inserted.version, 128, restored.size - 128, false))
        assertEquals(0, compare(stroke(deleted)))
    }

    @Test fun invisibleBlocksCollapseWithoutOpeningOrShorteningTheContour() {
        val local = Plane(grid, 2048.0, 2048.0, 1.0, 8192.0)
        val edges = LocalLineEdges()
        edges.update(ProjectedRoute(wave), local)
        fun commands(window: Rect): List<PathSegment.Type> {
            val path = Path()
            assertTrue(edges.appendContour(path, window))
            return path.iterator().asSequence().map { it.type }.toList()
        }
        val cropped = commands(Rect(-172f, -172f, 172f, 172f))
        assertEquals(1, cropped.count { it == PathSegment.Type.Move })
        assertTrue(cropped.count { it == PathSegment.Type.Line } in 900..1300)
        val full = commands(Rect(-2000f, -2000f, 2000f, 2000f))
        assertEquals(wave.lastIndex, full.count { it == PathSegment.Type.Line })
    }
}
