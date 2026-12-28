package dev.tilemap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp
import dev.tilemap.internal.camera.Window
import dev.tilemap.internal.scene.addPicker
import kotlin.math.roundToInt

internal data class PickerOptions<P : Any>(
    val space: MapSpace<P>,
    val frame: Window,
    val target: Offset,
    val enabled: Boolean,
    val requireSettled: Boolean,
    val isAllowed: (P) -> Boolean,
    val onConfirm: (P) -> Unit
)

/**
 * Observable state supplied to the [locationPicker] slots. Owned by the current map.
 * Read [position] for a live preview and use [confirm] for explicit acceptance.
 * @param P Coordinate type of the tile source.
 */
@Stable
class LocationPickerState<P : Any> internal constructor(
    private val map: TileMapState<*>,
    private val options: State<PickerOptions<P>>
) {
    internal var attached by mutableStateOf(false)

    /** Point under the reticle. Null before layout, during resize or over blank margins. */
    val position: P? by derivedStateOf {
        val view = map.geometry
        val config = options.value
        if (!attached || view == null || view.frame != config.frame) null
        else view.unproject(config.frame.targetOffset(config.target))?.let(config.space::unproject)
    }

    /** Whether the current coordinate passes the application's selection rule. */
    val isValid: Boolean by derivedStateOf {
        position?.let(options.value.isAllowed) == true
    }

    /** True after the camera has settled. Independent of network and tile loading. */
    val isSettled: Boolean get() = attached && map.isViewportSettled && map.geometry?.frame == options.value.frame

    /** Whether the built-in or a custom confirmation action can currently accept the point. */
    val canConfirm: Boolean by derivedStateOf {
        val config = options.value
        attached && config.enabled && (!config.requireSettled || isSettled) && isValid
    }

    /**
     * Rechecks the live point and calls the latest confirmation callback on the UI thread.
     * Returns false without dispatching if the picker is detached, disabled or invalid.
     * The caller controls when to remove the picker from the scene.
     */
    fun confirm(): Boolean {
        if (!canConfirm) return false
        val current = position ?: return false
        options.value.onConfirm(current)
        return true
    }
}

/**
 * Adds one fixed, touch-transparent reticle and explicit location selection to this map.
 * Move the map underneath it. Import `dev.tilemap.locationPicker` and call it inside [TileMap].
 * The built-in action uses no Material components. Remove the declaration to exit picking.
 *
 * @param P Coordinate type of the tile source, such as [GeoPoint] or [PixelPoint].
 * @param confirmLabel Localized text and accessibility label for the default confirm button.
 * @param target Fraction of the area left by content padding, from its physical top left.
 *     (0.5, 0.5) is its center. Both components must be in 0..1.
 * @param anchor Fraction of the reticle aligned with [target]. Use (0.5, 1) for a pin tip.
 * @param enabled Enables confirmation. Navigation and preview remain available when false.
 * @param requireSettled Wait for [TileMapState.isViewportSettled] before allowing confirmation.
 * @param isAllowed Fast, side-effect-free validation of a position. A rejected point is still
 *     available to a custom preview but cannot be confirmed.
 * @param onPositionIdle Optional preview after the camera settles, including the initial position.
 *     Receives null over blank space. Changing only the callback does not repeat a preview.
 * @param onCancel Optional action for the default cancel button. Omit to hide that button.
 * @param cancelLabel Localized text and accessibility label for the default cancel button.
 * @param reticle Composable target. Use a drawing without pointer handlers to keep gestures working.
 * @param controls Replaces the entire button area. The receiver spans the padded viewport.
 *     Use [LocationPickerState.confirm] for the same validation as the default button.
 * @param onConfirm Receives the accepted point only on explicit confirmation. Moving the map
 *     never commits a position. The application owns persistence and dismissal.
 */
