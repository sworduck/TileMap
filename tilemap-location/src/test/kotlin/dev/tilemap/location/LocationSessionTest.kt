package dev.tilemap.location

import dev.tilemap.GeoPoint
import dev.tilemap.UserLocation
import org.junit.Assert.*
import org.junit.Test

class LocationSessionTest {
    private class Simulated : LocationBackend {
        var precision = LocationAccess.Precise
        var names = listOf("gps")
        var clock = 60_000_000_000L
        var watchers = 0
        var active = 0
        var subscriptions = 0
        var denied = false
        var unavailable = false
        var first: Sample? = null
        lateinit var change: () -> Unit
        lateinit var update: (Sample) -> Unit
        val delays = linkedMapOf<() -> Unit, Long>()
        override fun access() = precision
        override fun providers(access: LocationAccess, policy: AndroidLocationProvider): List<String> {
            check(!unavailable)
            return names
        }
        override fun nowNanos() = clock
        override fun watch(onChange: () -> Unit): () -> Unit {
            watchers++
            change = onChange
            return { watchers-- }
        }
        override fun listen(providers: List<String>, options: AndroidLocationOptions, update: (Sample) -> Unit): () -> Unit {
            if (denied) {
                precision = LocationAccess.None
                throw SecurityException()
            }
            subscriptions++
            active++
            this.update = update
            if (options.useLastKnown) first?.let(update)
            return { active-- }
        }
        override fun after(millis: Long, action: () -> Unit): () -> Unit {
            delays[action] = millis
            return { delays.remove(action) }
        }
    }

    private val fake = Simulated()
    private val options = AndroidLocationOptions()
    private val events = mutableListOf<AndroidLocationState>()
    private val session = LocationSession(fake, options) { events.add(it) }
    private fun fix(ageMs: Long, bearing: Double? = null, accuracy: Double = 10.0) =
        Sample(UserLocation(GeoPoint(40.0, 8.0), accuracy, bearing, ageMs), fake.clock - ageMs * 1_000_000)
    private fun expect(status: LocationStatus) {
        assertEquals(status, events.last().status)
        assertEquals(status == LocationStatus.Available, events.last().location != null)
    }

    @Test fun monotonicOrderingAndExpiryDespiteWallClockRollback() {
        fake.first = fix(30000)
        session.start()
        expect(LocationStatus.Stale)
        fake.update(fix(500, 359.0))
        expect(LocationStatus.Available)
        val timer = fake.delays.keys.single()
        assertEquals(29500L, fake.delays[timer])
        val n = events.size
        fake.update(fix(500, 40.0))
        fake.update(fix(900, 45.0))
        fake.update(fix(-100, 50.0))
        assertEquals(n, events.size)
        fake.update(fix(250, 0.0, 2000.0))
        timer()
        assertEquals(0.0, events.last().location?.bearingDegrees)
        assertEquals(2000.0, events.last().location?.accuracyMeters)
        fake.delays.keys.single().invoke()
        expect(LocationStatus.Stale)
        fake.update(fix(100))
        expect(LocationStatus.Available)
        assertNull(events.last().location?.bearingDegrees)
        session.stop()
        assertTrue(fake.delays.isEmpty())
    }

    @Test fun permissionProviderAndPrecisionChangeClearOldFixes() {
        fake.precision = LocationAccess.None
        session.start()
        expect(LocationStatus.PermissionRequired)
        assertEquals(0, fake.active)
        fake.precision = LocationAccess.Approximate
        fake.names = emptyList()
        fake.change()
        expect(LocationStatus.Disabled)
        fake.names = listOf("network")
        fake.change()
        expect(LocationStatus.Waiting)
        fake.update(fix(200, null, 1200.0))
        assertEquals(LocationAccess.Approximate, events.last().access)
        val old = fake.update
        fake.names = emptyList()
        fake.change()
        expect(LocationStatus.Disabled)
        assertEquals(0, fake.active)
        fake.names = listOf("gps")
        fake.precision = LocationAccess.Precise
        fake.change()
        old(fix(0))
        expect(LocationStatus.Waiting)
        fake.update(fix(20))
        expect(LocationStatus.Available)
        fake.precision = LocationAccess.None
        fake.update(fix(10))
        expect(LocationStatus.PermissionRequired)
        assertEquals(0, fake.active)
        session.stop()
    }

