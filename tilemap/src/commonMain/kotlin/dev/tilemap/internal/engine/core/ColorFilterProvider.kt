// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.core

import androidx.compose.ui.graphics.ColorFilter


/**
 * Provides a [ColorFilter] for a tile coordinate.
 */
internal fun interface ColorFilterProvider {
    /* Must not be a blocking call - should return immediately */
    fun getColorFilter(row: Int, col: Int, zoomLvl: Int): ColorFilter?
}