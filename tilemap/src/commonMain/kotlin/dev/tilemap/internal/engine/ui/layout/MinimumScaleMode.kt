// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.layout

internal sealed class MinimumScaleMode

/**
 * Limit the minimum scale to no less than what would be required to fit inside the container.
 * This is the default mode.
 */
internal data object Fit : MinimumScaleMode()

/**
 * Limit the minimum scale to no less than what would be required to fill the container.
 */
internal data object Fill : MinimumScaleMode()

/**
 * Force a specific minimum scale.
 */
internal data class Forced(val scale: Double) : MinimumScaleMode()