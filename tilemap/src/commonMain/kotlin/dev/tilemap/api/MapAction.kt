package dev.tilemap

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A complete action for one map object. Supply a localized, non-blank [label] and
 * [onClick] together. Markers report their position, shapes report the tapped point
 * or a representative point for accessibility activation. Blank labels use [LocalMapStrings].
 * Omit the action for passive objects.
 */
class MapAction<T : Any>(val label: String, val onClick: (T) -> Unit)

/** Provide a localized non-blank [label] for each item and the [onClick] receiving that item. */
class MapItemAction<T : Any>(val label: (T) -> String, val onClick: (T) -> Unit)

/**
 * Draw a marker with a required accessible [action]. Keep [id] unique across all layers.
 * [position] is passed to the action. [anchor] is relative to the [content] icon.
 * Higher [zIndex] values win overlaps.
 */
fun <P : Any> MapScope<P>.marker(
    id: String,
    position: P,
    action: MapAction<P>,
    anchor: Offset = Offset(0.5f, 1f),
    zIndex: Float = 0f,
    content: @Composable () -> Unit = { ThemedMapMarker() }
) = marker(id, position, anchor, zIndex, action.label, { action.onClick(position) }, content)

/**
 * Draw [items] with per-item labels and a shared [action]. [key] returns a stable map-wide ID.
 * [position] gives the coordinates. [anchor] is relative to the [content] icon.
 * Higher [zIndex] values win overlaps.
 */
fun <P : Any, T : Any> MapScope<P>.markers(
    items: List<T>,
    key: (T) -> String,
    position: (T) -> P,
    action: MapItemAction<T>,
    anchor: Offset = Offset(0.5f, 1f),
    zIndex: (T) -> Float = { 0f },
    content: @Composable (T) -> Unit = { ThemedMapMarker() }
) = markers(items, key, position, anchor, zIndex, action.label, action.onClick, content)

/**
 * Optional overrides for accessible circle and polygon actions. Null paint values inherit the map theme.
 *
 * @property fillColor Interior paint. Use [Color.Transparent] to display only the outline.
 * @property strokeColor Outline paint.
 * @property strokeWidth Outline width in dp. Zero hides the outline.
 * @property zIndex Higher shapes are drawn and picked above lower shapes.
 * @property hitArea Include the fill or only the outlines.
 * @property hitTolerance Extra distance around outlines for picking.
 */
class ShapeStyle(
    val fillColor: Color? = null,
    val strokeColor: Color? = null,
    val strokeWidth: Dp? = null,
    val zIndex: Float = 0f,
    val hitArea: ShapeHitArea = ShapeHitArea.FillAndStroke,
    val hitTolerance: Dp = 0.dp
)

private val defaultShapeStyle = ShapeStyle()

/**
 * Geographic circle with unique [id], [center] and positive [radiusMeters].
 * [action] supplies the label and tap handler. [appearance] overrides theme and picking defaults.
 */
fun MapScope<GeoPoint>.circle(
    id: String, center: GeoPoint, radiusMeters: Double, action: MapAction<GeoPoint>,
    appearance: ShapeStyle = defaultShapeStyle
) = circle(id, center, radiusMeters, appearance.fillColor ?: style.lineColor.copy(alpha = style.lineColor.alpha * 0.2f),
    appearance.strokeColor ?: style.lineColor, appearance.strokeWidth ?: style.lineWidth,
    appearance.zIndex, appearance.hitArea, appearance.hitTolerance, action.label, action.onClick)

/**
 * Plan circle with unique [id], [center] and positive [radiusPx] in source pixels.
 * [action] supplies the label and tap handler. [appearance] overrides theme and picking defaults.
 */
fun MapScope<PixelPoint>.circle(
    id: String, center: PixelPoint, radiusPx: Double, action: MapAction<PixelPoint>,
    appearance: ShapeStyle = defaultShapeStyle
) = circle(id, center, radiusPx, appearance.fillColor ?: style.lineColor.copy(alpha = style.lineColor.alpha * 0.2f),
    appearance.strokeColor ?: style.lineColor, appearance.strokeWidth ?: style.lineWidth,
    appearance.zIndex, appearance.hitArea, appearance.hitTolerance, action.label, action.onClick)

/**
 * Polygon with unique [id], exterior [points] and optional [holes].
 * [action] supplies the label and tap handler. [appearance] overrides theme and picking defaults.
 */
fun <P : Any> MapScope<P>.polygon(
    id: String, points: List<P>, action: MapAction<P>, holes: List<List<P>> = emptyList(),
    appearance: ShapeStyle = defaultShapeStyle
) = polygon(id, points, holes, appearance.fillColor ?: style.lineColor.copy(alpha = style.lineColor.alpha * 0.2f),
    appearance.strokeColor ?: style.lineColor, appearance.strokeWidth ?: style.lineWidth,
    appearance.zIndex, appearance.hitArea, appearance.hitTolerance, action.label, action.onClick)
