package dev.tilemap

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private class Flight(val read: TileCacheRead, val result: Deferred<Result<ByteArray?>>) {
    var subscribers = 0
}

/**
 * Share this returned source between maps in [scope]. A cancelled subscriber releases
 * only its own interest. There is no retention after the last subscriber leaves.
 */
fun <P : Any> TileSource<P>.shareLoads(scope: CoroutineScope): TileSource<P> {
    val guard = Mutex()
    val requests = mutableMapOf<TileId, Flight>()
    return intercept { id, next ->
        val flight = guard.withLock {
            val entry = requests.getOrPut(id) {
                // The work runs in the owner's scope. Forward its cache receipts to each decoder.
                val read = TileCacheRead()
                Flight(read, scope.async(Dispatchers.IO + read, start = CoroutineStart.LAZY) {
                    try { Result.success(next(id)) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (failure: Exception) { Result.failure(failure) }
                })
            }
            entry.subscribers++
            entry
        }
        try {
            val bytes = flight.result.await().getOrThrow()
            currentCoroutineContext()[TileCacheRead]?.include(flight.read)
            bytes
        } finally {
            withContext(NonCancellable) {
                guard.withLock {
                    if (--flight.subscribers == 0) {
                        requests.remove(id)
                        flight.result.cancel()
                    }
                }
            }
        }
    }
}
