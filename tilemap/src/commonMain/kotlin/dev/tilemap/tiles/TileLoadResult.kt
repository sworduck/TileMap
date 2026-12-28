package dev.tilemap

/** Outcome of one application-provided tile request. Coroutine cancellation must still be thrown. */
sealed interface TileLoadResult {
    /** Immutable encoded image [bytes]. The map performs decoding and image validation. */
    class Image(val bytes: ByteArray) : TileLoadResult

    /** No imagery exists at this address. This is not a failed request. */
    object Missing : TileLoadResult

    /**
     * Safe failure details exposed to the map. Never include URLs, headers or an exception body.
     * [kind] categorizes the failure, [httpStatus] is an optional HTTP response code for
     * [TileErrorKind.HTTP_STATUS], and [retryable] indicates whether another attempt may help.
     */
    class Failure(
        val kind: TileErrorKind,
        val httpStatus: Int? = null,
        val retryable: Boolean = false
    ) : TileLoadResult {
        init { require(httpStatus == null || kind == TileErrorKind.HTTP_STATUS && httpStatus in 100..599) }
    }
}

/**
 * Throw from a byte loader to report a typed [failure]. Only the safe fields of [failure]
 * reach TileMap. A provider may subclass this exception to keep its own local diagnostics.
 */
open class TileLoadException(val failure: TileLoadResult.Failure) : Exception()

/**
 * Create a tile source with explicit missing and failed results. Use a non-secret dataset [id],
 * an immutable coordinate [space] and a [revision] that changes with the data. The [load] block
 * may run concurrently. Propagate cancellation and keep returned image bytes immutable.
 * Calling [TileSource.load] directly returns null for missing data and throws [TileLoadException]
 * on an explicit failure. This preserves the existing cache and interceptor contracts.
 */
fun <P : Any> tileSourceFromResult(
    id: String,
    space: MapSpace<P>,
    revision: String = "1",
    load: suspend (TileId) -> TileLoadResult
): TileSource<P> = TileSource(id, space, revision) { tile ->
    when (val result = load(tile)) {
        is TileLoadResult.Image -> result.bytes
        TileLoadResult.Missing -> null
        is TileLoadResult.Failure -> throw TileLoadException(result)
    }
}
