package dev.tilemap

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.painter.Painter

/**
 * A single painter covers all cases by default. Pass null to leave a case transparent.
 *
 * @property loading Painter for a tile awaiting a result.
 * @property missing Painter for a tile that the source reports as absent. Defaults to [loading].
 * @property error Painter for a tile that failed to load or decode. Defaults to [missing].
 */
data class TilePlaceholders(
    val loading: Painter? = null,
    val missing: Painter? = loading,
    val error: Painter? = missing
)

internal val LocalTilePlaceholders = staticCompositionLocalOf<TilePlaceholders?> { null }
internal val LocalGestureStart = staticCompositionLocalOf<() -> Unit> { {} }
internal val LocalTwoFinger = staticCompositionLocalOf { false }

/** Timing of single-tap actions on the map, clickable lines and shapes. Pinch zoom is independent. */
enum class TileTapMode {
    /** Preview on release, then confirm once the system double-tap interval expires. */
    Confirmed,
    /** Immediately activate a hit line. Keep double-tap zoom on the map background. */
    ImmediateOnLines,
    /** Activate each tap on release. Disables double-tap zoom and double-tap drag zoom. */
    Immediate
}

/**
 * A provisional tap awaiting confirmation. Use only for visual feedback, never for side effects.
 * @property position Map coordinate captured on release.
 * @property lineId Stable ID of the tapped line or road, or null for a shape or the map background.
 *     See [TileMapState.pendingShapeId] for a circle or polygon.
 */
data class TileTap<P : Any>(val position: P, val lineId: String?)

internal interface PendingTapHandler {
    fun preview(offset: androidx.compose.ui.geometry.Offset): Boolean
    fun confirm()
    fun cancel()
}

internal val LocalPendingTapHandler = staticCompositionLocalOf<PendingTapHandler?> { null }

/** Controls how a map negotiates touch input with its scrollable parent. */
sealed interface TileGestureMode {
    /** Let the map respond to normal one- and two-finger gestures. */
    data object Standard : TileGestureMode
    /** Leave one-finger translation to a scrolling parent. Taps remain enabled. */
    data object TwoFinger : TileGestureMode
    /**
     * Hoist this object. Reset active from a close button to hand scrolling back.
     *
     * @param initiallyActive Whether gestures start enabled.
     * @param label Accessible name of the activation action.
     */
    @Stable
    class TapToActivate(initiallyActive: Boolean = false, val label: String = "Activate map") : TileGestureMode {
        /** Set to false to release gestures back to the scrolling parent. */
        var active by mutableStateOf(initiallyActive)
    }
}

/**
 * Remembers a map that requires a tap before it starts handling navigation gestures.
 *
 * @param label Localized accessibility label for the activation action. Changing it resets activation.
 */
@Composable
fun rememberMapActivation(label: String = LocalMapStrings.current.activateMap): TileGestureMode.TapToActivate =
    remember(label) { TileGestureMode.TapToActivate(label = label) }
