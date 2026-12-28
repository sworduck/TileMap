package dev.tilemap

import androidx.compose.runtime.Immutable

/** Visible render progress. [TileLoadState.phase] is independent of gesture or camera idle. */
enum class TileLoadPhase {
    /** No tile positions are visible yet, for example before the first layout. */
    Preparing,
    /** Some positions are pending and no image is visible. */
    Loading,
    /** An image is visible while other work is pending. It may be a fallback from another level. */
    Partial,
    /** All visible tiles have decoded at the requested level. */
    Complete,
    /** All visible requests have settled and at least one tile is missing or failed. */
    Incomplete
}

/**
 * Snapshot of the latest render list, independent of camera idle and HTTP activity.
 * [fallback] counts positions with a temporary image intersecting them, not necessarily
 * covering the whole cell. These positions are still pending, missing or failed.
 *
 * @property visible Number of tile positions in the current render window.
 * @property loaded Positions with a decoded image for the current layer and level.
 * @property missing Positions reported as absent by the source.
 * @property failed Positions with a loading or decoding error.
 * @property fallback Positions intersecting temporary imagery while the requested tile is unavailable.
 */
@Immutable
data class TileLoadState(
    val visible: Int = 0,
    val loaded: Int = 0,
    val missing: Int = 0,
    val failed: Int = 0,
    val fallback: Int = 0
) {
    /** Visible positions still waiting for a result, including those with a fallback image. */
    val pending: Int get() = visible - loaded - missing - failed
    /** Fraction of resolved positions, including missing and failed tiles. Zero before layout. */
    val progress: Float get() = if (visible == 0) 0f else (visible - pending).toFloat() / visible
    /** True when at least one requested or temporary image intersects the window. */
    val hasImage: Boolean get() = loaded > 0 || fallback > 0
    /** Overall visible load phase. An incomplete window can still have progress equal to one. */
    val phase: TileLoadPhase get() = when {
        visible == 0 -> TileLoadPhase.Preparing
        loaded == visible -> TileLoadPhase.Complete
        pending == 0 -> TileLoadPhase.Incomplete
        hasImage -> TileLoadPhase.Partial
        else -> TileLoadPhase.Loading
    }
}
