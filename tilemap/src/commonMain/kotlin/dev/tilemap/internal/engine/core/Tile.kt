// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.core

import dev.tilemap.TileError
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

/**
 * A [Tile] is defined by its coordinates in the "pyramid". A [Tile] is sub-sampled when the
 * scale becomes lower than the scale of the lowest level. To reflect that, there is [subSample]
 * property which is a positive integer (can be 0). When [subSample] equals 0, the [bitmap] of the
 * tile is full scale. When [subSample] equals 1, the [bitmap] is sub-sampled and its size is half
 * the original bitmap (the one at the lowest level), and so on.
 */
internal data class Tile(
    val zoom: Int,
    val row: Int,
    val col: Int,
    val subSample: Int,
    val layerIds: List<String>,
    val opacities: List<Float>
) {
    var error: TileError? = null
    val failed: Boolean get() = error != null

    @Volatile
    var bitmap: ImageBitmap? = null   // write on main-thread only

    var alpha: Float by mutableFloatStateOf(0f)

    @Volatile
    var overlaps: Tile? = null

    @Volatile
    var markedForSweep = false   // write on main-thread only

    var phases: IntRange? by mutableStateOf(null)

    @Volatile
    var timeMark: TimeSource.Monotonic.ValueTimeMark? = null

    var lastAlphaTickNanos: Long = NO_ALPHA_TICK  // read and write on main thread only
}

internal const val NO_ALPHA_TICK = -1L

internal data class TileSpec(val zoom: Int, val row: Int, val col: Int, val subSample: Int = 0)

internal fun Tile.spaceKey(): SpaceKey {
    return "row=$row,col=$col,zoom=$zoom"
}

internal typealias SpaceKey = String
