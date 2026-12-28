// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.utils

/**
 * Calculates a number between two numbers at a specific increment.
 */
internal fun lerp(a: Float, b: Float, t: Float): Float {
    return a + (b - a) * t
}

internal fun lerp(a: Double, b: Double, t: Double): Double {
    return a + (b - a) * t
}