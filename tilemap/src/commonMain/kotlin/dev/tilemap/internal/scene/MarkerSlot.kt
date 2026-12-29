package dev.tilemap.internal.scene

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.tilemap.internal.camera.Geometry
import kotlin.math.roundToInt

/** One registration, independent of the item's public ID and subsequent renderers. */
internal class MarkerSlot(
    val token: Long,
    private val router: EventRouter,
    spec: MarkerSpec,
    interactive: Boolean,
    val order: Long = token
) {
    var placement by mutableStateOf(spec.placement)
    var size by mutableStateOf(IntSize.Zero)
        private set
    var active = true
        private set
    var action = spec.click
        private set

    var drag = spec.drag
        private set

    private var icon by mutableStateOf<Icon?>(spec.icon)
    private var description by mutableStateOf(spec.description)
    private var clickable by mutableStateOf(spec.click != null)
    private var gestures by mutableStateOf(interactive)

    fun update(next: MarkerSpec, interactive: Boolean) {
        if (drag != null || next.drag != null) {
            router.drag.changed(this, next.drag)
            if ((drag == null) != (next.drag == null)) router.dragCount += if (next.drag == null) -1 else 1
            drag = next.drag
        }
        action = next.click
        icon = next.icon
        if ((description == null) != (next.description == null)) {
            router.setDescribed(this, next.description != null)
        }
        description = next.description
        clickable = next.click != null
        gestures = interactive
    }

    fun retire() {
        if (drag != null) {
            router.drag.changed(this, null)
            router.dragCount--
            drag = null
        }
        active = false
        action = null
        clickable = false
        description = null
        icon = null
    }

    @Composable
    fun Content() {
        val image = icon ?: return
        Box(Modifier.layoutId(this).onSizeChanged { size = it }.clearAndSetSemantics { hideFromAccessibility() }) {
            image.Render()
        }
    }

    @Composable
    fun Input() {
        val label = description ?: return
        val mode = gestures || router.dragCount > 0
        val modifier = if (clickable) {
            mapObjectInput(mode, label) { mode == (router.gestures || router.dragCount > 0) && router.activate(this) }
        } else Modifier.clearAndSetSemantics { contentDescription = label }
        Box(Modifier.layoutId(this).then(modifier))
    }
}

/**
 * The visual layer rebases marker coordinates to keep translation precise. The translated parent can
 * lie entirely outside the viewport, which makes Android prune visible descendants from
 * accessibility traversal. Keep one screen-space input node, sized from the real icon.
 * Read camera state only in layout. No icon is drawn twice.
 */
