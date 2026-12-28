@file:OptIn(dev.tilemap.internal.session.TileProviderInternal::class)

package dev.tilemap.internal.mapcompose

import dev.tilemap.*
import dev.tilemap.internal.session.TileErrors
import dev.tilemap.internal.session.TileFailure
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.io.Buffer
import kotlinx.io.RawSource
import dev.tilemap.internal.engine.core.*

/** Each layer registration creates a new identity, including reloads and A → B → A. */
internal class TileProviderAdapter(
    source: TileSource<*>,
    private val errors: TileErrors,
    private val metrics: dev.tilemap.internal.MapMetrics? = null,
    private val budget: TileBudget? = null
) : TileStreamProvider {
    private val active = MutableStateFlow<TileSource<*>?>(source)
    // This signal owns no workers. Invalidating a layer cancels only its individual loads.
    private val lifetime = Job()
    val token = Any()

    // Called only from the owning session on the UI thread.
    fun updateIfCompatible(source: TileSource<*>): Boolean {
        val current = active.value ?: return false
        if (current.id != source.id || current.revision != source.revision) return false
        active.value = source
        return true
    }

    fun invalidate() {
        active.value = null
        lifetime.cancel()
    }

    override suspend fun getTileStream(row: Int, col: Int, zoomLvl: Int): RawSource? =
        readTile(TileSpec(zoomLvl, row, col), ReadOutcome())

    override suspend fun invalidImage(spec: TileSpec, outcome: ReadOutcome) {
        currentCoroutineContext().ensureActive()
        outcome.discardInvalid?.invoke()
        val source = active.value ?: return
        val tile = source.space.grid.tileIdOrNull(spec.row, spec.col, spec.zoom) ?: return
        val error = TileError(source.id, tile, TileErrorKind.INVALID_IMAGE)
        outcome.error = error
        errors.offer(token, error)
    }

    override suspend fun readTile(spec: TileSpec, outcome: ReadOutcome): RawSource? =
        if (budget == null) read(spec, outcome) else budget.base { read(spec, outcome) }

    private suspend fun read(spec: TileSpec, outcome: ReadOutcome): RawSource? {
        val (zoomLvl, row, col) = spec
        val source = active.value ?: return null
        val tile = source.space.grid.tileIdOrNull(row, col, zoomLvl) ?: return null
        val context = currentCoroutineContext()
        var kindReported: TileErrorKind? = null
        var image = false
        var cancelledLocally = false
        fun report(kind: TileErrorKind, status: Int? = null, retryable: Boolean = false) {
            val error = TileError(source.id, tile, kind, status, retryable)
            outcome.error = error
            kindReported = kind
            if (active.value != null) {
                errors.offer(token, error)
            }
        }
        context.ensureActive()
        if (active.value == null) return null
        metrics?.beginLoad()
        try {
            val cacheRead = TileCacheRead()
            val bytes = try {
                withContext(cacheRead) {
                    val request = coroutineContext.job
                    val registration = lifetime.invokeOnCompletion { request.cancel() }
                    try {
                        ensureActive()
                        source.load(tile)
                    } finally {
                        registration.dispose()
                    }
                }
            } catch (cancelled: CancellationException) {
                // A timeout in the loader must not terminate a MapCompose worker.
                // Cancellation of the worker itself must propagate.
                context.ensureActive()
                if (cancelled is TimeoutCancellationException) report(TileErrorKind.TIMEOUT, retryable = true)
                cancelledLocally = cancelled !is TimeoutCancellationException
                return null
            } catch (failure: Exception) {
                context.ensureActive()
                when (failure) {
                    is TileLoadException -> with(failure.failure) { report(kind, httpStatus, retryable) }
                    is TileFailure -> report(failure.kind, failure.status, failure.retryable)
                    else -> report(TileErrorKind.PROVIDER)
                }
                return null
            }
            context.ensureActive()
            if (active.value == null) return null
            if (bytes == null) {
                if (kindReported == null && !cancelledLocally) errors.resolved(token, tile)
                return null
            }
            if (bytes.isEmpty()) {
                report(TileErrorKind.INVALID_IMAGE)
                return null
            }
            outcome.discardInvalid = cacheRead.onRejected(bytes)
            val buffer = Buffer().apply { write(bytes) }
            context.ensureActive()
            errors.resolved(token, tile)
            image = true
            return buffer.takeIf { active.value != null }
        } finally {
            metrics?.endLoad(kindReported, image, cancelledLocally || !context.isActive || active.value == null)
        }
    }
}
