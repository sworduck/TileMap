// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.core

import dev.tilemap.internal.engine.utils.generateId

internal data class Layer(
    val id: String,
    val tileStreamProvider: TileStreamProvider,
    val alpha: Float = 1f
)

internal sealed interface LayerPlacement
internal data object AboveAll : LayerPlacement
internal data object BelowAll : LayerPlacement
internal data class AboveLayer(val layerId: String) : LayerPlacement
internal data class BelowLayer(val layerId: String) : LayerPlacement

internal fun makeLayerId(): String = generateId()
