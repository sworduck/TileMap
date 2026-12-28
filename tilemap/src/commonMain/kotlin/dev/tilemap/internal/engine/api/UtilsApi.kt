// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
@file:Suppress("unused")

package dev.tilemap.internal.engine.api

import dev.tilemap.internal.engine.ui.state.MapState
import dev.tilemap.internal.engine.utils.*

/**
 * Given a [point] with known normalized coordinates, rotate it by [angleDegree] around the current
 * centroid.
 */
internal suspend fun MapState.rotatePoint(point: Point, angleDegree: AngleDegree): Point {
    return with(zoomPanRotateState) {
        awaitLayout()

        val xAxisScale = fullHeight / fullWidth.toDouble()
        val scaledCenterX = centroidX / xAxisScale

        val xR = rotateCenteredX(
            point.x / xAxisScale, point.y, scaledCenterX, centroidY, angleDegree.toRad()
        ) * xAxisScale
        val yR = rotateCenteredY(
            point.x / xAxisScale, point.y, scaledCenterX, centroidY, angleDegree.toRad()
        )

        Point(xR, yR)
    }
}