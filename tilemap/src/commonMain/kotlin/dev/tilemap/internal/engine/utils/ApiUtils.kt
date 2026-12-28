// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.utils

import kotlinx.coroutines.delay

internal suspend fun withRetry(maxRetry: Int, intervalMs: Long, block: suspend () -> Boolean) {
    var cnt = 0
    var res = block()
    while (!res && cnt < maxRetry) {
        delay(intervalMs)
        res = block()
        cnt++
    }
}