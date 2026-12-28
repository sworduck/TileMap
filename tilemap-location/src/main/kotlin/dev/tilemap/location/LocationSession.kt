package dev.tilemap.location

import androidx.compose.runtime.Immutable
import dev.tilemap.UserLocation

/** Access granted to this application for the current foreground session. */
enum class LocationAccess {
    /** No permission is currently usable, or collection is inactive. */
    None,
    /** Only coarse location is available. */
    Approximate,
    /** Fine location is permitted. Individual fixes can still have poor accuracy. */
    Precise
}

/** Current condition of the foreground location source. */
enum class LocationStatus {
    /** Disabled by the caller, paused or outside composition. */
    Inactive,
    /** The app must request foreground location or direct the user to system settings. */
    PermissionRequired,
    /** No permitted location provider is enabled. */
    Disabled,
    /** Listening for a first usable fix. */
    Waiting,
    /** A recent location is available. */
    Available,
    /** The last known fix is too old. Listening continues. */
    Stale,
    /** System service unavailable or unable to start an eligible provider. */
    Unavailable
}

/**
 * A snapshot of [rememberAndroidLocation]. Collection never stores a location in saved state.
 * @property status Current condition of the source.
 * @property access Granted foreground precision for the active session.
 * @property location Recent fix, present only for [LocationStatus.Available].
 */
@Immutable
class AndroidLocationState internal constructor(
    val status: LocationStatus,
    val access: LocationAccess = LocationAccess.None,
    val location: UserLocation? = null
)

/** Android provider policy. No Google Play Services client is involved. */
enum class AndroidLocationProvider {
    /** GPS with fine access and the network provider when enabled. Fall back to platform fusion. */
    Automatic,
    /** Satellite updates only. Requires fine access. */
    Gps,
    /** Network provider only, to avoid starting GPS for this request. */
    Network,
    /** Android's platform fused provider. Requires API 31 and provider availability. */
    Fused
}

/**
 * Foreground update preferences. Android may deliver fewer updates than requested.
 * @property provider Provider selection policy for this foreground subscription.
 * @property intervalMillis Requested minimum time between updates per provider, in milliseconds.
 * @property minDistanceMeters Requested movement between updates, zero to accept stationary fixes.
 * @property maxAgeMillis A fix expires at this age, measured against elapsed realtime.
 * @property useLastKnown Accept a recent cached fix on subscription.
 * @property minBearingSpeedMetersPerSecond Suppress travel direction below this speed.
 * @property maxBearingErrorDegrees Ignore a bearing with a larger reported uncertainty.
 */
@Immutable
data class AndroidLocationOptions(
    val intervalMillis: Long = 2_000,
    val minDistanceMeters: Float = 0f,
    val maxAgeMillis: Long = 30_000,
    val useLastKnown: Boolean = true,
    val minBearingSpeedMetersPerSecond: Float = 1f,
    val maxBearingErrorDegrees: Float = 45f,
    val provider: AndroidLocationProvider = AndroidLocationProvider.Automatic
) {
    init {
        require(intervalMillis >= 0 && maxAgeMillis in 1..Long.MAX_VALUE / 1_000_000L)
        require(minDistanceMeters.isFinite() && minDistanceMeters >= 0f)
        require(minBearingSpeedMetersPerSecond.isFinite() && minBearingSpeedMetersPerSecond >= 0f)
        require(maxBearingErrorDegrees in 0f..180f)
    }
}

internal class Sample(val fix: UserLocation, val elapsedNanos: Long)

internal interface LocationBackend {
    fun access(): LocationAccess
    fun providers(access: LocationAccess, policy: AndroidLocationProvider): List<String>
    fun watch(onChange: () -> Unit): () -> Unit
    fun listen(providers: List<String>, options: AndroidLocationOptions, update: (Sample) -> Unit): () -> Unit
    fun nowNanos(): Long
    fun after(millis: Long, action: () -> Unit): () -> Unit
}

