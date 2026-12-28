// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.state.markers.model


internal sealed interface RenderingStrategy {
    data object Default : RenderingStrategy
    data class Clustering(val clustererId: String) : RenderingStrategy
    data class LazyLoading(val lazyLoaderId: String) : RenderingStrategy
}