fun <P : Any> MapScope<P>.locationPicker(
    confirmLabel: String = sceneStrings.confirm,
    target: Offset = Offset(.5f, .5f),
    anchor: Offset = Offset(.5f, .5f),
    enabled: Boolean = true,
    requireSettled: Boolean = true,
    isAllowed: (P) -> Boolean = { true },
    onPositionIdle: ((P?) -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    cancelLabel: String = sceneStrings.cancel,
    reticle: @Composable (LocationPickerState<P>) -> Unit = { MapReticle(color = if (it.isValid) Color(0xFF124591) else Color.Gray) },
    controls: @Composable BoxScope.(LocationPickerState<P>) -> Unit = { PickerButtons(it, confirmLabel, onCancel, cancelLabel) },
    onConfirm: (P) -> Unit
) {
    require(target.x in 0f..1f && target.y in 0f..1f) { "Picker target fractions must be in 0..1" }
    require(anchor.x in 0f..1f && anchor.y in 0f..1f) { "Reticle anchor fractions must be in 0..1" }
    addPicker { map, frame, space ->
        val options = PickerOptions(space, frame, target, enabled, requireSettled, isAllowed, onConfirm)
        PickerOverlay(map, options, anchor, onPositionIdle, reticle, controls)
    }
}

/**
 * Draws a two-tone crosshair with an open center. Does not consume touch or mouse input.
 *
 * @param modifier Applied before the default size of 36 dp.
 * @param color Foreground color for the ticks and ring.
 * @param outlineColor Contrasting stroke behind the foreground.
 */
@Composable
fun MapReticle(
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF124591),
    outlineColor: Color = Color.White
) {
    Canvas(modifier.size(36.dp)) {
        val unit = size.minDimension / 36f
        if (unit <= 0f) return@Canvas
        fun cross(color: Color, width: Float) {
            drawCircle(color, 9f * unit, style = Stroke(width = width))
            for (sign in -1..1 step 2) {
                val a = sign * 6f * unit
                val b = sign * 15f * unit
                drawLine(color, center + Offset(a, 0f), center + Offset(b, 0f), width, StrokeCap.Round)
                drawLine(color, center + Offset(0f, a), center + Offset(0f, b), width, StrokeCap.Round)
            }
        }
        cross(outlineColor, 5f * unit)
        cross(color, 2.5f * unit)
    }
}

private fun Window.targetOffset(target: Offset) = Offset(
    x.before + target.x * x.available,
    y.before + target.y * y.available
)

@Composable
private fun <P : Any> PickerOverlay(
    map: TileMapState<*>,
    config: PickerOptions<P>,
    anchor: Offset,
    onPositionIdle: ((P?) -> Unit)?,
    reticle: @Composable (LocationPickerState<P>) -> Unit,
    controls: @Composable BoxScope.(LocationPickerState<P>) -> Unit
) {
    val options = rememberUpdatedState(config)
    val picker = remember(map) { LocationPickerState(map, options) }
    DisposableEffect(picker) {
        picker.attached = true
        onDispose { picker.attached = false }
    }
    if (onPositionIdle != null) {
        val report by rememberUpdatedState(onPositionIdle)
        LaunchedEffect(picker) {
            snapshotFlow {
                if (picker.isSettled) map.geometry to picker.position else null
            }.collect { sample -> if (sample != null) report(sample.second) }
        }
    }
    val frame = config.frame
    if (!frame.usable) return
    // Both drawing and unprojection use the exact same physical target, even in RTL.
    // Padding is already resolved by the host. The reticle may extend into those margins.
    Layout(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        content = {
            Box { reticle(picker) }
            Box(Modifier.fillMaxSize()) { controls(picker) }
        }
    ) { children, constraints ->
        val icon = children[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val actions = children[1].measure(androidx.compose.ui.unit.Constraints.fixed(frame.x.available, frame.y.available))
        val offset = frame.targetOffset(config.target)
        layout(constraints.maxWidth, constraints.maxHeight) {
            icon.place((offset.x - anchor.x * icon.width).roundToInt(), (offset.y - anchor.y * icon.height).roundToInt())
            actions.place(frame.x.before, frame.y.before)
        }
    }
}

@Composable
private fun BoxScope.PickerButtons(
    picker: LocationPickerState<*>, confirmLabel: String, onCancel: (() -> Unit)?, cancelLabel: String
) {
    Row(
        Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val button = Modifier.shadow(3.dp, RoundedCornerShape(12.dp))
        if (onCancel != null) Control(cancelLabel, cancelLabel, true, button, click = onCancel)
        val enabled = picker.canConfirm
        Control(
            confirmLabel, confirmLabel, enabled, button,
            background = if (enabled) Color(0xFF124591) else Color(0xFFE9EEF6),
            foreground = if (enabled) Color.White else Color(0xFF536174)
        ) { picker.confirm() }
    }
}
