package dev.tilemap

import androidx.compose.runtime.compositionLocalOf
import dev.tilemap.internal.scene.SceneBuilder
import kotlin.math.roundToLong

/**
 * Text for the built-in map UI. Override only the entries your application needs.
 * Supply a new instance through [LocalMapStrings] when the language changes.
 * Explicit arguments on a control or object take precedence.
 */
open class MapStrings {
    /** Fallback for an unnamed interactive marker. [number] is one-based within this scene. */
    open fun marker(number: Int): String = "Marker $number"
    /** Fallback for an unnamed interactive circle. [number] is one-based within this scene. */
    open fun circle(number: Int): String = "Circle $number"
    /** Fallback for an unnamed interactive polygon. [number] is one-based within this scene. */
    open fun polygon(number: Int): String = "Polygon $number"
    /** Accessibility label for a cluster of [count] items. */
    open fun cluster(count: Int): String = count.toString()
    /** Accessibility label for the user's location. */
    open val myLocation: String get() = "My location"
    /** Accessibility label for zooming in. */
    open val zoomIn: String get() = "Zoom in"
    /** Accessibility label for zooming out. */
    open val zoomOut: String get() = "Zoom out"
    /** Accessibility label for returning to a point once. */
    open val recenter: String get() = "Recenter"
    /** Accessibility label for resuming camera tracking. */
    open val resumeFollowing: String get() = "Resume following"
    /** Label for the tap-to-activate gesture mode. */
    open val activateMap: String get() = "Activate map"
    /** Text for confirming the location picker. */
    open val confirm: String get() = "Confirm"
    /** Text for dismissing the location picker. */
    open val cancel: String get() = "Cancel"
    /** Text for retrying failed tiles. */
    open val retry: String get() = "Retry"
    /** Message for a sanitized [error] in the built-in error banner. */
    open fun tileError(error: TileError): String = error.httpStatus?.let {
        if (it == 429) "HTTP 429. Try again later" else "HTTP $it"
    } ?: when (error.kind) {
        TileErrorKind.TIMEOUT -> "Tile request timed out"
        TileErrorKind.NETWORK -> if (error.retryable) "Check your connection and try again"
            else "Could not connect to the map source"
        TileErrorKind.HTTP_STATUS -> "Tile server error"
        TileErrorKind.RESPONSE_TOO_LARGE -> "Tile is too large"
        TileErrorKind.INVALID_IMAGE -> "Invalid tile image"
        TileErrorKind.PROVIDER -> "Tile source error"
    }
    /** Scale bar label for the distance in [meters]. */
    open fun distance(meters: Double): String = when {
        meters >= 1000 -> "${(meters / 1000).roundToLong()} km"
        meters >= 1 -> "${meters.roundToLong()} m"
        else -> "${(meters * 100).roundToLong()} cm"
    }
}

internal val defaultMapStrings = MapStrings()

/** Provide map labels to a subtree with Compose's CompositionLocalProvider. */
val LocalMapStrings = compositionLocalOf { defaultMapStrings }

internal val MapScope<*>.sceneStrings: MapStrings
    get() = (this as? SceneBuilder<*>)?.strings ?: defaultMapStrings
