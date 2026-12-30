package dev.tilemap

/**
 * Geographic coordinates in degrees, latitude first. Used by [WebMercatorSpace] and [xyzTileSource].
 * The two antimeridian edges are distinct.
 *
 * @property latitude North-positive latitude from -90 to 90. Web Mercator clips near the poles.
 * @property longitude East-positive longitude from -180 to 180.
 */
data class GeoPoint(val latitude: Double, val longitude: Double) {
    init {
        require(latitude in -90.0..90.0) { "Latitude must be in [-90, 90]" }
        require(longitude in -180.0..180.0) { "Longitude must be in [-180, 180]" }
    }
}

/**
 * Coordinates in the full-resolution image of a [PixelSpace]. These stay fixed while zooming.
 * For pointer positions in local screen pixels use [TileMapState.screenToPoint].
 *
 * @property x Source pixels to the right of the image's left edge.
 * @property y Source pixels below the image's top edge.
 */
data class PixelPoint(val x: Double, val y: Double) {
    init {
        require(x.isFinite() && y.isFinite() && x >= 0 && y >= 0) {
            "Pixel coordinates must be finite and non-negative"
        }
    }
}

/**
 * Normalized map position used by [MapSpace.project]. Marker anchors use fractions of the icon.
 *
 * @property x Horizontal fraction from 0 (left edge) to 1 (right edge).
 * @property y Vertical fraction from 0 (top edge) to 1 (bottom edge).
 */
data class UnitPoint(val x: Double, val y: Double) {
    init {
        require(x in 0.0..1.0 && y in 0.0..1.0) { "Normalized coordinates must be in [0, 1]" }
    }
}

/** Immutable coordinate reference. Implementations must be pure and safe for concurrent reads. */
interface MapSpace<P : Any> {
    /** Change this identifier when positions stop referring to the same physical locations. */
    val id: String
    /** Pixel dimensions, absolute levels and tile size for the projection. */
    val grid: TileGrid
    /**
     * Map [point] into the normalized unit square. Throw [IllegalArgumentException] for
     * coordinates outside the supported domain. Web Mercator clips polar latitudes.
     */
    fun project(point: P): UnitPoint
    /** Convert a normalized [point] back to a valid coordinate in this space. */
    fun unproject(point: UnitPoint): P
}

/**
 * Finite image pyramid for floor plans and other non-geographic images.
 * One level may contain many tiles. A 1024 × 1024 plan at the default tile size requires
 * sixteen files at level zero. Use [rememberImageTileSource] for one unpadded image.
 *
 * @param id Stable identifier shared by layers that use the same coordinate system.
 * @param widthPx Image width in pixels at the highest resolution.
 * @param heightPx Image height in pixels at the highest resolution.
 * @param levels Number of levels starting at zero. Each successive level doubles the scale.
 * @param tileSize Edge length of a square tile in physical pixels.
 */
class PixelSpace(
    override val id: String,
    widthPx: Int,
    heightPx: Int,
    levels: Int,
    tileSize: Int = 256
) : MapSpace<PixelPoint> {
    init {
        require(id.isNotBlank()) { "Space id must not be blank" }
        require(levels > 0) { "levels must be positive" }
    }

    // Only the single-image factory opts into unpadded edges and a wider overview range.
    internal var singleImage: Boolean = false
        private set

    internal constructor(id: String, widthPx: Int, heightPx: Int) :
        this(id, widthPx, heightPx, 1, maxOf(widthPx, heightPx)) {
        singleImage = true
    }

    /** Finite image grid, with level zero as the coarsest level. */
    override val grid = TileGrid(widthPx, heightPx, tileSize, 0 until levels)

    /** Convert [point] from full-resolution pixels to normalized map coordinates. */
    override fun project(point: PixelPoint): UnitPoint {
        require(point.x <= grid.widthPx && point.y <= grid.heightPx) { "Point outside the pixel map" }
        return UnitPoint(point.x / grid.widthPx, point.y / grid.heightPx)
    }

    /** Convert normalized [point] to full-resolution pixels. */
    override fun unproject(point: UnitPoint) =
        PixelPoint(point.x * grid.widthPx, point.y * grid.heightPx)
}