@Composable
internal fun MarkerInputs(router: EventRouter, gestures: Boolean, geometry: () -> Geometry?) {
    val hits = remember(router) { MarkerHits() }
    val pending = dev.tilemap.LocalPendingTapHandler.current
    val twoFinger = dev.tilemap.LocalTwoFinger.current
    // When even one marker can move, route all overlapping pins through the same hit test.
    // A lower static clickable would otherwise consume DOWN before a higher drag-only target.
    val shared = gestures || router.dragCount > 0
    val taps = if (!shared) Modifier else Modifier.pointerInput(router, gestures, twoFinger) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val minimum = if (down.type == PointerType.Touch) {
                viewConfiguration.minimumTouchTargetSize.toSize()
            } else Size.Zero
            val original = hits.at(down.position, minimum)
            if (original?.drag != null) {
                pending?.cancel()
                handleMarkerDrag(down, original, hits, minimum, router, geometry)
                return@awaitEachGesture
            }
            // Regular pins only claim taps. MapUI and the parent keep navigation gestures.
            var moved = false
            // Ignore multi-touch, long presses and movement claimed by MapUI or its parent.
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.isConsumed) break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                    if (change.changedToUp()) {
                        if (moved) { change.consume(); break }
                        val target = hits.at(change.position, minimum)
                        if (original != null || target != null) {
                            change.consume()
                            if (target != null && target === original) router.activate(target)
                        }
                        break
                    }
                    if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) break
                }
            }
        }
    }
    Layout(
        modifier = Modifier.zIndex(2f).then(taps),
        content = { for (slot in router.described.values) key(slot.token) { slot.Input() } }
    ) { children, constraints ->
        // Size and position changes invalidate measure. Camera movement only invalidates placement.
        val pins = ArrayList<androidx.compose.ui.layout.Placeable>(children.size)
        val entries = children.mapNotNull { child ->
            val slot = child.layoutId as MarkerSlot
            val (w, h) = slot.size
            if (w <= 0 || h <= 0) null
            else {
                pins.add(child.measure(Constraints.fixed(w, h)))
                InputEntry(slot, slot.placement, slot.size, pins.lastIndex)
            }
        }
        // The static clickable nodes must be placed in the same order as the visuals.
        // Static placement does not need the moving viewport's X index.
        val index = MarkerIndex(if (shared) entries else entries.sortedBy { it.slot.order },
            sortByX = shared)
        layout(constraints.maxWidth, constraints.maxHeight) {
            val view = if (entries.isEmpty()) null else geometry()
            hits.present(index, view)
            val preview = router.drag.preview
            if (view != null) index.visit(view, 0f, constraints.maxWidth.toFloat()) { entry ->
                val pin = pins[entry.child]
                val (point, anchor, z) = entry.placement
                val pixel = view.project(if (preview != null && preview.slot === entry.slot) preview.point else point)
                val x = (pixel.x - anchor.x * pin.width).roundToInt()
                val y = (pixel.y - anchor.y * pin.height).roundToInt()
                if (x < constraints.maxWidth && y < constraints.maxHeight &&
                    x > -pin.width && y > -pin.height) pin.place(x, y, zIndex = z)
            }
        }
    }
}

@Composable
internal fun mapObjectInput(gestures: Boolean, label: String, activate: () -> Boolean): Modifier {
    var focused by remember { mutableStateOf(false) }
    val base = Modifier.onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.border(2.dp, Color(0xFF104FBA)) else Modifier)
    if (!gestures) {
        // This clickable supplies the pointer, keyboard and accessibility actions in static mode.
        return base.clickable(interactionSource = null, indication = null, role = Role.Button) { activate() }
            .clearAndSetSemantics { contentDescription = label }
    }

    // Active mode routes pointer hits through the shared overlay.
    val pressed = remember { mutableStateOf<Key?>(null) }
    return base.onFocusChanged { if (!it.isFocused) pressed.value = null }
        .onKeyEvent { event ->
            val key = event.key
            if (key != Key.Enter && key != Key.NumPadEnter && key != Key.Spacebar && key != Key.DirectionCenter) {
                return@onKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown) pressed.value = key
            if (event.type == KeyEventType.KeyUp && pressed.value == key) {
                pressed.value = null
                activate()
            }
            true
        }.focusable().clearAndSetSemantics {
            contentDescription = label
            role = Role.Button
            onClick { activate() }
        }
}

/** Both input paths look up the latest action, never a model captured on first registration. */
internal class EventRouter(private val ready: () -> Boolean) {
    // Only described markers participate in input and accessibility.
    val described = mutableStateMapOf<Long, MarkerSlot>()
    private var serial = 0L
    var gestures = true
    val drag = MarkerDrag()
    var dragCount by mutableIntStateOf(0)

    fun setDescribed(slot: MarkerSlot, enabled: Boolean) {
        if (enabled) described[slot.token] = slot else described.remove(slot.token)
    }

    fun register(spec: MarkerSpec, order: Long? = null): MarkerSlot {
        val token = ++serial
        return MarkerSlot(token, this, spec, gestures, order ?: token).also {
            if (spec.drag != null) dragCount++
            if (spec.description != null) setDescribed(it, true)
        }
    }

    fun isCurrent(slot: MarkerSlot) = described[slot.token] === slot && slot.active && ready()

    fun activate(slot: MarkerSlot): Boolean {
        if (!isCurrent(slot)) return false
        val action = slot.action ?: return false
        action()
        return true
    }

    fun remove(slot: MarkerSlot) {
        described.remove(slot.token)
        slot.retire()
    }
}
