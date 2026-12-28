// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.state.markers.model

internal sealed interface ClusterClickBehavior
internal data object Default : ClusterClickBehavior
internal data class Custom(
    val withDefaultBehavior: Boolean = false,
    val onClick: (ClusterInfo) -> Unit
) : ClusterClickBehavior

internal data object None : ClusterClickBehavior

internal data class ClusterInfo(val x: Double, val y: Double, val markers: List<MarkerData>)