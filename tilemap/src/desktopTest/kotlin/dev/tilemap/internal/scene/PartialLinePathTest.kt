package dev.tilemap.internal.scene

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.*
import dev.tilemap.*
import dev.tilemap.spi.LineBatchRenderer
import dev.tilemap.spi.LineStroke
import kotlin.math.*
import kotlin.test.*

class PartialLinePathTest {
    private val grid = TileGrid(256, 256, 256, 0..0)
    private val renderer = sharedLineRenderer()
    private val direct = SharedLineRendererFactory(LineCanvasCachePolicy(maxPaths = 0))()
    private var previous: ProjectionCache? = null
    private val space = PixelSpace("plan", 256, 256, 1)

    private fun scene(points: List<PixelPoint>, gap: IntRange? = null): List<LineStroke> {
        val next = ProjectionCache()
        val layers = SceneLayers()
        val color = Color.Red.copy(alpha = .45f)
        buildScene(space, TileMapStyle(), previous, next, layers) {
            useLineCanvas()
            if (gap == null) polyline("track", points, color, 5.dp)
            else polylineWithGap("track", points, gap, color, 5.dp)
        }
        previous = next
        return checkNotNull(layers.batch).strokes
    }

    private fun render(target: LineBatchRenderer, lines: List<LineStroke>, grid: TileGrid, dx: Double): IntArray {
        val image = ImageBitmap(256, 256)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(256f, 256f)) {
            with(target) { draw(lines, grid, 1.0, (grid.widthPx - 256) / 2.0 + dx, (grid.heightPx - 256) / 2.0) }
        }
        return IntArray(256 * 256).also { image.readPixels(it) }
    }

    private fun compare(points: List<PixelPoint>, gap: IntRange? = null, plane: TileGrid = grid, dx: Double = 0.0) {
        val lines = scene(points, gap)
        val actual = render(renderer, lines, plane, dx)
        val expected = render(direct, lines, plane, dx)
        assertContentEquals(expected, actual)
    }

    // Constructing a renderer allocates native Paint, unavailable in Android JVM stubs.
    @Test fun sharedFactoryCreatesIndependentCachesForEachMap() {
        assertNotSame(renderer, sharedLineRenderer())
    }

    @Test fun translucentBacktrackingTrackMatchesFullRebuildDuringAndAfterEdits() {
        var points = List(1025) { i ->
            PixelPoint(20.0 + min(i, 1024 - i) * .4, 124.0 + sin(i / 22.0) * 60)
        }
        compare(points)
        for (index in listOf(0, 1, 256, 512, 1023, 1024)) {
            val gap = maxOf(0, index - 1)..minOf(index, points.lastIndex - 1)
            compare(points, gap)
            compare(points) // cancel
            compare(points, gap)
            points = points.toMutableList().apply { set(index, PixelPoint(100.25, 180.5)) }
            compare(points)
        }
        val inserted = points.toMutableList().apply { add(512, PixelPoint(144.0, 12.75)) }
        compare(points, 511..511)
        compare(inserted)
        compare(points)
        compare(points + points.first())
        compare(listOf(PixelPoint(32.5, 45.5)) + points.drop(1) + PixelPoint(32.5, 45.5))
    }

    @Test fun clippingRebaseAndSkippedVersionsCannotLeaveStaleLegs() {
        val large = TileGrid(1 shl 20, 1 shl 20, 256, 0..12)
        val source = List(1100) { i -> PixelPoint(128.0 + (i - 550) / 32.0, 128.0 + sin(i.toDouble()) * .02) }
        compare(source, plane = large)
        compare(source, 549..550, large)
        scene(source.toMutableList().apply { set(549, PixelPoint(200.0, 205.0)) })
        val edited = source.toMutableList().apply { set(550, PixelPoint(0.0, 128.0)) }
        compare(edited, plane = large)
        compare(source, plane = large)
        compare(source, 520..520, large, -30_000.0)
        compare(edited, plane = large, dx = -30_000.0)
        compare(edited, plane = large)
        compare(source)
    }

    @Test fun aSingleEditRecomputesTwoEdgesAtTenThousandVertices() {
        val points = List(10_000) { UnitPoint(it / 10_000.0, .5) }
        val old = ProjectedRoute(points)
        val plane = Plane.create(grid, 128.0, 128.0, 1.0, 512.0)
        val cache = LocalLineEdges()
        cache.update(old, plane)
        val visits = mutableListOf<Int>()
        val next = ProjectedRoute(object : AbstractList<UnitPoint>() {
            override val size = points.size
            override fun get(index: Int): UnitPoint {
                visits += index
                return if (index == 5000) UnitPoint(.5, .9) else points[index]
            }
        }, RouteChange(old.version, 5000, 4999, false))
        assertEquals(4999, cache.update(next, plane))
        assertEquals(listOf(4999, 5000, 5001), visits)
    }
}
