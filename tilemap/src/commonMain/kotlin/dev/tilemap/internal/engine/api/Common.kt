// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.api

import androidx.compose.ui.unit.IntOffset
import dev.tilemap.internal.engine.ui.state.VisibleAreaPadding
import dev.tilemap.internal.engine.utils.AngleDegree
import dev.tilemap.internal.engine.utils.rotateX
import dev.tilemap.internal.engine.utils.rotateY
import dev.tilemap.internal.engine.utils.toRad

/**
 * When scrolling to a given position, the viewport needs to be offset by taking into account the
 * [VisibleAreaPadding]. This is needed for apis when scrolling is involved.
 */
internal fun VisibleAreaPadding.getOffsetForScroll(rotation: AngleDegree): IntOffset {
    val angle = -rotation.toRad()
    val offsetX = rotateX((left - right) / 2.0, (top - bottom) / 2.0, angle)
    val offsetY = rotateY((left - right) / 2.0, (top - bottom) / 2.0, angle)
    return IntOffset(offsetX.toInt(), offsetY.toInt())
}