// Confined to the main thread. A callback queued before removal cannot cross a pause,
// permission change or provider restart, even if the old listener fires after removal.
internal class LocationSession(
    private val backend: LocationBackend,
    private val options: AndroidLocationOptions,
    private val emit: (AndroidLocationState) -> Unit
) {
    private var running = false
    private var session = 0L
    private var epoch = 0L
    private var access = LocationAccess.None
    private var providers = emptyList<String>()
    private var newest = -1L
    private var expire: (() -> Unit)? = null
    private var unsubscribe: (() -> Unit)? = null
    private var unwatch: (() -> Unit)? = null

    fun start() {
        if (running) return
        running = true
        val owner = ++session
        try {
            unwatch = backend.watch { if (running && owner == session) refresh() }
            refresh()
        } catch (_: SecurityException) {
            failure()
        } catch (_: IllegalStateException) {
            failure()
        }
    }

    fun stop() {
        if (!running) return
        running = false
        clear()
        unwatch?.invoke()
        unwatch = null
        emit(AndroidLocationState(LocationStatus.Inactive))
    }

    private fun clear() {
        epoch++
        expire?.invoke()
        expire = null
        unsubscribe?.invoke()
        unsubscribe = null
        newest = -1L
        providers = emptyList()
        access = LocationAccess.None
    }

    private fun failure() {
        clear()
        val granted = backend.access()
        emit(AndroidLocationState(if (granted == LocationAccess.None) LocationStatus.PermissionRequired
            else LocationStatus.Unavailable, granted))
    }

    private fun refresh() {
        try {
            val granted = backend.access()
            val denied = granted == LocationAccess.None ||
                options.provider == AndroidLocationProvider.Gps && granted != LocationAccess.Precise
            val active = if (denied) emptyList() else backend.providers(granted, options.provider)
            if (granted == access && active == providers && unsubscribe != null) return
            clear()
            access = granted
            providers = active
            val status = when {
                denied -> LocationStatus.PermissionRequired
                active.isEmpty() -> LocationStatus.Disabled
                else -> LocationStatus.Waiting
            }
            emit(AndroidLocationState(status, access))
            if (active.isEmpty()) return
            val id = epoch
            val remove = backend.listen(active, options) { sample ->
                if (id == epoch && running) receive(sample)
            }
            if (id == epoch && running) unsubscribe = remove else remove()
        } catch (_: SecurityException) {
            failure()
        } catch (_: IllegalArgumentException) {
            failure()
        } catch (_: IllegalStateException) {
            failure()
        }
    }

    private fun receive(sample: Sample) {
        if (backend.access() != access) return refresh()
        val measured = sample.elapsedNanos
        val age = backend.nowNanos() - measured
        if (measured <= newest || age < 0L) return
        newest = measured
        expire?.invoke()
        expire = null
        val remaining = options.maxAgeMillis * 1_000_000L - age
        if (remaining <= 0L) {
            emit(AndroidLocationState(LocationStatus.Stale, access))
            return
        }
        val id = epoch
        expire = backend.after((remaining - 1) / 1_000_000 + 1) {
            if (running && epoch == id && newest == measured) {
                if (backend.access() != access) refresh()
                else emit(AndroidLocationState(LocationStatus.Stale, access))
            }
        }
        emit(AndroidLocationState(LocationStatus.Available, access, sample.fix))
    }
}

// Normally use elapsed realtime exclusively. Some emulator GNSS providers put UTC
// nanoseconds in that field. Recognize only that specific clock mix-up and project
// it onto a fixed boot origin. Never assign a fresh receive time to a delayed fix.
internal class FixClock(wallMillis: Long, elapsedNanos: Long) {
    private val bootMillis = wallMillis - elapsedNanos / 1_000_000L

    fun elapsed(reportedNanos: Long, fixMillis: Long, nowNanos: Long): Long? {
        if (reportedNanos in 0..nowNanos) return reportedNanos
        if (reportedNanos < 0L || fixMillis < bootMillis || fixMillis <= 0L) return null
        val utc = reportedNanos / 1_000_000L
        if (fixMillis !in (utc - 1000)..(utc + 1000)) return null
        val millis = fixMillis - bootMillis
        if (millis !in 0..nowNanos / 1_000_000L) return null
        return millis * 1_000_000L
    }
}
