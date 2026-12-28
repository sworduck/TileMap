package dev.tilemap.internal.session

import dev.tilemap.TileError
import dev.tilemap.TileErrorKind
import dev.tilemap.TileId
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** Cross-module bridge for bundled providers. Never attach a request, body or original cause. */
@RequiresOptIn(message = "Reserved for TileMap provider modules")
@Retention(AnnotationRetention.BINARY)
annotation class TileProviderInternal

/**
 * Compatibility bridge for bundled sources. Application loaders use dev.tilemap.TileLoadException.
 *
 * @property kind Sanitized failure category.
 * @property status HTTP status code if available.
 * @property retryable Whether a new attempt may succeed.
 */
@TileProviderInternal
class TileFailure(
    val kind: TileErrorKind,
    val status: Int? = null,
    val retryable: Boolean = false
) : Exception()

/** One bounded queue per map. Workers never block waiting for the UI. */
internal class TileErrors {
    private class Event(val token: Any, val error: TileError?)
    // Identity matters for compareAndSet when identical failures arrive in succession.
    private class Latest(val token: Any?, val error: TileError? = null)
    private val latest = MutableStateFlow(Latest(null))

    private val events = Channel<Event>(32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val recent = linkedMapOf<TileError, TimeSource.Monotonic.ValueTimeMark>()

    fun switchTo(token: Any?) {
        latest.value = Latest(token)
        recent.clear()
    }

    fun offer(token: Any, error: TileError) {
        latest.update { old ->
            if (old.token !== token) return
            Latest(token, error)
        }
        events.trySend(Event(token, error))
    }

    // Successful requests normally cost one read. Only recovery of the affected cell wakes UI.
    fun resolved(token: Any, tile: TileId) {
        val old = latest.value
        if (old.token !== token || old.error?.tile != tile) return
        if (latest.compareAndSet(old, Latest(token))) events.trySend(Event(token, null))
    }

    fun dismiss(error: TileError) {
        latest.update { if (it.error == error) Latest(it.token) else it }
    }

    suspend fun deliver(updateState: (TileError?) -> Unit = {}, callback: (TileError) -> Unit) {
        for (event in events) {
            val active = latest.value
            if (event.token !== active.token) continue
            // State is conflated. A delayed event cannot bring back a dismissed or recovered error.
            updateState(active.error)
            val error = event.error ?: continue
            val previous = recent[error]
            if (previous != null && previous.elapsedNow() < 500.milliseconds) continue
            recent.remove(error)
            if (recent.size == 64) recent.remove(recent.keys.first())
            recent[error] = TimeSource.Monotonic.markNow()
            callback(error)
        }
    }

    fun close() {
        switchTo(null)
        events.cancel()
    }
}
