package dev.tilemap

/**
 * Gesture and display preferences. The source determines the valid display zoom range.
 *
 * @property panEnabled Allows the user to move the camera by dragging.
 * @property zoomEnabled Enables touch zoom gestures.
 * @property wheelZoomEnabled Allows zooming with the mouse wheel.
 * @property idleMillis Minimum stable time in milliseconds before the viewport settles. Zero still
 *     waits for a frame. A new camera position restarts the wait.
 * @property zoomStep Positive change in display zoom for each zoom-in or zoom-out command.
 * @property minDisplayZoom Optional lower bound for display zoom, from zMin − 1 through zMax.
 *     A [rememberImageTileSource] instead allows −4 through 0 and defaults to −4.
 *     This option does not add source tile levels.
 * @property tapMode Controls when map, line and shape actions run. By default, taps wait for possible
 *     double-tap zoom only while touch zoom is enabled. Marker actions remain immediate.
 * @property showTapFeedback Shows a small ring during double-tap detection. Disable to supply
 *     your own feedback from [TileMapState.pendingTap]. Does not affect dispatch timing.
 */
data class TileMapBehavior(
    val panEnabled: Boolean = true,
    val zoomEnabled: Boolean = true,
    val wheelZoomEnabled: Boolean = true,
    val idleMillis: Long = 300,
    val zoomStep: Double = 1.0,
    val minDisplayZoom: Double? = null,
    val tapMode: TileTapMode = TileTapMode.Confirmed,
    val showTapFeedback: Boolean = true
) {
    // Preserve the original constructor and copy (including Kotlin default-argument bridges).
    @Deprecated("Binary compatibility", level = DeprecationLevel.HIDDEN)
    constructor(
        panEnabled: Boolean = true, zoomEnabled: Boolean = true, wheelZoomEnabled: Boolean = true,
        idleMillis: Long = 300, zoomStep: Double = 1.0, minDisplayZoom: Double? = null
    ) : this(panEnabled, zoomEnabled, wheelZoomEnabled, idleMillis, zoomStep, minDisplayZoom,
        TileTapMode.Confirmed, true)

    /** Binary bridge retaining [panEnabled], [zoomEnabled], [wheelZoomEnabled], [idleMillis], [zoomStep] and [minDisplayZoom]. */
    @Deprecated("Binary compatibility", level = DeprecationLevel.HIDDEN)
    fun copy(
        panEnabled: Boolean = this.panEnabled, zoomEnabled: Boolean = this.zoomEnabled,
        wheelZoomEnabled: Boolean = this.wheelZoomEnabled, idleMillis: Long = this.idleMillis,
        zoomStep: Double = this.zoomStep, minDisplayZoom: Double? = this.minDisplayZoom
    ): TileMapBehavior = TileMapBehavior(panEnabled, zoomEnabled, wheelZoomEnabled, idleMillis,
        zoomStep, minDisplayZoom, tapMode, showTapFeedback)

    init {
        require(idleMillis >= 0) { "idleMillis must be non-negative" }
        require(zoomStep.isFinite() && zoomStep > 0) { "zoomStep must be finite and positive" }
        require(minDisplayZoom == null || minDisplayZoom.isFinite()) { "minDisplayZoom must be finite" }
    }
}
