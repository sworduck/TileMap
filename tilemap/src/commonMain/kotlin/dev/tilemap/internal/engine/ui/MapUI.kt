// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import dev.tilemap.internal.engine.ui.layout.ZoomPanRotate
import dev.tilemap.internal.engine.ui.layout.ZoomPanRotateConfig
import dev.tilemap.internal.engine.ui.markers.MarkerComposer
import dev.tilemap.internal.engine.ui.paths.PathComposer
import dev.tilemap.internal.engine.ui.state.MapState
import dev.tilemap.internal.engine.ui.view.TileCanvas

@Composable
internal fun MapUI(
    modifier: Modifier = Modifier,
    state: MapState,
    content: (@Composable () -> Unit)? = null,
    rasters: (@Composable () -> Unit)? = null,
    paths: (@Composable () -> Unit)? = null,
    imageSize: androidx.compose.ui.unit.IntSize? = null
) {
    val zoomPRState = state.zoomPanRotateState
    val markerState = state.markerRenderState
    val pathState = state.pathState

    val density = LocalDensity.current
    remember(density, state) {
        state.densityState.value = density
    }

    key(state) {
        ZoomPanRotate(
            modifier = modifier
                .clipToBounds()
                .background(state.mapBackground),
            config = object : ZoomPanRotateConfig {
                override val mouseWheelZoomFactor: Double
                    get() = state.zoomPanRotateState.mouseWheelZoomFactor
                override val isListeningForMouseWheel: Boolean
                    get() = state.zoomPanRotateState.isMouseWheelZoomEnabled
            },
            gestureListener = zoomPRState,
            layoutSizeChangeListener = zoomPRState,
        ) {
            TileCanvas(
                modifier = Modifier,
                zoomPRState = zoomPRState,
                visibleTilesResolver = state.visibleTilesResolver,
                tileSize = state.tileSize,
                imageSize = imageSize,
                fadeInDuration = state.tileCanvasState.fadeInDuration,
                colorFilterProvider = state.tileCanvasState.colorFilterProvider,
                frame = if (dev.tilemap.LocalTilePlaceholders.current != null) state.tileCanvasState.frame else null,
                tilesToRender = state.tileCanvasState.tilesToRender,
                isFilteringBitmap = state.isFilteringBitmap,
            )

            rasters?.invoke()

            MarkerComposer(
                modifier = Modifier.zIndex(1f),
                zoomPRState = zoomPRState,
                markerRenderState = markerState,
                mapState = state
            )

            if (paths != null) paths() else PathComposer(
                modifier = Modifier,
                zoomPRState = zoomPRState,
                pathState = pathState
            )

            content?.invoke()
        }
    }
}