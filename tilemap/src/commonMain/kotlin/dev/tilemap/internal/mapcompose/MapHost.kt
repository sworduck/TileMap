package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tilemap.internal.camera.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import dev.tilemap.*
import dev.tilemap.internal.session.MapSession
import dev.tilemap.internal.scene.DesiredScene
import dev.tilemap.internal.scene.LineBatch
import dev.tilemap.internal.scene.LineSpec
import dev.tilemap.internal.scene.ShapeSpec
import dev.tilemap.internal.scene.RasterSpec
import dev.tilemap.internal.scene.MarkerInputs
import dev.tilemap.internal.scene.PickerLayer


@Composable
internal fun <P : Any> MapHost(
    source: TileSource<P>,
    loading: TileLoading,
    modifier: Modifier,
    state: TileMapState<P>,
    display: DisplayZoom,
    padding: PaddingValues,
    style: TileMapStyle,
    behavior: TileMapBehavior,
    onClick: ((P) -> Unit)?,
    onIdle: ((MapViewport<P>) -> Unit)?,
    onError: ((TileError) -> Unit)?,
    scene: DesiredScene,
    placeholders: TilePlaceholders?, gestureMode: TileGestureMode,
    onLongClick: ((P) -> Unit)?, onGestureStart: (() -> Unit)?,
    rasters: List<RasterSpec> = emptyList(),
    batch: LineBatch? = null,
    shapes: List<ShapeSpec> = emptyList(),
    picker: PickerLayer? = null,
    drawings: List<DrawScope.() -> Unit> = emptyList()
) {
    val space = source.space
    val direction = LocalLayoutDirection.current
    val insets = with(LocalDensity.current) {
        fun Dp.pixels(): Int {
            require(value.isFinite() && value >= 0) { "contentPadding must be finite and non-negative" }
            return roundToPx()
        }
        Insets(padding.calculateLeftPadding(direction).pixels(), padding.calculateTopPadding().pixels(),
            padding.calculateRightPadding(direction).pixels(), padding.calculateBottomPadding().pixels(), density)
    }
    val metrics = dev.tilemap.internal.LocalMapMetrics.current
    val virtualization = LocalMarkerVirtualization.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    Box(modifier.fillMaxSize().onSizeChanged { size = it }) {
        if (size.width > 0 && size.height > 0) {
            var retry by remember(space.id, space.grid, state, loading) { mutableIntStateOf(0) }
            key(space.id, space.grid, space.singleImageSize, state, loading, retry) {
                val scope = rememberCoroutineScope()
                var mounted by remember { mutableStateOf<MapSession<P>?>(null) }
                // Neither an abandoned composition nor a zero-size host may start a worker.
                DisposableEffect(Unit) {
                    val session = MapSession(state, source, onError, metrics)
                    session.open(Window(size, insets), loading, style, behavior, display, scope) { cause ->
                        if (retry != 0) throw IllegalStateException("TileMap scene recovery failed", cause)
                        retry++
                    }
                    mounted = session
                    onDispose { session.close() }
                }
                mounted?.let { session ->
                    SideEffect {
                        session.onLongClick = onLongClick
                        session.onGestureStart = onGestureStart
                        session.update(source, style, behavior, onClick, onIdle, onError, scene, virtualization, batch, shapes)
                    }
                    LaunchedEffect(session) { session.deliverErrors() }
                    CompositionLocalProvider(LocalMapStyle provides style, LocalMapBehavior provides behavior,
                        LocalTwoFinger provides (gestureMode == TileGestureMode.TwoFinger),
                        LocalTilePlaceholders provides placeholders,
                        LocalPendingTapHandler provides session.camera,
                        LocalGestureStart provides session::gestureStart) {
                        val staticBackground = !behavior.panEnabled && !behavior.zoomEnabled && (
                            onClick != null || onLongClick != null || shapes.any { it.click != null } ||
                                batch?.clickable == true ||
                                scene.values.any { it is LineSpec && it.click != null }
                            )
                        session.adapter.Content(display, insets, staticBackground, session.camera, batch, rasters = {
                            if (rasters.isNotEmpty() && state.isReady) {
                                RasterOverlays(session.adapter, space.grid, rasters)
                            }
                            if (shapes.isNotEmpty() && state.isReady) {
                                ShapeCanvas(shapes, space.grid, session.adapter.map.zoomPanRotateState, state)
                                ShapeInputs(shapes, session) { state.geometry }
                            }
                        }) {
                            if (drawings.isNotEmpty() && state.isReady) {
                                Canvas(Modifier.fillMaxSize().graphicsLayer { }) {
                                    for (draw in drawings) clipRect { draw() }
                                }
                            }
                            if (behavior.showTapFeedback) TapFeedback(state, style)
                            MarkerVisuals(session.adapter.map, space.grid, session.markers, session.router.drag)
                            MarkerInputs(session.router, behavior.panEnabled || behavior.zoomEnabled) { state.geometry }
                        }
                    }
                    // Keep the target in map-local coordinates, above all moving layers.
                    if (picker != null) picker(state, Window(size, insets))
                }
            }
            if (gestureMode is TileGestureMode.TapToActivate && !gestureMode.active) {
                Box(Modifier.matchParentSize().clickable(role = Role.Button) { gestureMode.active = true }
                    .semantics { contentDescription = gestureMode.label })
            }
        }
    }
}

// Observe preview and camera only in draw. The ring never intercepts input or covers markers.
@Composable
private fun <P : Any> TapFeedback(state: TileMapState<P>, style: TileMapStyle) {
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val tap = state.pendingTap ?: return@Canvas
        val center = state.pointToScreen(tap.position) ?: return@Canvas
        val color = style.markerColor
        val radius = 11.dp.toPx()
        drawCircle(color.copy(alpha = color.alpha * .22f), radius, center)
        drawCircle(androidx.compose.ui.graphics.Color.White, radius, center,
            style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
        drawCircle(color, radius, center, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    }
}
