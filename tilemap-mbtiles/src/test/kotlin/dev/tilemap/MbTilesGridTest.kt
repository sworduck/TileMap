package dev.tilemap

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MbTilesGridTest {
    private fun info(bounds: MapBounds<GeoPoint>? = null) =
        MbTilesInfo(null, null, bounds, 4..8, 256, MbTilesFormat.Png, MbTilesRows.Tms)

    @Test fun absoluteRowsAreInvolutiveAndNeverWrap() {
        for (z in 0..30) {
            val last = (1 shl z) - 1
            for (y in listOf(0, last / 2, last)) {
                val tile = TileId(z, last, y)
                assertEquals(y, tile.storedRow(z..z, MbTilesRows.Xyz))
                val row = tile.storedRow(z..z, MbTilesRows.Tms)!!
                assertEquals(last - y, row)
                assertEquals(y, tile.copy(y = row).storedRow(z..z, MbTilesRows.Tms))
            }
            assertNull(TileId(z, last + 1, 0).storedRow(z..z, MbTilesRows.Tms))
            assertNull(TileId(z, 0, last + 1).storedRow(z..z, MbTilesRows.Xyz))
        }
        assertEquals(170, TileId(8, 132, 85).storedRow(4..8, MbTilesRows.Tms))
        assertNull(TileId(3, 0, 0).storedRow(4..8, MbTilesRows.Tms))
        assertNull(TileId(31, 0, 0).storedRow(0..31, MbTilesRows.Tms))
    }

    @Test fun boundsAreHintsInLongitudeLatitudeOrder() {
        val bounds = parseBounds(" -40,-88,20,89 ")!!
        assertEquals(GeoPoint(85.0511287798066, -40.0), bounds.topLeft)
        assertEquals(GeoPoint(-85.0511287798066, 20.0), bounds.bottomRight)
        for (value in listOf(null, "", "180,0,-170,4", "-45,0,45,NaN", "0,0,1,2,3", "a,0,1,2", "1,89,4,90")) {
            assertNull(parseBounds(value))
        }
    }

    @Test fun explicitCenterOverridesBoundsOnlyWhenCovered() {
        val info = info(parseBounds("10,20,20,40"))
        val sample = TileId(8, 132, 85)
        val first = startView("12,33,6.5", info, sample) { it.z == 7 }
        assertEquals(GeoPoint(33.0, 12.0), first.point)
        assertEquals(6.5, first.zoom, 0.0)
        val second = startView("13,32,10", info, sample) { it.z == 4 }
        assertEquals(GeoPoint(30.0, 15.0), second.point)
        assertEquals(4.0, second.zoom, 0.0)
        val fallback = startView("13,32,7", info, sample) { false }
        val p = WebMercatorSpace().project(fallback.point)
        assertEquals(132.5, p.x * 256, .00001)
        assertEquals(85.5, p.y * 256, .00001)
        assertEquals(8.0, fallback.zoom, 0.0)
    }

    @Test fun formatsAndInvalidArguments() {
        assertEquals(MbTilesFormat.Png, rasterFormat("IMAGE/PNG"))
        assertEquals(MbTilesFormat.Jpeg, rasterFormat(" jpg "))
        assertEquals(MbTilesFormat.WebP, rasterFormat("webp"))
        assertEquals(MbTilesError.UnsupportedFormat,
            assertThrows(MbTilesException::class.java) { rasterFormat("pbf") }.reason)
        assertThrows(IllegalArgumentException::class.java) { MbTilesOptions(zoomRange = 8..4) }
        assertThrows(IllegalArgumentException::class.java) { MbTilesOptions(maxTileBytes = 0) }
        assertThrows(IllegalArgumentException::class.java) { MbTilesOptions(id = " ") }
        assertThrows(IllegalArgumentException::class.java) { MbTilesOptions(tileSize = 4097) }
    }

    @Test fun missingFileIsAnOpenFailure() {
        val error = assertThrows(MbTilesException::class.java) {
            runBlocking { withMbTiles(File("missing/no-file.mbtiles")) { fail() } }
        }
        assertEquals(MbTilesError.FileUnavailable, error.reason)
    }
}
