// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
@file:Suppress("unused")

package dev.tilemap.internal.engine.api

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import kotlinx.coroutines.launch
import dev.tilemap.internal.engine.core.ColorFilterProvider
import dev.tilemap.internal.engine.ui.state.MapState

/**
 * Reloads all tiles.
 */
internal fun MapState.reloadTiles() {
    scope.launch {
        tileCanvasState.forgetTiles()
        renderVisibleTilesThrottled()
    }
}

/**
 * Controls the fade-in effect of tiles. Provided speed should be in the range [0.01f, 1.0f].
 * The provided value represents the alpha increase rate per frame at 60Hz. The library takes into
 * account the actual framerate to maintain the total fade-in duration constant.
 * Values below 0.04f aren't recommended (can cause blinks), the default is 0.065f.
 * A [speed] of 1f effectively disables the fade-in effect.
 */
@Deprecated("Use setFadeInDuration instead", replaceWith = ReplaceWith("setFadeInDuration(250)"))
internal fun MapState.setFadeInSpeed(speed: Float) {
    scope.launch {
        val tick = speed.coerceAtLeast(0.01f)
        tileCanvasState.setFadeInDuration((16.6666 * (1 - tick) / tick).toInt())
    }
}

/**
 * Set the duration of tile fade in effect in milliseconds. Default value is 250.
 * A [durationMs] of 0 effectively disables the fade-in effect.
 */
internal fun MapState.setFadeInDuration(durationMs: Int) {
    scope.launch {
        tileCanvasState.setFadeInDuration(durationMs)
    }
}

/**
 * Disables the fade-in effect of tiles.
 */
internal fun MapState.disableFadeIn() {
    scope.launch {
        tileCanvasState.setFadeInDuration(0)
    }
}

/**
 * Applies a [ColorFilter] for each tile. A different [ColorFilter] can be applied depending on the
 * coordinate of tiles.
 * This change triggers a re-composition (effects are immediately visible).
 */
internal fun MapState.setColorFilterProvider(provider: ColorFilterProvider) {
    tileCanvasState.colorFilterProvider = provider
}

/**
 * Sets the background color visible before tiles are loaded or when the canvas outside of the
 * map area is in view.
 */
internal fun MapState.setMapBackground(color: Color) {
    mapBackground = color
}

/**
 * Controls whether Bitmap filtering is enabled when drawing tiles. This is enabled by default.
 * Disabling it is useful to achieve nearest-neighbor scaling, for cases when the art style of the
 * displayed image benefits from it.
 * @see [android.graphics.Paint.setFilterBitmap]
 */
internal fun MapState.setBitmapFilteringEnabled(enabled: Boolean) {
    setBitmapFilteringEnabled { enabled }
}

/**
 * A version of [setBitmapFilteringEnabled] which allows for dynamic control of bitmap filtering
 * depending on the current [MapState].
 */
internal fun MapState.setBitmapFilteringEnabled(predicate: (state: MapState) -> Boolean) {
    isFilteringBitmap = { predicate(this) }
}

/**
 * Virtually increase the size of the screen by a padding in pixel amount.
 * With the appropriate value, this can be used to produce a seamless tile loading effect.
 *
 * @param padding in pixels
 */
internal fun MapState.setPreloadingPadding(padding: Int) {
    scope.launch {
        preloadingPadding = padding.coerceAtLeast(0)
        renderVisibleTilesThrottled()
    }
}

/**
 * The magnifying factor alters the level at which tiles are picked for a given scale. By default,
 * the level immediately higher (in index) is picked, to avoid sub-sampling. This corresponds to a
 * magnifying factor of 0. The value 1 will result in picking the current level at a given scale,
 * which will be at a relative scale between 1.0 and 2.0
 */
internal fun MapState.setMagnifyingFactor(factor: Int) {
    scope.launch {
        visibleTilesResolver.magnifyingFactor = factor
        renderVisibleTilesThrottled()
    }
}
