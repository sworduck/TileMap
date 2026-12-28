package dev.tilemap

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Check encoded size and image dimensions before the map decodes a custom tile.
 * Apply last, after [cached], to validate both cached and newly loaded bytes. Changing
 * limits affects future loads. Reload visible tiles if the policy changes on a live map.
 *
 * The loader must also bound reads at the stream or file boundary. These checks run
 * after it returns a byte array and do not limit its allocations or validate every pixel.
 * Unsupported headers fail with [TileErrorKind.INVALID_IMAGE]. Exceeding any limit fails
 * with [TileErrorKind.RESPONSE_TOO_LARGE]. Missing tiles and cancellation pass through.
 *
 * @param maxBytes Positive maximum size of a single encoded image, in bytes.
 * @param maxSide Positive maximum of either image dimension, in physical pixels.
 * @param maxPixels Positive maximum pixel count, independent of encoding and aspect ratio.
 */
fun <P : Any> TileSource<P>.withImageLimits(
    maxBytes: Int = 4 * 1024 * 1024,
    maxSide: Int = 4096,
    maxPixels: Long = 4_194_304L
): TileSource<P> {
    require(maxBytes > 0) { "maxBytes must be positive" }
    require(maxSide > 0) { "maxSide must be positive" }
    require(maxPixels > 0) { "maxPixels must be positive" }
    return intercept { tile, next ->
        val context = currentCoroutineContext()
        context.ensureActive()
        val existing = context[TileCacheRead]
        val read = existing ?: TileCacheRead()
        val bytes = (if (existing != null) next(tile) else withContext(read) { next(tile) })
            ?: return@intercept null
        context.ensureActive()
        val failure = when {
            bytes.size > maxBytes -> TileErrorKind.RESPONSE_TOO_LARGE
            bytes.isEmpty() -> TileErrorKind.INVALID_IMAGE
            else -> {
                val size = tileImageSize(bytes)
                when {
                    size == null || size.width <= 0 || size.height <= 0 -> TileErrorKind.INVALID_IMAGE
                    size.width > maxSide || size.height > maxSide ||
                        size.width.toLong() * size.height > maxPixels -> TileErrorKind.RESPONSE_TOO_LARGE
                    else -> null
                }
            }
        }
        context.ensureActive()
        if (failure != null) {
            // Never let a broken cache mask cancellation or change the public error kind.
            try {
                read.onRejected(bytes)?.invoke()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                context.ensureActive()
            }
            throw TileLoadException(TileLoadResult.Failure(failure))
        }
        bytes
    }
}

internal class TileImageSize(val width: Int, val height: Int)

internal expect fun tileImageSize(bytes: ByteArray): TileImageSize?
