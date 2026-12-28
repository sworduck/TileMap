// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.markers

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.tilemap.internal.engine.api.referentialSnapshotFlow
import dev.tilemap.internal.engine.api.visibleArea
import dev.tilemap.internal.engine.ui.state.MapState
import dev.tilemap.internal.engine.ui.state.markers.MarkerRenderState
import dev.tilemap.internal.engine.ui.state.markers.model.MarkerData
import dev.tilemap.internal.engine.ui.state.markers.model.RenderingStrategy
import dev.tilemap.internal.engine.utils.contains
import dev.tilemap.internal.engine.utils.map
import dev.tilemap.internal.engine.utils.throttle

internal class LazyLoader(
    private val id: String,
    private val mapState: MapState,
    private val markerRenderState: MarkerRenderState,
    markersDataFlow: MutableStateFlow<List<MarkerData>>,
    private val padding: Dp,
    scope: CoroutineScope
) {
    private val referentialSnapshotFlow = mapState.referentialSnapshotFlow()
    private val job: Job

    /* Create a derived state flow from the original unique source of truth */
    private val markers = markersDataFlow.map(scope) {
        it.filter { markerData ->
            (markerData.renderingStrategy is RenderingStrategy.LazyLoading)
                    && markerData.renderingStrategy.lazyLoaderId == id
        }
    }

    init {
        job = scope.launch {
            // The density might change at runtime (on desktop when switching screen)
            mapState.densityState.collectLatest { density ->
                if (density == null) return@collectLatest
                val padding = with(density) {
                    padding.toPx()
                }.toInt()

                markers.throttle(100).collectLatest {
                    referentialSnapshotFlow.throttle(100).collectLatest {
                        val visibleArea = mapState.visibleArea(IntOffset(padding, padding))

                        /* Get the list of lazy loaded markers */
                        val markersOnMap =
                            markerRenderState.getLazyLoadedMarkers().filter { markerData ->
                                (markerData.renderingStrategy is RenderingStrategy.LazyLoading)
                                        && markerData.renderingStrategy.lazyLoaderId == id
                            }

                        val visibleMarkers = withContext(Dispatchers.Default) {
                            markers.value.filter { dataSnapshot ->
                                visibleArea.contains(dataSnapshot.x, dataSnapshot.y)
                            }
                        }

                        render(markersOnMap, visibleMarkers)
                    }
                }
            }
        }
    }

    private fun render(
        markersOnMap: List<MarkerData>,
        markers: List<MarkerData>
    ) {
        val markersById = markers.associateByTo(mutableMapOf()) { it.uuid }
        val markerIds = mutableListOf<String>()

        markersOnMap.forEach { markerData ->
            markerIds.add(markerData.uuid)
            val inMemory = markersById[markerData.uuid]
            if (inMemory == null) {
                markerRenderState.removeLazyLoadedMarker(markerData.id)
            } else {
                if (inMemory.x != markerData.x || inMemory.y != markerData.y) {
                    mapState.markerState.moveMarkerTo(markerData, inMemory.x, inMemory.y)
                }
            }
        }

        markersById.entries.forEach {
            if (it.key !in markerIds) {
                markerRenderState.addLazyLoadedMarker(it.value)
            }
        }
    }

    fun cancel(removeManaged: Boolean) {
        job.cancel()
        if (removeManaged) {
            markerRenderState.removeAllLazyLoadedMarkers(id)
        }
    }
}