package dev.tilemap

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Keep off-screen markers out of composition once [minCount] marker symbols are present.
 * [overscan] should cover the longest distance from the anchor to an edge of a custom icon.
 * A small additional margin amortizes work while panning. Keep durable selection and other
 * state outside the icon, keyed by the item's ID. Use [enabled] = false to keep all icons.
 *
 * @property overscan Extra space beyond the viewport for markers near the edges.
 * @property minCount Number of marker symbols that activates virtualization.
 * @property enabled Set to false to keep off-screen marker content in composition.
 */
@Immutable
data class MarkerVirtualization(
    val overscan: Dp = 64.dp,
    val minCount: Int = 128,
    val enabled: Boolean = true
) {
    init {
        require(overscan.value.isFinite() && overscan.value >= 0f)
        require(minCount >= 1)
    }
}

/** Applies to markers and clusteredMarkers on both local and URL maps in this subtree. */
val LocalMarkerVirtualization = staticCompositionLocalOf { MarkerVirtualization() }
