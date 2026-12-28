package dev.tilemap

import kotlin.math.*

internal const val MAX_RASTER_EDGE = 4096
private const val LIMIT = 85.0511287798066

internal fun failArchive(reason: MbTilesError): Nothing = throw MbTilesException(reason)

internal fun TileId.storedRow(range: IntRange, rows: MbTilesRows): Int? {
    if (z !in range || z !in 0..30) return null
    val side = 1L shl z
    if (x >= side || y >= side) return null
    return if (rows == MbTilesRows.Xyz) y else (side - 1 - y).toInt()
}

internal fun rasterFormat(value: String): MbTilesFormat = when (value.trim().lowercase()) {
    "png", "image/png" -> MbTilesFormat.Png
    "jpg", "jpeg", "image/jpeg" -> MbTilesFormat.Jpeg
    "webp", "image/webp" -> MbTilesFormat.WebP
    else -> failArchive(MbTilesError.UnsupportedFormat)
}

private fun String?.coordinates(count: Int): List<Double>? {
    val parts = this?.split(',', limit = count + 1) ?: return null
    if (parts.size != count) return null
    return parts.map { it.trim().toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null }
}

internal fun parseBounds(value: String?): MapBounds<GeoPoint>? {
    val (w, s, e, n) = value.coordinates(4) ?: return null
    if (w !in -180.0..180.0 || e !in -180.0..180.0 || w >= e ||
        s !in -90.0..90.0 || n !in -90.0..90.0 || s >= n || s >= LIMIT || n <= -LIMIT) return null
    return MapBounds(GeoPoint(min(n, LIMIT), w), GeoPoint(max(s, -LIMIT), e))
}

internal class StartView(val point: GeoPoint, val zoom: Double)

internal fun startView(
    value: String?,
    info: MbTilesInfo,
    sample: TileId,
    available: (TileId) -> Boolean
): StartView {
    val range = info.zoomRange
    fun candidate(p: GeoPoint, zoom: Double): StartView? {
        val z = ceil(zoom).toInt()
        val side = 1 shl z
        val x = (p.longitude + 180) / 360
        val y = .5 - asinh(tan(p.latitude * PI / 180)) / (2 * PI)
        val id = TileId(z, (x * side).toInt().coerceIn(0, side - 1), (y * side).toInt().coerceIn(0, side - 1))
        return if (available(id)) StartView(p, zoom) else null
    }
    value.coordinates(3)?.let { (lon, lat, zoom) ->
        if (lon in -180.0..180.0 && lat in -90.0..90.0) {
            val point = GeoPoint(lat.coerceIn(-LIMIT, LIMIT), lon)
            candidate(point, zoom.coerceIn(range.first.toDouble(), range.last.toDouble()))?.let { return it }
        }
    }
    info.bounds?.let { (nw, se) ->
        val middle = GeoPoint((nw.latitude + se.latitude) / 2, (nw.longitude + se.longitude) / 2)
        candidate(middle, range.first.toDouble())?.let { return it }
    }
    // A partial archive without a center may be thousands of tiles away from (0, 0).
    val side = (1L shl sample.z).toDouble()
    val latitude = atan(sinh(PI * (1 - 2 * (sample.y + .5) / side))) * 180 / PI
    return StartView(GeoPoint(latitude, (sample.x + .5) * 360 / side - 180), sample.z.toDouble())
}

// Lazily try the first page, the far edge (including the opposite end of a dense single
// level), then lower distinct levels. No OFFSET scan. At most 5 pages and 24 BLOB reads.
internal fun sampleAddresses(
    levels: IntRange, page: (IntRange, Boolean) -> List<TileId>
): Sequence<TileId> = sequence {
    val first = page(levels, false)
    if (first.isEmpty()) failArchive(MbTilesError.Empty)
    yieldAll(first)
    if (first.size < 8) return@sequence
    val seen = first.toMutableSet()
    var upper = levels.last
    repeat(4) {
        if (upper < levels.first) return@sequence
        val tail = page(levels.first..upper, true)
        for (id in tail) if (seen.add(id)) yield(id)
        if (tail.size < 4) return@sequence
        upper = tail.last().z - 1
    }
}

// The seek cursor is in database order, including stored TMS rows. The seen set only
// contains the fast probes. Never retain a growing list of IDs during an exhaustive pass.
internal class ArchiveCandidate(val stored: TileId, val bytes: Long)

internal fun recoveryAddresses(
    search: MbTilesSearch, options: MbTilesOptions, levels: IntRange, seen: Set<TileId>,
    page: (after: TileId?, limit: Int) -> List<ArchiveCandidate>
): Sequence<TileId> = sequence {
    var rows = search.maxAdditionalTiles?.toLong() ?: Long.MAX_VALUE
    var bytes = search.maxAdditionalBytes ?: Long.MAX_VALUE
    var last: TileId? = null
    while (rows > 0 && bytes > 0) {
        val limit = minOf(rows, 64L).toInt()
        val candidates = page(last, limit)
        for (entry in candidates) {
            val stored = entry.stored
            val y = stored.storedRow(levels, options.rows) ?: continue
            val id = stored.copy(y = y)
            if (id in seen) continue
            rows--
            if (entry.bytes <= 0 || entry.bytes > options.maxTileBytes || entry.bytes > bytes) continue
            bytes -= entry.bytes
            yield(id)
        }
        if (candidates.size < limit) break
        last = candidates.last().stored
    }
}
