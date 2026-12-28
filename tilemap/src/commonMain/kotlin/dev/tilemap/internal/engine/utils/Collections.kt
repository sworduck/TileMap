// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.utils

internal fun <T> MutableCollection<T>.removeFirst(predicate: (T) -> Boolean): Boolean {
    var removed = false
    val it = iterator()
    while (it.hasNext()) {
        if (predicate(it.next())) {
            it.remove()
            removed = true
            break
        }
    }
    return removed
}

internal fun <T> MutableList<T>.swap(i1: Int, i2: Int): MutableList<T> = apply {
    val t = this[i1]
    this[i1] = this[i2]
    this[i2] = t
}