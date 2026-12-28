package dev.tilemap.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.tilemap.GeoPoint
import dev.tilemap.UserLocation

/**
 * Observes Android's LocationManager while this composable is enabled and RESUMED.
 * It never displays a permission dialog. Declare and request foreground location in
 * the app, then enable collection. Permission and provider availability are checked
 * again on resume. A pause or removal cancels requests and discards the current fix.
 *
 * Use the returned [AndroidLocationState.location] in dev.tilemap.userLocation.
 * Automatic mode uses the network provider and, with fine access, GPS. The platform
 * fused provider is a fallback on API 31+. No Google SDK is required.
 *
 * @param enabled Subscribe while the screen is resumed. False clears any current position.
 * @param options Timing, distance, cached fix and bearing preferences.
 */
@Composable
fun rememberAndroidLocation(
    enabled: Boolean = true,
    options: AndroidLocationOptions = AndroidLocationOptions()
): AndroidLocationState {
    val context = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    val backend = remember(context) { AndroidBackend(context) }
    var result by remember(owner, backend, enabled, options) {
        mutableStateOf(AndroidLocationState(LocationStatus.Inactive))
    }
    if (enabled) DisposableEffect(owner, backend, options) {
        val session = LocationSession(backend, options) { result = it }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> session.start()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_DESTROY -> session.stop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            session.stop()
        }
    }
    return result
}

private class AndroidBackend(private val context: Context) : LocationBackend {
    private val main = Handler(Looper.getMainLooper())
    private val manager get() = checkNotNull(context.getSystemService(LocationManager::class.java))

    override fun access(): LocationAccess {
        fun has(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        return when {
            has(Manifest.permission.ACCESS_FINE_LOCATION) -> LocationAccess.Precise
            has(Manifest.permission.ACCESS_COARSE_LOCATION) -> LocationAccess.Approximate
            else -> LocationAccess.None
        }
    }

    override fun providers(access: LocationAccess, policy: AndroidLocationProvider): List<String> {
        val service = manager
        if (Build.VERSION.SDK_INT >= 28 && !service.isLocationEnabled) return emptyList()
        if (policy == AndroidLocationProvider.Fused && Build.VERSION.SDK_INT < 31)
            error("Platform fusion requires Android 12")
        return buildList {
            if ((policy == AndroidLocationProvider.Automatic || policy == AndroidLocationProvider.Gps) &&
                access == LocationAccess.Precise && service.isProviderEnabled(LocationManager.GPS_PROVIDER)
            ) add(LocationManager.GPS_PROVIDER)
            if ((policy == AndroidLocationProvider.Automatic || policy == AndroidLocationProvider.Network) &&
                service.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            ) add(LocationManager.NETWORK_PROVIDER)
            if (isEmpty() && Build.VERSION.SDK_INT >= 31 &&
                (policy == AndroidLocationProvider.Automatic || policy == AndroidLocationProvider.Fused) &&
                service.isProviderEnabled(LocationManager.FUSED_PROVIDER)
            ) add(LocationManager.FUSED_PROVIDER)
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun watch(onChange: () -> Unit): () -> Unit {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = onChange()
        }
        val filter = IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION).apply {
            addAction(LocationManager.MODE_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(receiver, filter)
        return { context.unregisterReceiver(receiver) }
    }

    // Access is checked immediately before subscription and on callbacks. The session also
    // handles SecurityException if permission changes between the check and the platform call.
    @SuppressLint("MissingPermission")
    override fun listen(
        providers: List<String>, options: AndroidLocationOptions, update: (Sample) -> Unit
    ): () -> Unit {
        val service = manager
        val clock = FixClock(System.currentTimeMillis(), nowNanos())
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                location.sample(options, clock)?.let(update)
            }
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
            @Deprecated("Unused by Android")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        fun remove() {
            try { service.removeUpdates(listener) } catch (_: SecurityException) {
                // A revoked permission can invalidate the listener on the system side.
            }
        }
        var success = false
        try {
            for (provider in providers) {
                service.requestLocationUpdates(provider, options.intervalMillis, options.minDistanceMeters,
                    listener, Looper.getMainLooper())
            }
            if (options.useLastKnown) providers.mapNotNull { service.getLastKnownLocation(it)?.sample(options, clock) }
                .maxByOrNull { it.elapsedNanos }?.let(update)
            success = true
            return ::remove
        } finally {
            if (!success) remove()
        }
    }

    override fun nowNanos() = SystemClock.elapsedRealtimeNanos()

    override fun after(millis: Long, action: () -> Unit): () -> Unit {
        val task = Runnable(action)
        main.postDelayed(task, millis)
        return { main.removeCallbacks(task) }
    }
}

private fun Location.sample(options: AndroidLocationOptions, clock: FixClock): Sample? {
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || elapsedRealtimeNanos < 0) return null
    val error = if (Build.VERSION.SDK_INT >= 26 && hasBearingAccuracy()) bearingAccuracyDegrees else null
    val course = reliableBearing(options, if (hasBearing()) bearing else null,
        if (hasSpeed()) speed else null, error)
    val radius = if (hasAccuracy() && accuracy.isFinite() && accuracy >= 0) accuracy.toDouble() else null
    val stamp = clock.elapsed(elapsedRealtimeNanos, time, SystemClock.elapsedRealtimeNanos()) ?: return null
    return Sample(UserLocation(GeoPoint(latitude, longitude), radius, course, time), stamp)
}

internal fun reliableBearing(
    options: AndroidLocationOptions, bearing: Float?, speed: Float?, error: Float?
): Double? {
    if (bearing == null || bearing !in 0f..<360f || speed == null || !speed.isFinite() ||
        speed < options.minBearingSpeedMetersPerSecond || error != null && error !in 0f..options.maxBearingErrorDegrees
    ) return null
    return bearing.toDouble()
}
