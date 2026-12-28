// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.paths.model

internal enum class Cap  {
    /** The stroke ends with the path, and does not project beyond it. */
    Butt,

    /**
     * The stroke projects out as a semicircle, with the center at the end of the path.
     */
    Round,

    /**
     * The stroke projects out as a square, with the center at the end of the path.
     */
    Square
}