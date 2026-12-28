package dev.tilemap.internal.scene

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import dev.tilemap.UnitPoint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import kotlin.time.TimeSource

// Commands describe paint and geometry only. Read the latest input from desired at tap time.
private fun LineSpec.sameDrawing(other: LineSpec) =
    color == other.color && width == other.width && z == other.z && points == other.points

private fun LineSpec.withoutHandler() = if (click == null) this else copy(click = null)

internal class SceneInvariant(message: String) : IllegalStateException(message)

internal interface LineBackend {
    fun setLineOrder(ids: List<String>) {}
    fun addLine(id: String, line: LineSpec)
    fun updateLine(id: String, points: List<UnitPoint>?, color: Color?, width: Dp?, z: Float?)
    fun removeLine(id: String)
}

/**
 * Confined to the UI thread. The queue stores keys only. Even a pending addition must take
 * its renderer and callback from the newest snapshot, never from the plan that scheduled it.
 */
internal class SceneReconciler(private val backend: LineBackend, val router: EventRouter,
                               private val metrics: dev.tilemap.internal.MapMetrics? = null,
                               private val order: ((String) -> Long)? = null) {
    private enum class Kind { Remove, Update, Add }
    private data class Operation(val kind: Kind, val id: String)
    private val applied = linkedMapOf<String, MarkerSlot>()
    // The ordered map owns membership. Publish at most one list per structural batch.
    // Moving a marker only invalidates the placement of its existing slot.
    private val published = mutableStateOf<List<MarkerSlot>>(emptyList(), referentialEqualityPolicy())
    val markers: State<List<MarkerSlot>> get() = published
    private val lines = linkedMapOf<String, LineSpec>()
    private var lineOrder = emptyList<String>()
    private var desired: DesiredScene = emptyMap()
    private var queue = ArrayDeque<Operation>()
    val pending get() = queue.isNotEmpty()
    var generation = 0L
        private set

    fun submit(next: DesiredScene, gestures: Boolean) {
        var replan = next.size != desired.size
        var ids: ArrayList<String>? = null
        for ((key,spec) in next) {
            if (spec is LineSpec) {
                if (ids == null) ids = ArrayList()
                ids.add(key)
            }
            if (replan) continue
            val old = desired[key]
            replan = when (spec) {
                is LineSpec -> old !is LineSpec || !spec.sameDrawing(old)
                is MarkerSpec -> old !is MarkerSpec || spec.placement != old.placement
            }
        }
        // A line can leave the window and be added again after its neighbours.
        // Drawing and exact hit ties must follow the declared order, not insertion time.
        val order = ids.orEmpty()
        if (order != lineOrder) {
            lineOrder = order
            backend.setLineOrder(order)
        }
        desired = next
        router.gestures = gestures
        for ((key, slot) in applied) {
            if (!slot.active) continue
            val spec = next[key] as? MarkerSpec
            if (spec == null) router.remove(slot) else slot.update(spec, gestures)
        }
        if (!replan) return

        generation++
        // Replan against actual membership, but retain the age of work still required.
        // Starting every frame at the first moving id starves all later additions.
        val previous = queue.takeIf { it.isNotEmpty() }
        if (previous != null) {
            metrics?.let { it.discarded++; it.resizeQueue(-previous.size) }
            queue = ArrayDeque()
        }
        // Retired instances must be removed even if their public ID was added again in the meantime.
        for ((key, slot) in applied) {
            if (!slot.active) queue.addLast(Operation(Kind.Remove, key))
        }
        for (key in lines.keys) {
            if (next[key] !is LineSpec) queue.addLast(Operation(Kind.Remove, key))
        }
        // The common case has no backlog and appends directly, without a set.
        val work: MutableCollection<Operation> = if (previous == null) queue else linkedSetOf()
        for ((key, slot) in applied) {
            if (!slot.active) continue
            val spec = next.getValue(key) as MarkerSpec
            if (slot.placement != spec.placement) {
                work.add(Operation(Kind.Update, key))
            }
        }
        for ((key, line) in lines) {
            val spec = next[key] as? LineSpec ?: continue
            if (!spec.sameDrawing(line)) work.add(Operation(Kind.Update, key))
        }
        for ((key, spec) in next) {
            val exists = when (spec) {
                is MarkerSpec -> applied[key]?.active == true
                is LineSpec -> key in lines
            }
            if (!exists) work.add(Operation(Kind.Add, key))
        }
        if (previous != null) {
            // Removals above always precede a replacement, even for a reused public id.
            // Commands only contain the key and kind. applyBatch reads the newest spec.
            for (op in previous) if (work.remove(op)) queue.addLast(op)
            queue.addAll(work)
        }
        metrics?.resizeQueue(queue.size)
    }

    // A single writer owns this loop. It only yields between batches, never half-way through a key.
    fun applyBatch(limit: Int = 128, budgetNanos: Long = 3_000_000) {
        val start = TimeSource.Monotonic.markNow()
        val version = generation
        var membershipChanged = false
        var count = 0
        try {
            while (pending && generation == version && count < limit) {
                val op = queue.removeFirst()
                count++
                val id = op.id
                when (op.kind) {
                    Kind.Remove -> if (id in lines) {
                        backend.removeLine(id)
                        lines.remove(id)
                    } else {
                        applied.remove(id)
                        membershipChanged = true
                    }
                    Kind.Add -> when (val spec = desired.getValue(id)) {
                        is LineSpec -> {
                            backend.addLine(id, spec)
                            lines[id] = spec.withoutHandler()
                        }
                        is MarkerSpec -> {
                            applied[id] = router.register(spec, order?.invoke(id))
                            membershipChanged = true
                        }
                    }
                    Kind.Update -> when (val spec = desired.getValue(id)) {
                        is MarkerSpec -> applied.getValue(id).placement = spec.placement
                        is LineSpec -> {
                            val old = lines.getValue(id)
                            backend.updateLine(id, spec.points.takeUnless { it == old.points },
                                spec.color.takeUnless { it == old.color }, spec.width.takeUnless { it == old.width },
                                spec.z.takeUnless { it == old.z })
                            lines[id] = spec.withoutHandler()
                        }
                    }
                }
                if (start.elapsedNow().inWholeNanoseconds >= budgetNanos) break
            }
        } finally {
            if (membershipChanged) published.value = if (order == null) applied.values.toList()
                else applied.values.sortedBy { it.order }
            metrics?.batch(start, count)
        }
    }

    fun findLine(point: UnitPoint, view: dev.tilemap.internal.camera.Geometry): LineSpec? {
        val hit = LineHit(point, view)
        for (id in lineOrder) {
            val line = lines[id] ?: continue
            val current = desired[id] as? LineSpec ?: continue
            if (current.points === line.points || current.points == line.points) hit.test(current)
        }
        return hit.winner
    }

    fun selectLine(point: UnitPoint, view: dev.tilemap.internal.camera.Geometry): Boolean {
        val action = findLine(point, view)?.click ?: return false
        action(point)
        return true
    }

    fun close() {
        generation++
        if (queue.isNotEmpty()) metrics?.let { it.discarded++; it.resizeQueue(-queue.size) }
        queue.clear()
        applied.values.forEach(router::remove)
        applied.clear()
        published.value = emptyList()
        lines.clear()
        lineOrder = emptyList()
        desired = emptyMap()
    }
}
