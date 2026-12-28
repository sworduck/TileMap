// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.paths.model

import androidx.compose.ui.unit.Dp

internal sealed interface PatternItem {
    data class Dash(val length: Dp): PatternItem
    data object Dot: PatternItem
    data class Gap(val length: Dp): PatternItem
}
