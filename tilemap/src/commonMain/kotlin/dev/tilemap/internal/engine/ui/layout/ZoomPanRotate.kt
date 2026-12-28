// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.layout

import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import dev.tilemap.internal.engine.ui.gestures.detectMouseWheelGesture
import dev.tilemap.internal.engine.ui.gestures.detectTransformGestures
import dev.tilemap.internal.engine.ui.gestures.detectTapGestures

@Composable
internal fun ZoomPanRotate(
    modifier: Modifier = Modifier,
    gestureListener: GestureListener,
    layoutSizeChangeListener: LayoutSizeChangeListener,
    config: ZoomPanRotateConfig,
    content: @Composable () -> Unit
) {
    val twoFinger = dev.tilemap.LocalTwoFinger.current
    val behavior = dev.tilemap.LocalMapBehavior.current
    val handler = dev.tilemap.LocalPendingTapHandler.current
    val doubleTap = behavior.zoomEnabled && behavior.tapMode != dev.tilemap.TileTapMode.Immediate
    val start = androidx.compose.runtime.rememberUpdatedState(dev.tilemap.LocalGestureStart.current)
    val scope = rememberCoroutineScope()
    val flingSpec = rememberSplineBasedDecay<Offset>()

    Layout(
        content = content,
        modifier
            .pointerInput(gestureListener.isListeningForGestures(), twoFinger) {
                if (!gestureListener.isListeningForGestures()) return@pointerInput
                detectTransformGestures(
                    twoFinger = twoFinger, onStart = { start.value() },
                    onGesture = { centroid, pan, gestureZoom, gestureRotate ->
                        gestureListener.onRotationDelta(gestureRotate)
                        gestureListener.onScaleRatio(gestureZoom.toDouble(), centroid)
                        gestureListener.onScrollDelta(pan)
                    },
                    onTouchDown = gestureListener::onTouchDown,
                    onTwoFingersTap = { start.value(); gestureListener.onTwoFingersTap(it) },
                    onFling = { velocity -> gestureListener.onFling(flingSpec, velocity) },
                    onFlingZoom = { centroid, velocity ->
                        gestureListener.onFlingZoom(velocity, centroid)
                    }
                )
            }
            .pointerInput(gestureListener.isListeningForGestures(), doubleTap, behavior.tapMode, handler, twoFinger) {
                if (!gestureListener.isListeningForGestures()) return@pointerInput
                var zoomStarted = false
                detectTapGestures(
                    onTap = { offset ->
                        if (doubleTap && handler != null) handler.confirm() else gestureListener.onTap(offset)
                    },
                    onDoubleTap = if (!doubleTap) null else { offset ->
                        start.value()
                        gestureListener.onDoubleTap(offset)
                    },
                    cancelPending = { handler?.cancel() },
                    onDoubleTapZoom = { centroid, zoom ->
                        if (!zoomStarted && zoom != 1f) {
                            zoomStarted = true
                            start.value()
                        }
                        gestureListener.onScaleRatio(zoom.toDouble(), centroid)
                    },
                    onDoubleTapZoomFling = { centroid, velocity ->
                        gestureListener.onFlingZoom(velocity, centroid)
                    },
                    onPress = { zoomStarted = false; gestureListener.onPress() },
                    onLongPress = { offset -> gestureListener.onLongPress(offset) },
                    shouldConsumeTap = { offset ->
                        gestureListener.shouldConsumeTapGesture(offset) ||
                            (doubleTap && handler?.preview(offset) == true)
                    },
                    shouldConsumeLongPress = { offset ->
                        gestureListener.shouldConsumeLongPress(offset)
                    }
                )
            }
            .pointerInput(
                key1 = config.isListeningForMouseWheel,
                key2 = config.mouseWheelZoomFactor
            ) {
                if (!config.isListeningForMouseWheel) return@pointerInput
                detectMouseWheelGesture(config.mouseWheelZoomFactor) { scaleRatio, centroid ->
                    start.value()
                    gestureListener.onMouseWheelZoom(scaleRatio, centroid)
                }
            }
            .onSizeChanged {
                layoutSizeChangeListener.onSizeChanged(scope, it)
            }
            .fillMaxSize(),
    ) { measurables, constraints ->
        val placeables = measurables.map { measurable ->
            // Measure each children
            measurable.measure(constraints)
        }

        // Set the size of the layout as big as it can
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Place children in the parent layout
            placeables.forEach { placeable ->
                placeable.place(x = 0, y = 0)
            }
        }
    }
}

internal interface ZoomPanRotateConfig {
    val isListeningForMouseWheel: Boolean
    val mouseWheelZoomFactor: Double
}

internal interface GestureListener {
    fun onScaleRatio(scaleRatio: Double, centroid: Offset)
    fun onMouseWheelZoom(scaleRatio: Double, centroid: Offset)
    fun onRotationDelta(rotationDelta: Float)
    fun onScrollDelta(scrollDelta: Offset)
    fun onFling(flingSpec: DecayAnimationSpec<Offset>, velocity: Velocity)
    fun onFlingZoom(velocity: Float, centroid: Offset)
    fun onTouchDown()
    fun onPress()
    fun onTap(focalPt: Offset)
    fun onDoubleTap(focalPt: Offset)
    fun onTwoFingersTap(focalPt: Offset)
    fun onLongPress(focalPt: Offset)
    fun isListeningForGestures(): Boolean
    fun shouldConsumeTapGesture(focalPt: Offset): Boolean
    fun shouldConsumeLongPress(focalPt: Offset): Boolean
}

internal interface LayoutSizeChangeListener {
    fun onSizeChanged(composableScope: CoroutineScope, size: IntSize)
}
