// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.state.markers.model

internal sealed interface MarkerType {
    data object Marker : MarkerType
    data object Callout : MarkerType
    data class Cluster(val clustererId: String, val markersData: List<MarkerData>) : MarkerType
}
