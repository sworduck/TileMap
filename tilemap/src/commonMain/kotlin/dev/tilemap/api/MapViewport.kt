package dev.tilemap

/**
 * Corners in projection order (northwest to southeast for Web Mercator).
 * Use [routeBounds] to compute these from a path and [TileMapState.fitBounds] to frame it.
 * Use [MapViewport.bounds] for queries limited to the visible region.
 *
 * @property topLeft Upper-left corner in source coordinates.
 * @property bottomRight Lower-right corner in source coordinates.
 */
data class MapBounds<P : Any>(val topLeft: P, val bottomRight: P)

/**
 * Visible part of the image after content padding and clipping to the map.
 *
 * @property center Center in the tile source's coordinate space.
 * @property zoom Current display zoom, including fractional levels.
 * @property bounds Visible limits to use when querying objects in the viewport.
 */
data class MapViewport<P : Any>(val center: P, val zoom: Double, val bounds: MapBounds<P>)
