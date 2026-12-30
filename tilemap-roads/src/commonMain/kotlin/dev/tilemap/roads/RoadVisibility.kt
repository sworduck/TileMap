package dev.tilemap.roads

import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tilemap.TileMapState
import dev.tilemap.ZoomRange

/**
 * Prepares only roads whose display zoom range contains the current fractional zoom.
 * For example, use `visibleAt = { ZoomRange(minZoom = it.minZoom) }`. An upper bound
 * can replace overview paths with detailed geometry. Equal priorities keep input order.
 * Zooming inside a band does not rescan the list. The spatial index still tracks the viewport.
 *
 * Use immutable items and stable selectors. New sets build their spatial index in the background. Recently visited
 * bands can reuse a bounded index after matching the current models and paths. Removed paths lose their hit targets while the new index builds.
 * For one range shared by the entire collection, [dev.tilemap.rememberZoomVisibility]
 * can instead guard the whole call. This API cannot filter roads baked into raster images.
 *
 * @param P Map coordinate type.
 * @param T Application road model.
 * @param state Camera passed to the map.
 * @param items Immutable list, snapshot state list or [RoadItems] for incremental replacements.
 * @param key Stable, non-blank ID unique in the visible scene. Called only for eligible items.
 * @param points Ordered path for an eligible road. Replace the list to edit it.
 * @param width Stroke width in dp.
 * @param hitTolerance Additional tap radius beyond the stroke.
 * @param overscan Margin retained outside the viewport.
 * @param grouping Optional motion-only batching of dense roads.
 * @param panCache Optional graphics cache for translations at a fixed scale.
 * @param simplification Optional display-only reduction for non-clickable opaque paths.
 * @param visibleAt Inclusive minimum and exclusive maximum per item. Prefer a few shared
 *     thresholds. Return a range from the model without reading the camera in this selector.
 */
@Composable
fun <P : Any, T : Any> rememberRoads(
    state: TileMapState<P>,
    items: List<T>,
    key: (T) -> String,
    points: (T) -> List<P>,
    width: Dp = 4.dp,
    hitTolerance: Dp = 12.dp,
    overscan: Dp = 32.dp,
    grouping: RoadGrouping? = null,
    panCache: RoadPanCache? = null,
    simplification: RoadSimplification? = null,
    visibleAt: (T) -> ZoomRange
): RoadLayer<P, T> = rememberVisibleRoads(state, items, key, points, width, hitTolerance, overscan,
    grouping, panCache, simplification, visibleAt, null)

@Composable
internal fun <P : Any, T : Any> rememberVisibleRoads(
    state: TileMapState<P>,
    items: List<T>,
    key: (T) -> String,
    points: (T) -> List<P>,
    width: Dp = 4.dp,
    hitTolerance: Dp = 12.dp,
    overscan: Dp = 32.dp,
    grouping: RoadGrouping? = null,
    panCache: RoadPanCache? = null,
    simplification: RoadSimplification? = null,
    visibleAt: (T) -> ZoomRange,
    prepareAtZoom: Double?
): RoadLayer<P, T> {
    val snapshot = if (items is SnapshotStateList<T>) items.toList() else items
    val memory = remember(visibleAt) { VisibilityMemory<T>() }
    val plan by remember(snapshot, memory) {
        derivedStateOf { RoadBands.create(snapshot, visibleAt, memory.last) }
    }
    val bands = plan
    val band by remember(state, bands) {
        derivedStateOf(structuralEqualityPolicy()) { bands.band(state.zoom) }
    }
    val selected = remember(snapshot, bands, band) { bands.select(snapshot, band, memory.last) }
    SideEffect { memory.last = selected }
    val source = remember(snapshot, bands, key, points) { Any() }
    val preparation = if (prepareAtZoom != null && snapshot.size <= 12000) {
        remember(source, band, prepareAtZoom) {
            val target = bands.band(prepareAtZoom)
            if (target == band) null else Preparation(snapshot, bands, target)
        }
    } else null
    return rememberRoadLayer(
        state, selected.items, key, points, width, hitTolerance, overscan, grouping, panCache,
        simplification, selected.sourceIndices, source, band, preparation
    )
}

private class VisibilityMemory<T : Any> {
    var last: RoadSelection<T>? = null
}

// Only retain one committed version. A skipped or abandoned composition cannot become a parent.
internal class RoadSelection<T : Any>(
    val bands: RoadBands, val band: Int, val version: Any?, val sourceIndices: IntArray,
    val items: List<T>
)

