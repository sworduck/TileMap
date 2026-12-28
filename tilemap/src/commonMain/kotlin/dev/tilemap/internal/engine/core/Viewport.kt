// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.core

import dev.tilemap.internal.engine.utils.AngleRad


/**
 * Denotes an area on the screen. Values are in pixels.
 */
internal data class Viewport(
    var left: Int = 0, var top: Int = 0, var right: Int = 0, var bottom: Int = 0,
    var angleRad: AngleRad = 0f
)