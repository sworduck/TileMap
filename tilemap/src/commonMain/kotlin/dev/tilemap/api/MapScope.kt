package dev.tilemap

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/**
 * Describes the map scene. The content block of [TileMap] is a regular Kotlin lambda.
 * Prepare state, tile sources and [rememberMarkerClusters] before entering it. Use [marker] or
 * [markers] for composable icons and [draggableMarker] for an editable point. Use
 * [locationPicker] for a fixed crosshair, or a Box around the map for other fixed controls.
 *
 * Use stable, non-blank String IDs across the whole scene. Prefix keys from separate collections,
 * for example `"stop:" + it.id` and `"shop:" + it.id`. Prefer a descriptive localized label for each clickable marker.
 * [clusteredMarkers], [tileOverlay], [circle], [polygon] and the clickable [dev.tilemap.polyline] are extensions.
 * Use [userLocation] for an independent geographic position and accuracy disk.
 * Use [drawOverlay] for transient, non-interactive drawings below the markers.
 *
 * @param P Coordinate type shared by the source, camera, positions and tap callbacks, typically
 *     [GeoPoint] for Web Mercator or [PixelPoint] for a full-resolution image.
 */
interface MapScope<P : Any> {
    /** Effective defaults for markers and lines on this map. */
    val style: TileMapStyle

    /**
     * Adds a single marker to the map. Its click handler takes no arguments.
     * To receive the selected model directly, use [markers]. For drag gestures, use [draggableMarker].
     *
     * @param id Stable, non-blank ID unique across the map.
     * @param position Coordinate at which to place the marker.
     * @param anchor Fraction of the icon placed at [position], measured from its top left. Defaults to bottom center.
     * @param zIndex Drawing priority among markers. Higher values draw on top.
     * @param contentDescription Localized accessibility label. For a clickable marker, missing or blank text uses [LocalMapStrings].
     * @param onClick Action for a tap on the marker. Omit for a passive icon.
     * @param content Composable that draws the icon. Defaults to the themed pin.
     */
    fun marker(
        id: String,
        position: P,
        anchor: Offset = Offset(0.5f, 1f),
        zIndex: Float = 0f,
        contentDescription: String? = null,
        onClick: (() -> Unit)? = null,
        content: @Composable () -> Unit = { ThemedMapMarker() }
    )

    /**
     * Adds markers from an immutable snapshot. [onClick] receives the selected model.
     * For grouping by zoom, call [rememberMarkerClusters] with `onItemClick` before the map
     * and use [clusteredMarkers] here instead.
     *
     * @param T Type of an item in the collection.
     * @param items Current items. Supply a new list when data changes.
     * @param key Returns a stable String ID unique across the map. For numeric keys use a prefix
     *     such as `{ "stop:" + it.id }`. Avoid list indices if items can move.
     * @param position Returns the item's map coordinate.
     * @param anchor Fraction of each icon placed at its coordinate. Defaults to bottom center.
     * @param zIndex Returns a drawing priority for each item. Higher values draw on top.
     * @param contentDescription Returns a localized label for each item. Clickable items without text use [LocalMapStrings].
     * @param onClick Receives the selected item.
     * @param content Composable that draws an item. Defaults to the themed pin.
     */
    fun <T : Any> markers(
        items: List<T>,
        key: (T) -> String,
        position: (T) -> P,
        anchor: Offset = Offset(0.5f, 1f),
        zIndex: (T) -> Float = { 0f },
        contentDescription: (T) -> String? = { null },
        onClick: ((T) -> Unit)? = null,
        content: @Composable (T) -> Unit = { ThemedMapMarker() }
    )

    /**
     * Draws a line through existing coordinates. Fewer than two points hide it.
     * For an interactive line add `import dev.tilemap.polyline` and supply `onClick` to the
     * [extension][dev.tilemap.polyline]. Use [routeBounds] and [TileMapState.fitBounds] to frame it.
     *
     * @param id Stable, non-blank ID unique across the map.
     * @param points Ordered coordinates in the source space. Use a new list for updates.
     * @param color Stroke color, taken from the map style by default.
     * @param width Positive stroke width in density-independent pixels.
     * @param zIndex Drawing priority among lines. Higher values draw on top.
     */
    fun polyline(
        id: String,
        points: List<P>,
        color: Color = style.lineColor,
        width: Dp = style.lineWidth,
        zIndex: Float = 0f
    )
}
