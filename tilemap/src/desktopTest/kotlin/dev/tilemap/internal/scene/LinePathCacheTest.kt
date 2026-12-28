package dev.tilemap.internal.scene

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.tilemap.LineCanvasCachePolicy
import dev.tilemap.TileGrid
import dev.tilemap.UnitPoint
import dev.tilemap.spi.LineStroke
import kotlin.test.*

class LinePathCacheTest {
    // Observe real projection work without adding instrumentation to the renderer.
    private class Points(val y: Double, override val size: Int = 2) : AbstractList<UnitPoint>() {
        private val data = List(size) { i -> UnitPoint(i.toDouble() / (size - 1), y) }
        var reads = 0
        override fun get(index: Int): UnitPoint {
            reads++
            return data[index]
        }
    }

    private fun line(id: String, points: Points, color: Color = Color.Red) =
        LineStroke(id, points, color, 4.dp, 0f)

    private class Surface(policy: LineCanvasCachePolicy = LineCanvasCachePolicy()) {
        val renderer = SharedLineRendererFactory(policy)()
        val viewport = TileGrid(128, 128, 256, 0..0)
        fun draw(
            lines: List<LineStroke>, grid: TileGrid = viewport, zoom: Double = 1.0, dx: Double = 0.0
        ): PixelMap {
            val image = ImageBitmap(128, 128)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(128f, 128f)) {
                with(renderer) {
                    draw(lines, grid, zoom, (grid.widthPx * .5 + dx) * zoom - 64, grid.heightPx * .5 * zoom - 64)
                }
            }
            return image.toPixelMap()
        }
    }

    @Test fun styleReorderAndReplacementReuseOnlyUnchangedGeometry() {
        val surface = Surface()
        val a = Points(.25)
        val b = Points(.5)
        val c = Points(.75)
        val first = line("first", a)
        val second = line("second", b)
        val initial = surface.draw(listOf(first, second))
        assertEquals(Color.Red, initial[64, 32])
        val reads = a.reads
        assertTrue(reads > 0)
        val styled = first.copy(color = Color.Blue, width = 12.dp, zIndex = 2f)
        val next = surface.draw(listOf(second, styled))
        assertEquals(Color.Blue, next[64, 37])
        assertEquals(reads, a.reads)
        assertEquals(reads, b.reads)
        val edited = surface.draw(listOf(line("second", c), styled))
        assertEquals(0f, edited[64, 64].alpha)
        assertEquals(Color.Red, edited[64, 96])
        assertEquals(reads, c.reads)
        assertEquals(reads, a.reads)
        surface.draw(listOf(styled))
        surface.draw(listOf(line("second", c), styled))
        assertEquals(2 * reads, c.reads, "removed entries must be forgotten")
        surface.draw(listOf(line("new-id", a)))
        assertEquals(2 * reads, a.reads)
    }

    @Test fun sparseCacheKeepsItsResidentsWithoutChangingPaintOrder() {
        val surface = Surface(LineCanvasCachePolicy(maxPaths = 2, maxVertices = 4))
        val a = Points(.25)
        val b = Points(.5)
        val c = Points(.5)
        val huge = Points(.75, 10)
        val first = line("a", a)
        val second = line("b", b)
        val inserted = line("c", c, Color.Blue)
        val long = line("long", huge, Color.Green)
        surface.draw(listOf(long, first, second))
        val small = a.reads
        val large = huge.reads
        assertTrue(small > 0 && large > 0)
        val before = surface.draw(listOf(inserted, first, long, second))
        assertEquals(Color.Red, before[64, 64])
        val after = surface.draw(listOf(second, long, inserted, first))
        assertEquals(Color.Blue, after[64, 64])
        assertEquals(Color.Green, after[64, 96])
        assertEquals(small, a.reads)
        assertEquals(small, b.reads)
        assertEquals(2 * small, c.reads)
        assertEquals(3 * large, huge.reads)
        surface.draw(listOf(inserted, first))
        surface.draw(listOf(first, inserted))
        assertEquals(3 * small, c.reads, "the free slot should be reclaimed")
    }

    @Test fun changingLengthOrRebasingInvalidatesOnlyWhatIsNecessary() {
        val surface = Surface(LineCanvasCachePolicy(maxVertices = 5))
        val a = Points(.5)
        val b = Points(.25, 3)
        val longer = Points(.75, 4)
        val first = line("a", a)
        surface.draw(listOf(first, line("b", b)))
        val reads = a.reads
        val over = listOf(line("b", longer), first)
        surface.draw(over)
        val perDraw = longer.reads
        surface.draw(over)
        assertEquals(2 * perDraw, longer.reads)
        assertEquals(reads, a.reads)
        val large = TileGrid(1 shl 30, 1 shl 30, 256, 0..22)
        val single = listOf(first)
        surface.draw(single, large)
        assertEquals(2 * reads, a.reads)
        surface.draw(single, large, zoom = 2.0, dx = 100.0)
        assertEquals(2 * reads, a.reads)
        assertEquals(Color.Red, surface.draw(single, large, dx = 100_000.0)[64, 64])
        assertEquals(3 * reads, a.reads)
        surface.draw(single, large, zoom = 8.0, dx = 100_000.0)
        assertEquals(4 * reads, a.reads)
        surface.draw(emptyList())
        surface.draw(single, large, zoom = 8.0, dx = 100_000.0)
        assertEquals(5 * reads, a.reads)
    }

    @Test fun countAndVertexLimitsAreIndependentAndZeroDisablesRetention() {
        for (policy in listOf(
            LineCanvasCachePolicy(maxPaths = 1), LineCanvasCachePolicy(maxVertices = 3),
            LineCanvasCachePolicy(maxPaths = 0), LineCanvasCachePolicy(maxVertices = 0)
        )) {
            val surface = Surface(policy)
            val a = Points(.25)
            val b = Points(.5)
            val lines = listOf(line("a", a), line("b", b))
            surface.draw(lines)
            val reads = a.reads
            val result = surface.draw(lines)
            val disabled = policy.maxVertices == 0 || policy.maxPaths == 0
            assertEquals(if (disabled) 2 * reads else reads, a.reads)
            assertEquals(2 * reads, b.reads)
            assertEquals(Color.Red, result[64, 32])
            assertEquals(Color.Red, result[64, 64])
        }
    }

    @Test fun editOneOfSixTenThousandVertexLinesWithoutReadingTheOtherFive() {
        val cached = Surface()
        val uncached = Surface(LineCanvasCachePolicy(maxPaths = 0))
        val points = List(6) { Points((it + 1) / 8.0, 10_000) }
        val original = points.mapIndexed { index, item -> line(index.toString(), item) }
        cached.draw(original)
        val baseline = points.sumOf { it.reads }
        val replacement = Points(.875, 10_000)
        val next = original.toMutableList().apply { set(2, line("2", replacement)) }
        val actual = cached.draw(next)
        assertEquals(baseline, points.sumOf { it.reads }, "even one read of an unchanged path is redundant")
        val changed = replacement.reads
        assertTrue(changed > 0)
        assertEquals(baseline, 6 * changed)
        val reference = uncached.draw(next)
        assertEquals(baseline, points.sumOf { it.reads } + replacement.reads - baseline - changed)
        for (y in 0 until 128) for (x in 0 until 128) assertEquals(reference[x, y], actual[x, y])
    }
}
