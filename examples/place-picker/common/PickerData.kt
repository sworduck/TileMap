package example

import androidx.compose.runtime.*
import dev.tilemap.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

internal data class Place<P : Any>(val id: String, val name: String, val point: P, val open: Boolean = true)

internal class Site<P : Any>(
    val folder: String, val space: MapSpace<P>, val center: P, val zoom: Double, val places: List<Place<P>>
) {
    fun inside(point: P, bounds: MapBounds<P>): Boolean {
        val p = space.project(point)
        val a = space.project(bounds.topLeft)
        val b = space.project(bounds.bottomRight)
        return p.x in a.x..b.x && p.y in a.y..b.y
    }
}

internal fun city(large: Boolean): Site<GeoPoint> {
    val places = listOf(
        Place("a", "У реки", GeoPoint(12.0, 0.0)),
        Place("b", "Почта", GeoPoint(12.0, 0.0), false),
        Place("c", "Сад", GeoPoint(27.0, -37.0)),
        Place("d", "Маяк", GeoPoint(-22.0, 42.0)),
        Place("e", "Рынок", GeoPoint(-29.0, -26.0), false),
        Place("f", "Сквер", GeoPoint(32.0, 37.0))
    )
    val extra = if (!large) emptyList() else List(994) { i ->
        Place("local-$i", "Пункт " + (i + 7), GeoPoint(i * 47 % 129 - 64.0, i * 13 % 271 - 135.0), i % 3 != 0)
    }
    return Site("city", WebMercatorSpace(0..3), GeoPoint(0.0, 0.0), 3.0, places + extra)
}

internal fun floor(number: Int): Site<PixelPoint> {
    val name = if (number == 1) "floor" else "floor2"
    // The same IDs intentionally refer to different physical locations on the two floors.
    val places = if (number == 1) listOf(
        Place("a", "Приёмка", PixelPoint(350.0, 445.0)),
        Place("b", "Сортировка", PixelPoint(520.0, 570.0)),
        Place("c", "Хранение", PixelPoint(718.0, 380.0), false)
    ) else listOf(
        Place("a", "Отгрузка", PixelPoint(644.0, 608.0)),
        Place("b", "Упаковка", PixelPoint(358.0, 410.0)),
        Place("c", "Возвраты", PixelPoint(390.0, 680.0), false)
    )
    return Site(name, PixelSpace(name, 1024, 1024, 1), PixelPoint(512.0, 512.0), 0.0, places)
}

/** Keep the last successful value on failure. Only the newest request can replace it. */
internal class PickerRequest<T>(initial: T) {
    var value by mutableStateOf(initial)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var generation = 0

    suspend fun load(read: suspend () -> T) {
        val token = ++generation
        loading = true
        failed = false
        try {
            val data = read()
            currentCoroutineContext().ensureActive()
            if (generation == token) value = data
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            if (generation == token) failed = true
        } finally {
            if (generation == token) loading = false
        }
    }
}

internal enum class Fault { Normal, Slow, Missing, Error, Invalid }

internal class Fixture {
    var fault by mutableStateOf(Fault.Normal)
        private set
    var revision by mutableIntStateOf(0)
        private set
    fun set(next: Fault) {
        fault = next
        revision++
    }

    suspend fun waitForResponse(mode: Fault) {
        delay(if (mode == Fault.Slow) 5000 else 80)
        if (mode == Fault.Error) error("Simulated provider failure")
    }
}

internal fun <P : Any> Site<P>.tiles(
    read: (String) -> ByteArray, zones: Boolean, fixture: Fixture
): TileSource<P> = TileSource(folder + if (zones) "-zones" else "-base", space) { tile ->
    val mode = fixture.fault
    if (mode != Fault.Normal) fixture.waitForResponse(mode)
    when {
        mode == Fault.Missing -> null
        mode == Fault.Invalid -> byteArrayOf(1,2,3)
        zones && (tile.x + tile.y) % 3 != 0 -> null
        zones -> read("zone.png")
        else -> read("$folder/${tile.z}/${tile.x}/${tile.y}.png")
    }
}
