package dev.tilemap

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tilemap.internal.scene.*

/** Which part of a clickable shape accepts taps. Passive shapes always pass through. */
enum class ShapeHitArea {
    /** Includes the inside even with transparent fill. Polygon holes are excluded. */
    FillAndStroke,
    /** Only the outer and inner outlines, expanded by the configured tolerance. */
    Stroke
}

/**
 * Draws a spherical distance circle on [WebMercatorSpace]. The boundary is sampled in
 * geographic coordinates and clipped to this world. The map does not wrap at ±180°.
 * Import `dev.tilemap.circle`.
 *
 * @param id Stable non-blank identifier unique across the entire map.
 * @param center Geographic center within the visible Mercator latitude range.
 * @param radiusMeters Positive distance in meters on a sphere of radius 6,378,137 m.
 *     Circles that reach either pole are unsupported.
 * @param fillColor Interior color. Use [Color.Transparent] for an outline only.
 * @param strokeColor Outline color, inherited from the map style by default.
 * @param strokeWidth Outline width in dp. Zero hides the outline.
 * @param zIndex Higher values paint on top and receive taps first.
 *     For ties, the last declaration wins. Markers and lines are above all shapes.
 * @param hitArea Select the entire region or only its boundary.
 * @param hitTolerance Extra distance in dp around the outline for a tap.
 * @param contentDescription Localized accessibility label. When clickable, missing or blank text uses [LocalMapStrings].
 * @param onClick Receives the tapped map coordinate. Accessibility activation supplies
 *     a representative point on the shape. Omit to pass taps through to the next object.
 */
fun MapScope<GeoPoint>.circle(
    id: String,
    center: GeoPoint,
    radiusMeters: Double,
    fillColor: Color = style.lineColor.copy(alpha = style.lineColor.alpha * 0.2f),
    strokeColor: Color = style.lineColor,
    strokeWidth: Dp = style.lineWidth,
    zIndex: Float = 0f,
    hitArea: ShapeHitArea = ShapeHitArea.FillAndStroke,
    hitTolerance: Dp = 0.dp,
    contentDescription: String? = null,
    onClick: ((GeoPoint) -> Unit)? = null
) {
    shape(id, MeterCircle(center, radiusMeters),
        ShapePaint(fillColor, strokeColor, strokeWidth, zIndex, hitArea, hitTolerance),
        contentDescription, onClick)
}

/**
 * Draws a circle on a [PixelSpace] image or floor plan. Import `dev.tilemap.circle`.
 * The radius scales with the map while the stroke stays the same width on screen.
 *
 * @param id Stable non-blank identifier unique across the entire map.
 * @param center Position on the full-resolution image.
 * @param radiusPx Positive radius in pixels of the full-resolution image.
 * @param fillColor Interior color. Use [Color.Transparent] for an outline only.
 * @param strokeColor Outline color, inherited from the map style by default.
 * @param strokeWidth Outline width in dp. Zero hides the outline.
 * @param zIndex Higher values paint on top and receive taps first.
 *     For ties, the last declaration wins. Markers and lines are above all shapes.
 * @param hitArea Select the entire region or only its boundary.
 * @param hitTolerance Extra distance in dp around the outline for a tap.
 * @param contentDescription Localized accessibility label. When clickable, missing or blank text uses [LocalMapStrings].
 * @param onClick Receives the tapped map coordinate. Accessibility activation supplies
 *     a representative point on the shape. Omit to pass taps through to the next object.
 */
fun MapScope<PixelPoint>.circle(
    id: String,
    center: PixelPoint,
    radiusPx: Double,
    fillColor: Color = style.lineColor.copy(alpha = style.lineColor.alpha * 0.2f),
    strokeColor: Color = style.lineColor,
    strokeWidth: Dp = style.lineWidth,
    zIndex: Float = 0f,
    hitArea: ShapeHitArea = ShapeHitArea.FillAndStroke,
    hitTolerance: Dp = 0.dp,
    contentDescription: String? = null,
    onClick: ((PixelPoint) -> Unit)? = null
) {
    shape(id, ImageCircle(center, radiusPx),
        ShapePaint(fillColor, strokeColor, strokeWidth, zIndex, hitArea, hitTolerance),
        contentDescription, onClick)
}

