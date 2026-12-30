package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.layout.fillMaxSize
import dev.tilemap.internal.engine.ui.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import dev.tilemap.internal.camera.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import dev.tilemap.*
import dev.tilemap.internal.engine.api.*
import dev.tilemap.internal.engine.ui.MapUI
import dev.tilemap.internal.engine.ui.layout.Forced
import dev.tilemap.internal.engine.ui.state.MapState
import dev.tilemap.internal.scene.LineBatch

/** UI-thread operations on one engine. No engine type crosses the module's API boundary. */
internal class MapComposeAdapter(
    private val grid: TileGrid,
    loading: TileLoading,
    center: UnitPoint,
    initialScale: Double,
    minimum: Double,
    private val imageSize: IntSize? = null
) {
    val budget = TileBudget(loading.parallelism)
    val map = MapState(grid.levelCount, grid.widthPx, grid.heightPx, grid.tileSize, loading.parallelism) {
        minimumScaleMode(Forced(minimum))
        maxScale(1.0)
        scale(initialScale)
        scroll(center.x, center.y)
    }
    init { map.visibleTilesResolver.order = loading.order }
    private var layerId by mutableStateOf<String?>(null)
    // The render dispatcher publishes an immutable snapshot. Read it directly: a derived cache
    // can retain an initial empty value across a concurrent first frame on a warm source.
    val loadState: TileLoadState
        get() {
            val frame = map.tileCanvasState.frame
            return if (frame.layer != null && frame.layer == layerId) frame.state else TileLoadState()
        }
    fun retryFailedTiles(predicate: (TileError) -> Boolean) {
        val id = layerId ?: return
        val frame = map.tileCanvasState.frame
        if (frame.layer == id) map.tileCanvasState.retryFailedTiles(id, frame.failures.filter(predicate))
    }

    private var style: TileMapStyle? = null
    private var behavior: TileMapBehavior? = null

    fun install(provider: TileProviderAdapter) {
        val old = layerId
        layerId = if (old == null) map.addLayer(provider)
        else map.replaceLayer(old, provider) ?: map.buildLayers { addLayer(provider) }.single()
    }

    fun configure(nextStyle: TileMapStyle, nextBehavior: TileMapBehavior) {
        if (style?.background != nextStyle.background) map.setMapBackground(nextStyle.background)
        if (style?.fadeInMillis != nextStyle.fadeInMillis) map.setFadeInDuration(nextStyle.fadeInMillis)
        if (style?.filterTiles != nextStyle.filterTiles) map.setBitmapFilteringEnabled(nextStyle.filterTiles)
        style = nextStyle
        if (behavior == null) map.disableRotation()
        if (behavior?.panEnabled != nextBehavior.panEnabled) {
            if (nextBehavior.panEnabled) map.enableScrolling() else map.disableScrolling()
        }
        if (behavior?.zoomEnabled != nextBehavior.zoomEnabled) {
            if (nextBehavior.zoomEnabled) map.enableZooming() else map.disableZooming()
        }
        if (behavior?.wheelZoomEnabled != nextBehavior.wheelZoomEnabled ||
            behavior?.zoomEnabled != nextBehavior.zoomEnabled) {
            if (nextBehavior.zoomEnabled && nextBehavior.wheelZoomEnabled) map.enableMouseWheelZoom()
            else map.disableMouseWheelZoom()
        }
        behavior = nextBehavior
    }

    @Composable
    fun Content(display: DisplayZoom, insets: Insets, static: Boolean, camera: CameraController<*>,
                batch: LineBatch?, rasters: @Composable () -> Unit, overlay: @Composable () -> Unit) {
        var size by remember { mutableStateOf(IntSize.Zero) }
        val input = if (static) Modifier.pointerInput(camera) {
            detectTapGestures(
                onTap = camera::staticTap, onLongPress = camera::staticHold,
                onDoubleTapZoom = { _, _ -> }, onDoubleTapZoomFling = { _, _ -> }
            )
        } else Modifier
        MapUI(Modifier.fillMaxSize().onSizeChanged {
            camera.measure(it)
            size = it
        }.then(input), map, overlay, rasters, imageSize = imageSize, paths = if (batch == null) null else {
            { BatchCanvas(batch, grid, map.zoomPanRotateState) }
        })
        if (size.width > 0 && size.height > 0) {
            val frame = Window(size, insets)
            LaunchedEffect(camera, frame, display.min) { camera.observe(frame, display) }
        }
    }

    fun shutdown() = map.shutdown()
}
