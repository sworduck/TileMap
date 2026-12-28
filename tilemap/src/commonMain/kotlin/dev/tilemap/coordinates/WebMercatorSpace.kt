package dev.tilemap

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.sinh
import kotlin.math.tan

internal const val MAX_LATITUDE = 85.0511287798066

/**
 * One XYZ world with north at the top. Latitudes are clipped to approximately ±85.05113°.
 * The full width must fit in an Int, so the highest XYZ level is 22 for 256 px or 21 for 512 px.
 *
 * @param zoomRange Inclusive absolute XYZ levels, including nonzero starting levels.
 * @param tileSize Edge length of a square image in physical pixels.
 */
class WebMercatorSpace(
    zoomRange: IntRange = 0..18,
    tileSize: Int = 256
) : MapSpace<GeoPoint> {
    /** Shared projection ID across Web Mercator zoom ranges and tile sizes. */
    override val id = "web-mercator"
    /** Square world grid using absolute XYZ levels. */
    override val grid: TileGrid

    init {
        // A regional source still uses absolute XYZ indices at its first available zoom.
        val side = checkedTileSpan(tileSize, zoomRange.last)
        grid = TileGrid(side, side, tileSize, zoomRange)
    }

    /** Project [point] to world fractions, clamping polar latitudes to the Mercator limit. */
    override fun project(point: GeoPoint): UnitPoint {
        val y = when {
            point.latitude >= MAX_LATITUDE -> 0.0
            point.latitude <= -MAX_LATITUDE -> 1.0
            else -> (0.5 - asinh(tan(point.latitude * PI / 180.0)) / (2 * PI)).coerceIn(0.0, 1.0)
        }
        return UnitPoint((point.longitude + 180.0) / 360.0, y)
    }

    /** Recover latitude and longitude from a normalized [point]. */
    override fun unproject(point: UnitPoint) = GeoPoint(
        latitude = atan(sinh(PI * (1.0 - 2.0 * point.y))) * 180.0 / PI,
        longitude = 360.0 * point.x - 180.0
    )
}
