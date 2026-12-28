package dev.tilemap

/** Safe error categories shared by the base layer, independent overlays and custom loaders. */
enum class TileErrorKind {
    /** A request exceeded its time budget. */
    TIMEOUT,
    /** Transport failed, for example when opening or reusing a connection. Check [TileError.retryable] before retrying. */
    NETWORK,
    /** The server returned an unsuccessful response. See [TileError.httpStatus] when available. */
    HTTP_STATUS,
    /** The encoded tile exceeded the configured size limit. */
    RESPONSE_TOO_LARGE,
    /** The supplied bytes could not be used as a tile image. */
    INVALID_IMAGE,
    /** The source reported a failure without a more specific category. */
    PROVIDER
}

/**
 * Diagnostic data only. No provider exception, URL, headers or response body.
 *
 * @property sourceId Public identifier of the source that failed.
 * @property tile Address of the affected tile.
 * @property kind Category for choosing a message or recovery action.
 * @property httpStatus Response status when the failure came from an HTTP response.
 * @property retryable Whether a later request may succeed without changing the input.
 */
data class TileError(
    val sourceId: String,
    val tile: TileId,
    val kind: TileErrorKind,
    val httpStatus: Int? = null,
    val retryable: Boolean = false
)
