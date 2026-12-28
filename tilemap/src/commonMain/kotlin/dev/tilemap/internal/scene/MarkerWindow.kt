package dev.tilemap.internal.scene

import dev.tilemap.MarkerVirtualization
import dev.tilemap.internal.camera.Geometry
import kotlin.math.abs
import kotlin.math.floor

/**
 * One UI-thread index per session. Only the currently selected specs reach SceneReconciler.
 * Camera movement never re-runs the DSL, key selectors, projection or global clustering.
 */
internal class MarkerWindow {
    private class Entry(val id: String, val spec: MarkerSpec, val rank: Long) {
        val x = spec.placement.point.x
        val y = spec.placement.point.y
    }

    private var sequence = 0L
    private var ranks = HashMap<String,Long>()
    private var byX: List<Entry>? = null
    private var lines: DesiredScene = emptyMap()
    private var previous: DesiredScene = emptyMap()
    private var last: Geometry? = null
    private var level = Int.MIN_VALUE
    private var policy = MarkerVirtualization()

    fun order(id: String): Long = ranks.getValue(id)

    fun replace(
        scene: DesiredScene, settings: MarkerVirtualization, view: Geometry?, zoom: Double
    ): DesiredScene {
        policy = settings
        last = null
        val index = settings.enabled && scene.size >= settings.minCount
        val entries = if (index) ArrayList<Entry>(scene.size) else null
        val paths = if (index) linkedMapOf<String,SceneSpec>() else null
        val nextRanks = HashMap<String,Long>(scene.size)
        for ((id,spec) in scene) {
            when (spec) {
                is MarkerSpec -> {
                    val rank = ranks[id] ?: ++sequence
                    nextRanks[id] = rank
                    entries?.add(Entry(id,spec,rank))
                }
                is LineSpec -> paths?.put(id,spec)
            }
        }
        ranks = nextRanks
        if (entries == null || entries.size < settings.minCount) {
            byX = null
            lines = emptyMap()
            previous = scene
            return scene
        }
        entries.sortBy { it.x }
        byX = entries
        lines = checkNotNull(paths)
        return if (view == null) lines.also { previous = it } else select(entries,view,zoom)
    }

    /** A null result means the existing selection still covers the entire target rectangle. */
    fun move(view: Geometry, zoom: Double): DesiredScene? {
        val items = byX ?: return null
        val old = last
        if (old != null && old.frame == view.frame && level == floor(zoom + 1e-6).toInt()) {
            // Bound movement of BOTH edges, including simultaneous zoom and translation.
            val dx = abs(view.position.x - old.position.x) * old.sx
            val dy = abs(view.position.y - old.position.y) * old.sy
            val growth = abs(old.position.scale / view.position.scale - 1.0)
            val padding = policy.overscan.value.toDouble() * view.frame.insets.density
            val slack = 32.0 * view.frame.insets.density
            if (dx + growth * (view.frame.size.width / 2.0 + padding) <= slack &&
                dy + growth * (view.frame.size.height / 2.0 + padding) <= slack) return null
        }
        return select(items,view,zoom)
    }

    private fun select(items: List<Entry>, view: Geometry, zoom: Double): DesiredScene {
        last = view
        level = floor(zoom + 1e-6).toInt()
        val margin = (policy.overscan.value.toDouble() + 32.0) * view.frame.insets.density + 1.0
        // Use the physical canvas. Markers can extend into padding or beyond the map image.
        val halfWidth = (view.frame.size.width / 2.0 + margin) / view.sx
        val halfHeight = (view.frame.size.height / 2.0 + margin) / view.sy
        val left = view.position.x - halfWidth
        val right = view.position.x + halfWidth
        var low = 0
        var high = items.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (items[mid].x < left) low = mid + 1 else high = mid
        }
        val selected = ArrayList<Entry>()
        while (low < items.size) {
            val item = items[low++]
            if (item.x > right) break
            if (abs(item.y - view.position.y) > halfHeight) continue
            // A jump out can expose thousands of obsolete symbols while Default is grouping.
            // Keep already mounted symbols eligible but never expand that stale generation.
            val oldLevel = item.spec.clusterZoom
            if (oldLevel != null && oldLevel > level && previous[item.id] !is MarkerSpec) continue
            selected.add(item)
        }
        selected.sortBy { it.rank }
        val result = LinkedHashMap<String,SceneSpec>(selected.size + lines.size)
        result.putAll(lines)
        for (item in selected) result[item.id] = item.spec
        previous = result
        return result
    }
}
