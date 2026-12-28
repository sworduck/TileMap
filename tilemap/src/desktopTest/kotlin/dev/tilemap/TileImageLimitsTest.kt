package dev.tilemap

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.*
import kotlinx.coroutines.*

class TileImageLimitsTest {
    private val address = TileId(0, 0, 0)
    private fun image(format: String = "png"): ByteArray = ByteArrayOutputStream().use {
        check(ImageIO.write(BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB), format, it))
        it.toByteArray()
    }

    private suspend fun TileSource<*>.reject(kind: TileErrorKind) {
        val error = assertFailsWith<TileLoadException> { load(address) }
        assertEquals(kind, error.failure.kind)
        assertNull(error.cause)
        assertFalse(error.failure.retryable)
    }

    @Test fun limitsAcceptExactBoundsAndRejectOneOver() = runBlocking {
        for (format in listOf("png", "jpeg")) {
            val data = image(format)
            val source = xyzTileSource("test", revision = "B") { data }
            val safe = source.withImageLimits(data.size, 32, 512)
            assertSame(data, safe.load(address))
            assertSame(source.space, safe.space)
            assertEquals(source.revision, safe.revision)
            assertEquals(source.id, safe.id)
            source.withImageLimits(maxSide = 31).reject(TileErrorKind.RESPONSE_TOO_LARGE)
            source.withImageLimits(maxPixels = 511).reject(TileErrorKind.RESPONSE_TOO_LARGE)
            source.withImageLimits(maxBytes = data.size - 1).reject(TileErrorKind.RESPONSE_TOO_LARGE)
        }
    }

    @Test fun rejectsInvalidBudgetsAndChecksBytesBeforeHeaders() = runBlocking {
        val source = xyzTileSource("test") { byteArrayOf(1, 2, 3) }
        assertFailsWith<IllegalArgumentException> { source.withImageLimits(maxSide = 0) }
        assertFailsWith<IllegalArgumentException> { source.withImageLimits(maxBytes = -1) }
        assertFailsWith<IllegalArgumentException> { source.withImageLimits(maxPixels = 0) }
        source.withImageLimits(maxBytes = 2).reject(TileErrorKind.RESPONSE_TOO_LARGE)
        source.withImageLimits().reject(TileErrorKind.INVALID_IMAGE)
        xyzTileSource("empty") { byteArrayOf() }.withImageLimits().reject(TileErrorKind.INVALID_IMAGE)
    }

    @Test fun failedCachedHeaderIsDiscardedWithoutDeletingOtherEntries() = runBlocking {
        val cache = TileMemoryCache()
        val data = image()
        val stale = xyzTileSource("test") { byteArrayOf(1) }.cached(cache)
        stale.load(address)
        var calls = 0
        val safe = xyzTileSource("test") { calls++; data }.cached(cache).withImageLimits()
        safe.reject(TileErrorKind.INVALID_IMAGE)
        assertEquals(0, calls)
        repeat(2) { assertSame(data, safe.load(address)) }
        assertEquals(1, calls)
    }

    @Test fun missingCancellationAndProviderStatusSurvive() = runBlocking {
        assertNull(xyzTileSource("test") { null }.withImageLimits().load(address))
        val cancel = CancellationException("cancel")
        val thrown = assertFailsWith<CancellationException> {
            xyzTileSource("test") { throw cancel }.withImageLimits().load(address)
        }
        assertEquals(cancel.message, thrown.message)
        val error = TileLoadException(TileLoadResult.Failure(TileErrorKind.HTTP_STATUS, 403))
        val failed = xyzTileSource("test") { throw error }.withImageLimits()
        assertSame(error.failure, assertFailsWith<TileLoadException> { failed.load(address) }.failure)
    }
}
