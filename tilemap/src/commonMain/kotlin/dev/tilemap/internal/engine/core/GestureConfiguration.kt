// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.core


/**
 * Configuration of various gestures.
 * On Android, scroll fling friction is controlled by ViewConfiguration.getScrollFriction.
 */
internal class GestureConfiguration {
    /**
     * The friction multiplier of the zoom fling, indicating how quickly the animation should stop.
     * This should be greater than 0, with a default value of 1.5f. Minimum allowed value is 0.5f.
     */
    var flingZoomFriction: Float = 1.5f
        set(value) {
            field = value.coerceAtLeast(0.5f)
        }
}