package dev.tilemap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tilemap.internal.scene.SceneBuilder
import kotlin.math.PI
import kotlin.math.abs

/**
 * One geographic fix. The application controls freshness and permission to display it.
 * This value never requests a location or moves the camera.
 *
 * @property position Geographic position in degrees.
 * @property accuracyMeters Horizontal uncertainty radius in meters, or null if unknown.
 * @property bearingDegrees Reliable direction of travel clockwise from true north in [0, 360).
 *     Use null if unknown. Zero means north.
 * @property timeMillis UTC time of the fix in milliseconds since the Unix epoch, if available.
 */
@Immutable
data class UserLocation(
    val position: GeoPoint,
    val accuracyMeters: Double? = null,
    val bearingDegrees: Double? = null,
    val timeMillis: Long? = null
) {
    init {
        require(accuracyMeters == null || accuracyMeters.isFinite() && accuracyMeters >= 0.0) {
            "Expected a finite non-negative horizontal accuracy"
        }
        require(bearingDegrees == null || bearingDegrees >= 0.0 && bearingDegrees < 360.0) {
            "Expected a bearing in [0, 360)"
        }
    }
}

/**
 * Colors and visibility of the default location indicator.
 *
 * @property color Center and direction arrow color.
 * @property outlineColor Contrasting rim around the dot and arrow.
 * @property showBearing Draw a direction arrow when a bearing is available.
 * @property showAccuracy Draw a passive geographic circle for a known positive accuracy.
 * @property accuracyFillColor Interior of the accuracy circle.
 * @property accuracyStrokeColor Outline of the accuracy circle.
 * @property accuracyStrokeWidth Outline width in dp, or zero for no outline.
 * @property accuracyZIndex Paint order among shapes. Lines and markers draw above shapes.
 */
@Immutable
data class UserLocationStyle(
    val color: Color = Color(0xFF1565E0),
    val outlineColor: Color = Color.White,
    val showBearing: Boolean = true,
    val showAccuracy: Boolean = true,
    val accuracyFillColor: Color = color.copy(alpha = color.alpha * 0.15f),
    val accuracyStrokeColor: Color = color.copy(alpha = color.alpha * 0.55f),
    val accuracyStrokeWidth: Dp = 1.dp,
    val accuracyZIndex: Float = 0f
) {
    init {
        require(color.isSpecified && outlineColor.isSpecified &&
            accuracyFillColor.isSpecified && accuracyStrokeColor.isSpecified) { "Specify location colors" }
        require(accuracyStrokeWidth.value.isFinite() && accuracyStrokeWidth.value >= 0f)
        require(accuracyZIndex.isFinite())
    }
}

private val defaultLocationStyle = UserLocationStyle()

/**
 * Shows a position independently of marker clustering. Null removes the marker and circle.
 * The optional accuracy disk uses [WebMercatorSpace] and is omitted outside its domain or
 * when it would reach a pole. The default arrow assumes a north-up map.
 * Use [MapCenterButton] to recenter once or [MapFollowEffect] to follow [UserLocation.position].
 *
 * @param location Latest fix supplied by the application, or null when unavailable.
 * @param id Stable marker identifier. The optional disk uses this ID followed by "/accuracy".
 * @param style Appearance and visibility of the default dot, bearing and accuracy disk.
 * @param zIndex Priority among markers. Higher values appear on top.
 * @param anchor Fraction of the marker content placed at the fix. Defaults to the center.
 * @param contentDescription Localized marker label. When clickable, missing or blank text uses [LocalMapStrings].
 * @param onClick Optional action receiving the current fix. The disk passes taps through.
 * @param content Optional custom Compose marker. The accuracy disk remains independent.
 */
fun MapScope<GeoPoint>.userLocation(
    location: UserLocation?,
    id: String = "tilemap/user-location",
    style: UserLocationStyle = defaultLocationStyle,
    zIndex: Float = 1000f,
    anchor: Offset = Offset(0.5f, 0.5f),
    contentDescription: String? = sceneStrings.myLocation,
    onClick: ((UserLocation) -> Unit)? = null,
    content: (@Composable (UserLocation) -> Unit)? = null
) {
    if (location == null) return
    val radius = location.accuracyMeters
    val latitude = abs(location.position.latitude)
    if (style.showAccuracy && radius != null && radius > 0.0 &&
        (this as? SceneBuilder<*>)?.isMercator == true && latitude <= MAX_LATITUDE &&
        radius / 6378137.0 + latitude * PI / 180.0 < PI / 2
    ) {
        circle("$id/accuracy", location.position, radius, style.accuracyFillColor,
            style.accuracyStrokeColor, style.accuracyStrokeWidth, style.accuracyZIndex)
    }
    val label = if (onClick != null && contentDescription.isNullOrBlank()) {
        sceneStrings.myLocation.ifBlank { defaultMapStrings.myLocation }
    } else contentDescription
    marker(id, location.position, anchor, zIndex, label,
        onClick?.let { click -> { click(location) } }) {
        if (content != null) content(location)
        else LocationDot(location.bearingDegrees, style)
    }
}

@Composable
private fun LocationDot(bearing: Double?, style: UserLocationStyle) {
    Canvas(Modifier.size(48.dp)) {
        val unit = size.minDimension / 48f
        if (bearing != null && style.showBearing) {
            rotate(bearing.toFloat()) {
                fun arrow(tip: Float, wing: Float) = Path().apply {
                    moveTo(center.x, center.y - tip * unit)
                    lineTo(center.x + wing * unit, center.y - 5f * unit)
                    lineTo(center.x - wing * unit, center.y - 5f * unit)
                    close()
                }
                drawPath(arrow(23f, 10f), style.outlineColor)
                drawPath(arrow(19f, 7.5f), style.color)
            }
        }
        drawCircle(Color.Black.copy(alpha = 0.18f), 10.5f * unit)
        drawCircle(style.outlineColor, 9.5f * unit)
        drawCircle(style.color, 7f * unit)
    }
}
