package dev.tilemap.roads

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.random.Random
import kotlin.test.*

class RoadPanCacheSizeTest {
    private fun bytes(w: Int, h: Int, m: Int) = (w + 2L * m) * (h + 2L * m) * 4L
    private val phone = Size(1280f, 2555f)

    @Test fun strictByDefaultAndOptInOnly() {
        val strict = RoadPanCache()
        assertEquals(RoadPanCache(5_000, 48.dp, 16L * 1024 * 1024), strict)
        assertNull(strict.minPadding)
        assertNull(strict.sizeFor(phone, 3.25f))
        val adaptive = strict.copy(minPadding = 8.dp)
        assertEquals(PanSize(1280, 2555, 113), adaptive.sizeFor(phone, 3.25f))
        assertNull(adaptive.copy(minPadding = null).sizeFor(phone, 3.25f))
        assertNull(adaptive.copy(minPadding = 48.dp).sizeFor(phone, 3.25f))
        assertEquals(39, adaptive.copy(padding = 12.dp).sizeFor(phone, 3.25f)?.margin)
        assertEquals(39, strict.copy(padding = 12.dp).sizeFor(phone, 3.25f)?.margin)
    }

    @Test fun invalidMinimumIsRejectedBeforeDrawing() {
        for (bad in listOf(0.dp, (-1).dp, Dp.Unspecified, Dp.Infinity, 48.01.dp)) {
            assertFailsWith<IllegalArgumentException> { RoadPanCache(minPadding = bad) }
        }
        assertFailsWith<IllegalArgumentException> {
            RoadPanCache(minPadding = 8.dp).copy(padding = 7.dp)
        }
    }

    @Test fun bothBoundsRoundUpAndRespectIndividualBytes() {
        val size = Size(99.01f, 79.2f)
        val policy = RoadPanCache(padding = 4.1.dp, minPadding = 1.25.dp)
        fun at(limit: Long) = policy.copy(maxBytes = limit).sizeFor(size, 2f)
        assertEquals(PanSize(100, 80, 9), at(bytes(100, 80, 9)))
        assertEquals(PanSize(100, 80, 8), at(bytes(100, 80, 9) - 1))
        assertEquals(PanSize(100, 80, 3), at(bytes(100, 80, 3)))
        assertNull(at(bytes(100, 80, 3) - 1))
        assertNull(at(bytes(100, 80, 0)))
        assertNull(at(bytes(100, 80, 0) - 1))
    }

    @Test fun extremeDimensionsAndTextureLimit() {
        val policy = RoadPanCache(maxBytes = Long.MAX_VALUE, padding = Float.MAX_VALUE.dp, minPadding = 8.dp)
        assertNull(policy.sizeFor(Size.Unspecified, 1f))
        for (x in listOf(-1f, 0f, Float.POSITIVE_INFINITY, Float.NaN, Float.MAX_VALUE)) {
            assertNull(policy.sizeFor(phone, x))
            assertNull(policy.sizeFor(Size(x, 640f), 1f))
        }
        assertEquals(8, policy.sizeFor(Size(8176f, 1024f), 1f)?.margin)
        assertNull(policy.sizeFor(Size(8176.01f, 1024f), 1f))
        assertEquals(4095, policy.sizeFor(Size(1f, 1f), 1f)?.margin)
        assertNull(policy.copy(minPadding = null).sizeFor(Size(1f, 1f), 1f))
    }

    @Test fun maximumFeasibleMarginMatchesExhaustiveSearch() {
        val random = Random(19450)
        repeat(25_000) {
            val w = random.nextInt(1, 8230)
            val h = random.nextInt(1, 8230)
            val size = Size(w - .25f, h - .125f)
            val density = random.nextInt(1, 41) * .125f
            val padding = random.nextInt(1, 401) * .25f
            val minimum = random.nextInt(1, (padding * 4).toInt() + 1) * .25f
            val upper = ceil(padding * density).toInt()
            val lower = ceil(minimum * density).toInt()
            val budget = bytes(w, h, random.nextInt(upper + 2)) + random.nextInt(-1, 2)
            val policy = RoadPanCache(padding = padding.dp, maxBytes = budget, minPadding = minimum.dp)
            val best = (upper downTo lower).firstOrNull { m ->
                w + 2 * m <= 8192 && h + 2 * m <= 8192 && bytes(w, h, m) <= budget
            }
            assertEquals(best, policy.sizeFor(size, density)?.margin)
            assertEquals(upper.takeIf { best == upper }, policy.copy(minPadding = null).sizeFor(size, density)?.margin)
        }
    }
}
