package dev.tilemap

import dev.tilemap.internal.camera.SavedCamera
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.*
import kotlinx.coroutines.*

class ImageTileSourceTest {
    private val first = TileId(0, 0, 0)
    private fun image(w: Int, h: Int) = ByteArrayOutputStream().use {
        check(ImageIO.write(BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB), "png", it))
        it.toByteArray()
    }

    @Test fun rectangularPlansKeepTheirCoordinatesAndOneAddress() = runBlocking {
        for ((w, h) in listOf(32 to 15, 15 to 32, 32 to 32)) {
            val bytes = image(w, h)
            var calls = 0
            val source = singleImageSource("art", w, h, "2", "hall", bytes.size) { calls++; bytes }
            val space = source.space
            assertEquals("hall", space.id)
            assertEquals("2", source.revision)
            assertEquals(w, space.singleImageSize?.width)
            assertEquals(h, space.singleImageSize?.height)
            assertEquals(PixelPoint(w / 2.0, h / 2.0), space.unproject(UnitPoint(0.5, 0.5)))
            assertEquals(first, space.grid.tileAt(UnitPoint(1.0, 1.0), 0))
            assertSame(bytes, source.load(first))
            for (outside in listOf(TileId(1, 0, 0), TileId(0, 1, 0), TileId(0, 0, 1))) {
                assertNull(source.load(outside))
            }
            assertEquals(1, calls)
        }
    }

    @Test fun incompletePngBadChecksumsAndBogusLengthsAreNotSuccessfulLoads() = runBlocking {
        val valid = image(32, 16)
        val broken = listOf(
            valid.copyOf(33), // header only
            valid.copyOf(valid.size - 12), // missing IEND
            valid.copyOf(valid.size - 1), // incomplete CRC
            valid.clone().apply { this[42] = (this[42].toInt() xor 1).toByte() }, // damaged IDAT
            valid.clone().apply { this[33] = 0x7f }, // length larger than remaining bytes
            valid.clone().apply { this[33] = -1 }, // unsigned length over Int.MAX_VALUE
            valid.clone().apply { this[lastIndex] = 0 } // bad IEND checksum
        )
        for (bytes in broken) {
            val source = singleImageSource("plan", 32, 16, "1", "hall", valid.size) { bytes }
            val error = assertFailsWith<TileLoadException> { source.load(first) }
            assertEquals(TileErrorKind.INVALID_IMAGE, error.failure.kind)
        }
    }

    @Test fun nonPngImagesStillUseThePlatformDecoder() = runBlocking {
        val jpeg = ByteArrayOutputStream().use {
            check(ImageIO.write(BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB), "jpeg", it))
            it.toByteArray()
        }
        val source = singleImageSource("plan", 32, 16, "1", "hall", jpeg.size) { jpeg }
        assertSame(jpeg, source.load(first))
        Unit
    }

    @Test fun overviewAndRestorationOnlyExtendZoomForSingleImages() {
        val space = PixelSpace("hall", 1024, 768)
        val display = DisplayZoom(space.grid, singleImage = true)
        assertEquals(456.0 / 1024, display.overviewScale(456, 456))
        assertEquals(1.0 / 16, display.overviewScale(20, 20))
        val camera = SavedCamera(space.id, space.grid, UnitPoint(0.5, 0.5), -2.5)
        val saved = assertNotNull(SavedCamera.decode(camera.encode()))
        assertEquals(-2.5, space.restoredZoom(saved.id, saved.grid, saved.zoom))
        assertEquals(-1.0, space.restoredZoom(saved.id, saved.grid, saved.zoom, -1.0))
        assertFailsWith<IllegalArgumentException> { DisplayZoom(space.grid, -4.1, true) }
        val ordinary = PixelSpace("hall", 1024, 768, 1, 1024)
        assertNull(ordinary.singleImageSize)
        assertEquals(0.0, DisplayZoom(ordinary.grid).min)
        assertFailsWith<IllegalArgumentException> { DisplayZoom(ordinary.grid, -2.0) }
        val grid = PixelSpace("grid", 1024, 1024, 1).grid
        assertEquals(16, grid.rows(0) * grid.columns(0))
    }

    @Test fun checkLimitsMissingTilesAndCancellation() = runBlocking {
        fun source(limit: Int = 10000, load: suspend () -> ByteArray?) =
            singleImageSource("plan", 32, 16, "1", "hall", limit, load)
        for (bytes in listOf(image(16, 32), byteArrayOf(), byteArrayOf(0, 9))) {
            val error = assertFailsWith<TileLoadException> { source { bytes }.load(first) }
            assertEquals(TileErrorKind.INVALID_IMAGE, error.failure.kind)
        }
        val large = assertFailsWith<TileLoadException> { source(1) { image(32, 16) }.load(first) }
        assertEquals(TileErrorKind.RESPONSE_TOO_LARGE, large.failure.kind)
        assertNull(source { null }.load(first))
        assertFailsWith<CancellationException> { source { throw CancellationException() }.load(first) }
        assertFailsWith<IllegalArgumentException> { source(0) { null } }
        assertFailsWith<IllegalArgumentException> { singleImageSource("id", 4096, 4096, "1", "x", 1) { null } }
        Unit
    }
}