internal class RoadBands private constructor(
    private val ranges: List<ZoomRange>, private val observed: Boolean
) {
    private val stops = buildSet {
        for (range in ranges) {
            if (range.minZoom.isFinite()) add(range.minZoom + 0.0)
            if (range.maxZoom.isFinite()) add(range.maxZoom + 0.0)
        }
    }.toDoubleArray().apply { sort() }

    // Upper bound includes every interval starting here and excludes every one ending here.
    fun band(zoom: Double): Int {
        var lo = 0
        var hi = stops.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (stops[mid] <= zoom) lo = mid + 1 else hi = mid
        }
        return lo
    }

    fun <T : Any> select(items: List<T>, band: Int, previous: RoadSelection<T>?): RoadSelection<T> {
        val pages = items as? RoadItems<T>
        if (pages != null && pages.change >= 0 && previous != null && previous.bands === this &&
            previous.band == band && previous.version === pages.parent && previous.items is RoadItems
        ) {
            val slot = previous.sourceIndices.binarySearch(pages.change)
            val next = if (slot < 0) previous.items else previous.items.updated(slot, pages[pages.change])
            return RoadSelection(this, band, pages.version, previous.sourceIndices, next)
        }
        val zoom = if (band == 0) -Double.MAX_VALUE else stops[band - 1]
        // Keep only source ordinals, never the models or paths of a previous band.
        val indices = IntArray(items.size)
        var count = 0
        for (i in ranges.indices) {
            if (zoom in ranges[i]) indices[count++] = i
        }
        if (count == items.size) return RoadSelection(this, band, pages?.version, indices, items)
        val visible = indices.copyOf(count)
        val result = if (items is RandomAccess) List(count) { items[visible[it]] }
            else items.filterIndexed { i, _ -> zoom in ranges[i] }
        val filtered = if (pages != null) RoadItems(result) else result
        return RoadSelection(this, band, pages?.version, visible, filtered)
    }

    companion object {
        fun <T : Any> create(
            items: List<T>, visibleAt: (T) -> ZoomRange, previous: RoadSelection<T>?
        ): RoadBands {
            val prior = previous?.bands
            var reads = false
            // Snapshot-backed classifiers may change without an item replacement. Re-read
            // every dependency in that case, just as RoadInput does for keys and paths.
            return Snapshot.observe(readObserver = { reads = true }) {
                if (items is RoadItems && items.change >= 0 && previous != null &&
                    items.parent === previous.version && prior != null && !prior.observed &&
                    prior.ranges is RoadItems
                ) {
                    val i = items.change
                    val range = visibleAt(items[i])
                    if (!reads) {
                        if (prior.ranges[i] == range) return@observe prior
                        return@observe RoadBands(prior.ranges.updated(i, range), false)
                    }
                }
                val ranges = items.map(visibleAt)
                RoadBands(if (items is RoadItems) RoadItems(ranges) else ranges, reads)
            }
        }
    }
}

// A cache belongs to a single unmodified source, projection and pair of selectors.
// Re-read selectors normally, including snapshot dependencies. Only reuse a tree when
// every published ID, item and immutable path still corresponds to its original ordinal.
internal class RoadBandCache<P : Any, T : Any> {
    private val entries = linkedMapOf<Int, RoadIndex<P,T>>()
    private var size = 0

    // Speculation may only use spare capacity. Never evict a visited band for it.
    fun canPrepare(band: Int) = band !in entries && entries.size < 3 && size <= 20000 - 512
    fun fits(count: Int) = count in 512..12000 && size + count <= 20000
    fun accepts(input: RoadInput<P,T>): Boolean {
        var points = 0L
        for (row in input.records) {
            points += row.path.size
            if (points > 48000L) return false
        }
        return true
    }

    fun match(band: Int, request: RoadInput<P,T>): RoadIndex<P,T>? {
        val candidate = entries[band] ?: return null
        val prior = candidate.input.records
        val rows = request.records
        if (prior.size != rows.size) return null
        for (i in rows.indices) {
            val a = prior[i]
            val b = rows[i]
            if (a !== b && (a.item !== b.item || a.path !== b.path || a.id != b.id)) return null
        }
        return candidate
    }

    fun put(band: Int, index: RoadIndex<P,T>) {
        val rows = index.input.records
        if (rows.size !in 512..12000) return
        val previous = entries.remove(band)
        if (previous !== index) {
            if (previous != null) size -= previous.input.records.size
            if (!accepts(index.input)) return
            while (entries.size >= 3 || size + rows.size > 20000) {
                size -= entries.remove(entries.keys.first())!!.input.records.size
            }
            size += rows.size
        }
        entries[band] = index
    }
}