/**
 * Draws a closed polygon with optional holes. Import `dev.tilemap.polygon`.
 * Edges are straight in the map projection. Both winding directions work. Use simple
 * rings and split Web Mercator polygons at the antimeridian before passing them in.
 *
 * @param P Coordinate type shared by the source and all rings.
 * @param id Stable non-blank identifier unique across the entire map.
 * @param points Outer ring in vertex order. Closing the ring is optional. A draft with
 *     fewer than three distinct vertices is hidden. Use a new list when points change.
 * @param holes Disjoint simple rings strictly inside the outer ring, each with at least
 *     three distinct vertices. The fill uses the even-odd rule.
 * @param fillColor Interior color. Use [Color.Transparent] for an outline only.
 * @param strokeColor Outline color, inherited from the map style by default.
 * @param strokeWidth Outline width in dp. Zero hides the outline.
 * @param zIndex Higher values paint on top and receive taps first.
 *     For ties, the last declaration wins. Markers and lines are above all shapes.
 * @param hitArea Select the entire region or only its boundary.
 * @param hitTolerance Extra distance in dp around the outline for a tap.
 * @param contentDescription Localized accessibility label. When clickable, missing or blank text uses [LocalMapStrings].
 * @param onClick Receives the tapped map coordinate. Accessibility activation supplies
 *     a representative point on the shape. Omit to pass taps through to the next object.
 */
fun <P : Any> MapScope<P>.polygon(
    id: String,
    points: List<P>,
    holes: List<List<P>> = emptyList(),
    fillColor: Color = style.lineColor.copy(alpha = style.lineColor.alpha * 0.2f),
    strokeColor: Color = style.lineColor,
    strokeWidth: Dp = style.lineWidth,
    zIndex: Float = 0f,
    hitArea: ShapeHitArea = ShapeHitArea.FillAndStroke,
    hitTolerance: Dp = 0.dp,
    contentDescription: String? = null,
    onClick: ((P) -> Unit)? = null
) {
    shape(id, PolygonInput(points.snapshot(), holes.map { it.snapshot() }),
        ShapePaint(fillColor, strokeColor, strokeWidth, zIndex, hitArea, hitTolerance),
        contentDescription, onClick)
}

/**
 * A temporary edit of one polygon vertex. Indices refer to open rings (no closing copy).
 *
 * @param index Zero-based vertex index. For insertion, the new point goes before this index.
 *     Use the ring size to insert on the closing edge.
 * @param position Proposed coordinate in the map space.
 * @param ring Zero for the outer boundary, one for the first hole, and so on.
 * @param insert Insert a new point instead of replacing a vertex.
 * @param fillColor Temporary fill override, or null to use the polygon fill.
 */
class PolygonVertexPreview<P : Any>(
    val index: Int,
    val position: P,
    val ring: Int = 0,
    val insert: Boolean = false,
    val fillColor: Color? = null
) {
    init {
        require(index >= 0 && ring >= 0) { "Negative polygon preview index" }
        require(fillColor == null || fillColor.isSpecified) { "Use Color.Transparent to hide the preview fill" }
    }
}

/**
 * Draw a passive polygon with a draw-time fill preview. The original outline stays in place.
 * Only the proposed point is projected again when the preview changes. Like [polygon], this
 * requires valid rings. The caller handles validation, interaction and any moving edges.
 *
 * @param id Stable non-blank identifier unique across the entire map.
 * @param points Accepted outer boundary. Use a new list when the geometry changes.
 * @param holes Accepted inner rings in the same order as the preview ring indices.
 * @param fillColor Normal fill, also used for previews without a color override.
 * @param strokeColor Outline color for accepted rings.
 * @param strokeWidth Outline width in dp. Zero hides the outline.
 * @param zIndex Drawing order among shapes, below lines and markers.
 * @param preview Read snapshot state here. Return null for the accepted fill, including
 *     invalid or canceled edits. Do not update state from the drawing callback.
 */
fun <P : Any> MapScope<P>.polygonWithPreview(
    id: String,
    points: List<P>,
    holes: List<List<P>> = emptyList(),
    fillColor: Color = style.lineColor.copy(alpha = style.lineColor.alpha * 0.2f),
    strokeColor: Color = style.lineColor,
    strokeWidth: Dp = style.lineWidth,
    zIndex: Float = 0f,
    preview: () -> PolygonVertexPreview<P>?
) {
    shape(id, PolygonInput(points.snapshot(), holes.map { it.snapshot() }),
        ShapePaint(fillColor, strokeColor, strokeWidth, zIndex, ShapeHitArea.FillAndStroke, 0.dp),
        null, null, preview)
}

private fun <T> List<T>.snapshot(): List<T> =
    if (this is androidx.compose.runtime.snapshots.SnapshotStateList<T>) toList() else this

private fun <P : Any> MapScope<P>.shape(
    id: String, input: ShapeInput<P>, paint: ShapePaint, label: String?, onClick: ((P) -> Unit)?,
    preview: (() -> PolygonVertexPreview<P>?)? = null
) {
    @Suppress("UNCHECKED_CAST")
    val host = this as? ShapeHost<P> ?: error("Use circle and polygon inside TileMap")
    host.addShape(id, input, paint, label, onClick, preview)
}