    @Test fun pauseResumeDisposalAndObsoleteCallbacks() {
        repeat(30) {
            session.start()
            session.start()
            fake.change()
            assertEquals(it + 1, fake.subscriptions)
            assertEquals(1, fake.watchers)
            assertEquals(1, fake.active)
            fake.update(fix(20))
            val queued = fake.update
            val broadcast = fake.change
            val timeout = fake.delays.keys.single()
            session.stop()
            session.stop()
            assertTrue(fake.delays.isEmpty())
            assertEquals(0, fake.watchers)
            assertEquals(0, fake.active)
            queued(fix(1))
            broadcast()
            timeout()
            expect(LocationStatus.Inactive)
        }
    }

    @Test fun failuresAndRevocationWhileIdle() {
        fake.unavailable = true
        session.start()
        expect(LocationStatus.Unavailable)
        fake.unavailable = false
        fake.denied = true
        fake.change()
        expect(LocationStatus.PermissionRequired)
        fake.denied = false
        fake.precision = LocationAccess.Precise
        fake.change()
        fake.update(fix(20))
        fake.precision = LocationAccess.None
        fake.delays.keys.single().invoke()
        expect(LocationStatus.PermissionRequired)
        assertEquals(0, fake.active)
        session.stop()
    }

    @Test fun explicitGpsRequiresFinePermissionAndNeverUpgradesIt() {
        fake.precision = LocationAccess.Approximate
        val gps = LocationSession(fake, options.copy(provider = AndroidLocationProvider.Gps)) { events.add(it) }
        gps.start()
        expect(LocationStatus.PermissionRequired)
        assertEquals(LocationAccess.Approximate, events.last().access)
        assertEquals(0, fake.subscriptions)
        fake.precision = LocationAccess.Precise
        fake.change()
        expect(LocationStatus.Waiting)
        gps.stop()
    }

    @Test fun recoverUtcInElapsedFieldWithoutRefreshingStaleOrFutureFixes() {
        val wall = 1_798_431_914_000L
        val clock = FixClock(wall, fake.clock)
        fun corrected(time: Long) = clock.elapsed(time * 1_000_000L, time, fake.clock)
        assertEquals(fake.clock, corrected(wall))
        assertEquals(20_000_000_000L, corrected(wall - 40_000))
        assertEquals(200L, clock.elapsed(200L, wall + 86_400_000L, fake.clock))
        assertNull(corrected(wall + 1))
        assertNull(corrected(wall - 65_000))
        assertNull(clock.elapsed(fake.clock + 9_000, wall, fake.clock))
        assertNull(clock.elapsed(-1L, wall, fake.clock))
        session.start()
        fake.update(Sample(UserLocation(GeoPoint(0.0, 0.0)), corrected(wall - 40_000)!!))
        expect(LocationStatus.Stale)
        session.stop()
    }

    @Test fun courseNeedsValidMotionAndQuality() {
        assertNull(reliableBearing(options, null, 10f, 1f))
        assertNull(reliableBearing(options, 0f, 0.1f, 1f))
        assertNull(reliableBearing(options, 45f, 10f, 90f))
        assertNull(reliableBearing(options, 360f, 10f, 1f))
        assertNull(reliableBearing(options, Float.NaN, 10f, null))
        assertEquals(359.0, reliableBearing(options, 359f, 3f, null))
        assertEquals(0.0, reliableBearing(options, 0f, 2f, 4f))
        assertThrows(IllegalArgumentException::class.java) { options.copy(maxAgeMillis = 0) }
        assertThrows(IllegalArgumentException::class.java) { options.copy(minDistanceMeters = Float.NaN) }
    }
}
