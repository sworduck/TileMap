package dev.tilemap.internal.mapcompose

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Share one request limit. Leave room for the base even when every overlay is slow. */
internal class TileBudget(val limit: Int) {
    private val requests = Semaphore(limit)
    val overlayLimit = maxOf(1, limit - 1)
    private val overlays = Semaphore(overlayLimit)

    suspend fun <T> base(load: suspend () -> T): T = requests.withPermit { load() }

    suspend fun <T> overlay(load: suspend () -> T): T =
        overlays.withPermit { requests.withPermit { load() } }
}
