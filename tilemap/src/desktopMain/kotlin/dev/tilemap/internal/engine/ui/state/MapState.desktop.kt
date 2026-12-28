// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.state

internal actual fun getProcessorCount(): Int {
    return Runtime.getRuntime().availableProcessors()
}