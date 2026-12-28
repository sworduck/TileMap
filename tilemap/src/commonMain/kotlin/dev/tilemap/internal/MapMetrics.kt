package dev.tilemap.internal

import androidx.compose.runtime.staticCompositionLocalOf
import dev.tilemap.TileErrorKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.TimeSource

/** Optional, scoped instrumentation for tests. No global registry or location-bearing values. */
internal val LocalMapMetrics = staticCompositionLocalOf<MapMetrics?> { null }

internal data class Loads(
    val active: Int = 0, val peak: Int = 0, val started: Int = 0,
    val images: Int = 0, val missing: Int = 0, val cancelled: Int = 0,
    val errors: Map<TileErrorKind, Int> = emptyMap()
)

internal class MapMetrics {
    // Composition, session and scene counters are UI-confined. Loaders run in parallel.
    var sessions = 0
    var opened = 0
    var writers = 0
    var queued = 0
    var peakQueue = 0
    var discarded = 0
    var applied = 0
    var dslNs = 0L
    var diffNs = 0L
    var applyNs = 0L
    var longestBatchNs = 0L
    private val io = MutableStateFlow(Loads())
    val loads get() = io.value

    fun resizeQueue(delta: Int) {
        queued += delta
        peakQueue = maxOf(peakQueue, queued)
    }

    fun batch(mark: TimeSource.Monotonic.ValueTimeMark, commands: Int) {
        val ns = mark.elapsedNow().inWholeNanoseconds
        applied += commands
        resizeQueue(-commands)
        applyNs += ns
        longestBatchNs = maxOf(longestBatchNs, ns)
    }

    fun beginLoad() = io.update { s ->
        s.copy(active = s.active + 1, peak = maxOf(s.peak, s.active + 1), started = s.started + 1)
    }

    fun endLoad(kind: TileErrorKind?, image: Boolean, cancelled: Boolean) = io.update { s ->
        val next = s.copy(active = s.active - 1)
        when {
            cancelled -> next.copy(cancelled = s.cancelled + 1)
            kind != null -> next.copy(errors = s.errors + (kind to ((s.errors[kind] ?: 0) + 1)))
            image -> next.copy(images = s.images + 1)
            else -> next.copy(missing = s.missing + 1)
        }
    }
}
