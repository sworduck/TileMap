// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
@file:Suppress("unused")

package dev.tilemap.internal.engine.api

import androidx.compose.ui.platform.ViewConfiguration
import dev.tilemap.internal.engine.ui.state.DoubleTapCbData
import dev.tilemap.internal.engine.ui.state.MapState


/**
 * Enable rotation by user gestures.
 */
internal fun MapState.enableRotation() {
    zoomPanRotateState.isRotationEnabled = true
}

/**
 * Enable scrolling by user gestures. This is enabled by default.
 */
internal fun MapState.enableScrolling() {
    zoomPanRotateState.isScrollingEnabled = true
}

/**
 * Enable zooming by user gestures. This is enabled by default.
 */
internal fun MapState.enableZooming() {
    zoomPanRotateState.isZoomingEnabled = true
}

/**
 * Discard rotation gestures. The map can still be programmatically rotated using APIs such as
 * [rotateTo] or [rotation].
 */
internal fun MapState.disableRotation() {
    zoomPanRotateState.isRotationEnabled = false
}

/**
 * Discard scrolling gestures. The map can still be programmatically scrolled using APIs such as
 * [scrollTo] or [snapScrollTo].
 */
internal fun MapState.disableScrolling() {
    zoomPanRotateState.isScrollingEnabled = false
}

/**
 * Discard zooming gestures. The map can still be programmatically zoomed using [scale].
 */
internal fun MapState.disableZooming() {
    zoomPanRotateState.isZoomingEnabled = false
}

/**
 * Disable gesture detection. The map view can still be transformed programmatically.
 */
internal fun MapState.disableGestures() {
    with (zoomPanRotateState) {
        isRotationEnabled = false
        isScrollingEnabled = false
        isZoomingEnabled = false
    }
}

/**
 * Enables fling scale animation after a pinch to zoom gesture. Enabled by default.
 */
internal fun MapState.enableFlingZoom() {
    zoomPanRotateState.isFlingZoomEnabled = true
}

/**
 * Disables fling scale animation after a pinch to zoom gesture.
 */
internal fun MapState.disableFlingZoom() {
    zoomPanRotateState.isFlingZoomEnabled = false
}

/**
 * Enables mouse wheel zoom. Enabled by default.
 */
internal fun MapState.enableMouseWheelZoom() {
    zoomPanRotateState.isMouseWheelZoomEnabled = true
}

/**
 * Disables mouse wheel zoom/
 */
internal fun MapState.disableMouseWheelZoom() {
    zoomPanRotateState.isMouseWheelZoomEnabled = false
}

/**
 * Set the mouse wheel sensitivity.
 * Each mouse wheel tick multiplies or divides the current scale by the provided [factor].
 * This should be greater than 1.0, with a default value of 2.0
 */
internal fun MapState.setMouseWheelZoomFactor(factor: Double) {
    zoomPanRotateState.mouseWheelZoomFactor = factor
}

/**
 * Registers a tap callback for tap gestures. The callback is invoked with the relative coordinates
 * of the tapped point on the map.
 * Note: the tap gesture is detected only after the [ViewConfiguration.doubleTapMinTimeMillis] has
 * passed, because the layout's gesture detector also detects double-tap gestures.
 */
internal fun MapState.onTap(tapCb: (x: Double, y: Double) -> Unit) {
    this.tapCb = tapCb
}

/**
 * Registers a double-tap callback. The callback is invoked with the relative coordinates
 * of the tapped point on the map.
 *
 * The default behavior doubles the current scale, using an animation.
 */
internal fun MapState.onDoubleTap(withDefaultBehavior: Boolean, doubleTapCb: (x: Double, y: Double) -> Unit) {
    this.doubleTapCbData = DoubleTapCbData(withDefaultBehavior, doubleTapCb)
}

/**
 * Registers a callback for long press gestures. The callback is invoked with the relative coordinates
 * of the pressed point on the map.
 */
internal fun MapState.onLongPress(longPressCb: (x: Double, y: Double) -> Unit) {
    this.longPressCb = longPressCb
}

/**
 * Registers a callback for touch down event.
 */
internal fun MapState.onTouchDown(cb: () -> Unit) {
    touchDownCb = cb
}