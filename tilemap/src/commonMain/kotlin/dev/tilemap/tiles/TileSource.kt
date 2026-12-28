package dev.tilemap

/**
 * Absolute source address, independent of the current display scale.
 *
 * @property z Absolute source zoom.
 * @property x Zero-based column from the left.
 * @property y Zero-based row from the top, even for a TMS-backed source.
 */
data class TileId(val z: Int, val x: Int, val y: Int) {
    init {
        require(z >= 0 && x >= 0 && y >= 0) { "Tile coordinates must be non-negative" }
    }
}

/**
 * [load] may be called concurrently. Return encoded image bytes or null for a missing tile.
 * Throw [TileLoadException] or use [tileSourceFromResult] to classify failures and control retry.
 * For external data, bound the read and apply [withImageLimits] before decoding.
 * Do not mutate the array after returning it. Keep secrets out of [id] and [revision].
 *
 * @param P Coordinate type exposed to the map.
 * @property id Stable, non-blank identifier for this dataset.
 * @property space Projection and tile grid used to interpret coordinates.
 * @property revision Change this value when the same address serves different data.
 * @property load Concurrent, cancellable loader for one absolute tile address.
 */
class TileSource<P : Any>(
    val id: String,
    val space: MapSpace<P>,
    val revision: String = "1",
    val load: suspend (TileId) -> ByteArray?
) {
    init {
        require(id.isNotBlank()) { "Tile source id must not be blank" }
        require(space.id.isNotBlank()) { "Space id must not be blank" }
    }
}

/**
 * Creates a [WebMercatorSpace] source using an application-provided loader.
 * In common code accept a suspend function for reading bytes. Keep platform APIs such as
 * Android assets in the app module and pass the reader into the shared screen.
 *
 * @param id Stable, non-blank dataset identifier without secrets.
 * @param zoomRange Inclusive range of absolute XYZ levels served by the loader.
 * @param tileSize Edge length of a square tile in physical pixels.
 * @param revision Dataset version. Change it to replace previously loaded tiles.
 * @param load Receives an absolute XYZ address. Return encoded bytes, return null for an absent
 *     tile, or throw to report a failure. Multiple calls can run concurrently.
 */
fun xyzTileSource(
    id: String,
    zoomRange: IntRange = 0..18,
    tileSize: Int = 256,
    revision: String = "1",
    load: suspend (TileId) -> ByteArray?
): TileSource<GeoPoint> = TileSource(id, WebMercatorSpace(zoomRange, tileSize), revision, load)

/**
 * Decorate an existing loader, for example with a local cache, preserving its data identity.
 *
 * @param block Receives the requested address and the original loader. Preserve cancellation.
 */
fun <P : Any> TileSource<P>.intercept(
    block: suspend (tile: TileId, next: suspend (TileId) -> ByteArray?) -> ByteArray?
): TileSource<P> = TileSource(id, space, revision) { tile -> block(tile, load) }
