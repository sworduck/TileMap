package dev.tilemap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Show one small encoded image in its original pixel coordinates, including rectangular plans.
 * The first [TileMap] overview fits down to 1/16 of the original size. Use
 * [TileMapBehavior.minDisplayZoom] to restrict zooming out. Explicit and restored cameras win.
 * The map may request the same image again when changing decode resolution or retrying.
 * For larger plans use a tiled [PixelSpace] to avoid decoding a whole image at once.
 *
 * @param id Stable dataset key without secrets. Change it when switching datasets.
 * @param widthPx Original image width in pixels, without display density scaling.
 * @param heightPx Original image height in pixels. Defaults to [widthPx] for a square plan.
 * @param revision Change when the bytes at the same address change.
 * @param spaceId Coordinate reference shared by aligned layers. Change for independent floors.
 * @param maxBytes Maximum encoded size. Also bound reads inside [load] before allocating bytes.
 * @param load Cancellable tile worker callback returning immutable encoded bytes, or null for
 *     a missing image. Use a background dispatcher for blocking I/O. Header dimensions must
 *     match exactly. PNG chunks must be complete with valid checksums. Pixel decoding is
 *     platform-specific. Inputs are limited to 4096 px per side and 4,194,304 pixels in total.
 */
@Composable
fun rememberImageTileSource(
    id: String,
    widthPx: Int,
    heightPx: Int = widthPx,
    revision: String = "1",
    spaceId: String = id,
    maxBytes: Int = 4 * 1024 * 1024,
    load: suspend () -> ByteArray?
): TileSource<PixelPoint> = key(id, widthPx, heightPx, revision, spaceId, maxBytes) {
    val latest = rememberUpdatedState(load)
    remember { singleImageSource(id, widthPx, heightPx, revision, spaceId, maxBytes) { latest.value() } }
}

internal val MapSpace<*>.singleImageSize: IntSize?
    get() = if (this is PixelSpace && singleImage) IntSize(grid.widthPx, grid.heightPx) else null

internal fun singleImageSource(
    id: String, widthPx: Int, heightPx: Int, revision: String, spaceId: String, maxBytes: Int,
    load: suspend () -> ByteArray?
): TileSource<PixelPoint> {
    require(widthPx in 1..4096 && heightPx in 1..4096 && widthPx.toLong() * heightPx <= 4_194_304L) {
        "Use a tiled PixelSpace for plans above 4096 px per side or 4194304 pixels"
    }
    require(maxBytes > 0) { "maxBytes must be positive" }
    val space = PixelSpace(spaceId, widthPx, heightPx)
    return TileSource(id, space, revision) { tile ->
        if (tile.z != 0 || tile.x != 0 || tile.y != 0) return@TileSource null
        currentCoroutineContext().ensureActive()
        val bytes = load() ?: return@TileSource null
        currentCoroutineContext().ensureActive()
        if (bytes.size > maxBytes) throw TileLoadException(TileLoadResult.Failure(TileErrorKind.RESPONSE_TOO_LARGE))
        val size = if (bytes.isEmpty()) null else tileImageSize(bytes)
        if (size == null || size.width != widthPx || size.height != heightPx || !bytes.hasCompletePngChunks()) {
            throw TileLoadException(TileLoadResult.Failure(TileErrorKind.INVALID_IMAGE))
        }
        currentCoroutineContext().ensureActive()
        bytes
    }
}

// Both platform decoders may display a partially transferred PNG as a successful image.
// Check the container without allocating a second bitmap. Other formats use the platform decoder.
private fun ByteArray.hasCompletePngChunks(): Boolean {
    if (size < 8 || intAt(0) != 0x89504e47.toInt() || intAt(4) != 0x0d0a1a0a) return true
    var start = 8
    var hasData = false
    // Each chunk has a 4-byte length, type, payload and 4-byte CRC over type + payload.
    while (size - start >= 12) {
        val length = intAt(start)
        if (length < 0 || length > size - start - 12) return false
        val type = intAt(start + 4)
        if (start == 8 && (type != IHDR || length != 13)) return false
        if (pngCrc32(this, start + 4, length + 4) != intAt(start + 8 + length)) return false
        when (type) {
            IDAT -> if (length > 0) hasData = true
            IEND -> return length == 0 && hasData
        }
        start += 12 + length
    }
    return false
}

private const val IHDR = 0x49484452
private const val IDAT = 0x49444154
private const val IEND = 0x49454e44

private fun ByteArray.intAt(index: Int): Int =
    (this[index].toInt() shl 24) or ((this[index + 1].toInt() and 255) shl 16) or
        ((this[index + 2].toInt() and 255) shl 8) or (this[index + 3].toInt() and 255)

internal expect fun pngCrc32(bytes: ByteArray, offset: Int, length: Int): Int
