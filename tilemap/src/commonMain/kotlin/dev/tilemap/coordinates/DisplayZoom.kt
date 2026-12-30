package dev.tilemap

import kotlin.math.log2
import kotlin.math.pow

internal const val IMAGE_ZOOM_MIN = -4.0

// A saved grid has no source instance. Only a one-tile grid can represent a single image.
internal val TileGrid.minSavedZoom: Double
    get() = if (zoomRange == 0..0 && tileSize == maxOf(widthPx, heightPx)) IMAGE_ZOOM_MIN
        else zoomRange.first - 1.0

/** A continuous display interval. Never use a rounded display zoom to select a source level. */
internal class DisplayZoom(val grid: TileGrid, minDisplayZoom: Double? = null, singleImage: Boolean = false) {
    private val lower = if (singleImage) IMAGE_ZOOM_MIN else grid.zoomRange.first - 1.0
    val min = minDisplayZoom ?: if (singleImage) lower else grid.zoomRange.first.toDouble()
    val max = grid.zoomRange.last.toDouble()

    init {
        require(min in lower..max) {
            "minDisplayZoom must be between $lower and $max"
        }
    }

    val minScale = 2.0.pow(min - max)

    fun clamp(zoom: Double): Double {
        require(zoom.isFinite()) { "Zoom must be finite" }
        return zoom.coerceIn(min, max)
    }

    fun scaleFor(zoom: Double): Double = 2.0.pow(clamp(zoom) - max)

    fun zoomFor(scale: Double): Double {
        require(scale.isFinite() && scale > 0) { "Scale must be finite and positive" }
        return clamp(max + log2(scale))
    }

    fun overviewScale(width: Int, height: Int): Double {
        require(width > 0 && height > 0) { "Overview needs a non-empty viewport" }
        return minOf(width.toDouble() / grid.widthPx, height.toDouble() / grid.heightPx)
            .coerceIn(minScale, 1.0)
    }
}

/** Return null when a saved position cannot be interpreted in the new coordinate reference. */
internal fun MapSpace<*>.restoredZoom(
    savedSpaceId: String,
    savedGrid: TileGrid,
    savedZoom: Double,
    minDisplayZoom: Double? = null
): Double? {
    if (id != savedSpaceId || !savedZoom.isFinite() ||
        savedZoom !in savedGrid.minSavedZoom..savedGrid.zoomRange.last.toDouble()
    ) return null
    val display = DisplayZoom(grid, minDisplayZoom, singleImageSize != null)
    val zoom = when {
        grid == savedGrid -> savedZoom
        this is WebMercatorSpace -> savedZoom + log2(savedGrid.tileSize.toDouble() / grid.tileSize)
        this is PixelSpace && savedGrid.widthPx == grid.widthPx && savedGrid.heightPx == grid.heightPx ->
            savedZoom + (grid.zoomRange.last - savedGrid.zoomRange.last)
        else -> return null
    }
    return display.clamp(zoom)
}
