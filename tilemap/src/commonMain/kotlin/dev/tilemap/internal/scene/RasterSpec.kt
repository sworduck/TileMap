package dev.tilemap.internal.scene

import dev.tilemap.*

internal data class RasterSpec(
    val id: String,
    val source: TileSource<*>,
    val opacity: Float,
    val zIndex: Float,
    val state: TileOverlayState?,
    val placeholders: TilePlaceholders?,
    val onError: ((TileError) -> Unit)?
)

internal interface RasterLayers {
    fun addRaster(layer: RasterSpec, visible: Boolean)
}

internal fun RasterSpec.validate(base: MapSpace<*>) {
    require(opacity in 0f..1f) { "Overlay '$id' opacity must be in 0..1" }
    require(zIndex.isFinite()) { "Invalid zIndex for overlay '$id'" }
    val other = source.space
    require(base.id == other.id) { "Overlay '$id' must use the same coordinate space as the base map" }
    if (base is WebMercatorSpace && other is WebMercatorSpace) return
    // Compare exact normalized tile footprints at a common absolute level, including partial edges.
    val a = base.grid
    val b = other.grid
    val z = maxOf(a.zoomRange.first, b.zoomRange.first)
    if (z > minOf(a.zoomRange.last, b.zoomRange.last)) return
    val spanA = a.tileSize.toLong() shl (a.zoomRange.last - z)
    val spanB = b.tileSize.toLong() shl (b.zoomRange.last - z)
    require(a.widthPx * spanB == b.widthPx * spanA && a.heightPx * spanB == b.heightPx * spanA &&
        (base !is PixelSpace || (a.widthPx == b.widthPx && a.heightPx == b.heightPx))) {
        "Overlay '$id' tile boundaries must align with the base map at the same absolute zoom"
    }
}
