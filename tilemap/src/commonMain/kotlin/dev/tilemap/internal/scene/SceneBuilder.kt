package dev.tilemap.internal.scene

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.internal.camera.Window
import dev.tilemap.spi.LineBatchRenderer
import dev.tilemap.spi.LineStroke
import dev.tilemap.spi.LineRenderGroup
import dev.tilemap.spi.LineHitIndex

internal data class Placement(val point: UnitPoint, val anchor: Offset, val z: Float)

// Keep the shared renderer separate from the current item. Unchanged list rows keep their content.
internal sealed interface Icon {
    @Composable fun Render()

    data class Single(val draw: @Composable () -> Unit) : Icon {
        @Composable override fun Render() = draw()
    }

    data class Item<T : Any>(val item: T, val draw: @Composable (T) -> Unit) : Icon {
        @Composable override fun Render() = draw(item)
    }
}

internal sealed interface SceneSpec

internal data class MarkerSpec(
    val placement: Placement,
    val icon: Icon,
    val description: String?,
    val click: (() -> Unit)?,
    val clusterZoom: Int? = null,
    val drag: DragBinding<*>? = null
) : SceneSpec

internal data class LineSpec(
    val points: List<UnitPoint>, val color: Color, val width: Dp, val z: Float,
    val tolerance: Dp = 0.dp, val id: String = "", val click: ((UnitPoint) -> Unit)? = null,
    val gap: LineGap? = null
) : SceneSpec

internal data class LineGap(val segments: IntRange) : LineRenderGroup

internal typealias DesiredScene = Map<String, SceneSpec>

// A builder owns its new cache. Only the last successfully committed cache may be reused.
internal class ProjectionCache {
    private var shapes: MutableMap<String, CachedShape>? = null

    fun <P : Any> shape(
        id: String, input: ShapeInput<P>, space: MapSpace<P>, previous: ProjectionCache?
    ): ShapeGeometry? {
        val old = previous?.shapes?.get(id)?.takeIf { it.space === space }
        val entry = when {
            input is PolygonInput && old?.input is PolygonInput<*> && old.geometry is PolygonRegion -> {
                val geometry = input.projectPolygon(space, old.input, old.geometry)
                if (geometry === old.geometry) old else CachedShape(input, geometry, space)
            }
            old?.input == input -> old
            else -> CachedShape(input, input.project(space), space)
        }
        val target = shapes ?: mutableMapOf<String, CachedShape>().also { shapes = it }
        target[id] = entry
        return entry.geometry
    }

    // Only immutable drawing values survive a commit. Never retain handlers or application models.
    var prepared: List<LineStroke>? = null

    private val lines = mutableMapOf<String, Pair<List<*>, List<UnitPoint>>>()

    fun <P : Any> project(
        id: String, space: MapSpace<P>, points: List<P>, previous: ProjectionCache?
    ): List<UnitPoint> {
        val old = previous?.lines?.get(id)
        val projected = projectRoute(points, space, old)
        lines[id] = points to projected
        return projected
    }
}

internal class SceneMemory {
    var committed: ProjectionCache? = null
}

internal interface LineRendererHost {
    fun requestLineCanvas(cache: LineCanvasCachePolicy?)
    fun useRenderer(factory: () -> LineBatchRenderer)
    fun indexLines(index: LineHitIndex, renderGroup: LineRenderGroup?, content: () -> Unit)
}

internal class LineBatch(
    val factory: () -> LineBatchRenderer, val groups: List<HitGroup> = emptyList()
) {
    // Ordinary specs and projected groups share stroke order. Prepared groups store
    // their own hit data, so the ordinary list excludes their slots.
    val lines = ArrayList<LineSpec>()
    val strokes = ArrayList<LineStroke>()
    private var groupIndex = 0

    fun flushPrepared() {
        while (groupIndex < groups.size) {
            val group = groups[groupIndex]
            if (strokes.size < group.start) return
            if (group.prepared != null) strokes.addAll(group.prepared.strokes)
            else if (strokes.size < group.end) return
            groupIndex++
        }
    }

    fun add(id: String, spec: LineSpec) {
        flushPrepared()
        val owner = groups.getOrNull(groupIndex)?.takeIf { it.start <= strokes.size }?.renderGroup
        lines.add(spec)
        strokes.add(LineStroke(id, spec.points, spec.color, spec.width, spec.z, spec.gap ?: owner))
    }

    val clickable get() = groups.any { it.prepared?.click != null } || lines.any { it.click != null }

}

internal typealias PickerLayer = @Composable (TileMapState<*>, Window) -> Unit

internal class SceneLayers(
    private val camera: TileMapState<*>? = null,
    val strings: MapStrings = defaultMapStrings
) {
    // Per build, share one observable per distinct range. No zoom read on maps without gates.
    private var gates: MutableMap<ZoomRange, State<Boolean>>? = null

    fun isVisible(range: ZoomRange): Boolean {
        val values = gates ?: mutableMapOf<ZoomRange, State<Boolean>>().also { gates = it }
        return values.getOrPut(range) { checkNotNull(camera).visibility(range) }.value
    }

    var picker: PickerLayer? = null
    private var overlays: MutableList<DrawScope.() -> Unit>? = null
    val drawings get() = overlays.orEmpty()

    fun addDrawing(draw: DrawScope.() -> Unit) {
        val list = overlays ?: mutableListOf<DrawScope.() -> Unit>().also { overlays = it }
        list.add(draw)
    }
    private var regions: MutableList<ShapeSpec>? = null
    val shapes get() = regions.orEmpty()

    fun add(shape: ShapeSpec) {
        val list = regions ?: mutableListOf<ShapeSpec>().also { regions = it }
        list.add(shape)
    }

    fun sortShapes() {
        regions?.sortBy { it.paint.z + 0f }
    }

    val rasters = mutableListOf<RasterSpec>()
    var batch: LineBatch? = null
}

internal fun <P : Any> buildScene(
    space: MapSpace<P>, style: TileMapStyle, previous: ProjectionCache? = null,
    cache: ProjectionCache = ProjectionCache(), layers: SceneLayers = SceneLayers(),
    content: MapScope<P>.() -> Unit
): DesiredScene = SceneBuilder(space, style, previous, cache, layers).apply(content).finish()

internal fun <P : Any> MapScope<P>.withClusterLevel(zoom: Int, block: MapScope<P>.() -> Unit) {
    val builder = this as? SceneBuilder<P>
    val previous = builder?.clusterZoom
    builder?.clusterZoom = zoom
    try { block() } finally { builder?.clusterZoom = previous }
}

internal fun MapScope<*>.addDrawing(id: String, draw: DrawScope.() -> Unit) {
    val host = this as? SceneBuilder<*> ?: error("Use drawOverlay inside TileMap")
    host.addDrawing(id, draw)
}

internal fun <P : Any> MapScope<P>.addPicker(
    content: @Composable (TileMapState<*>, Window, MapSpace<P>) -> Unit
) {
    val host = this as? SceneBuilder<P> ?: error("Use locationPicker inside TileMap")
    host.addPicker(content)
}

internal fun <P : Any> MapScope<P>.addGappedLine(
    id: String, points: List<P>, gap: IntRange, color: Color, width: Dp, zIndex: Float
) {
    val builder = this as? SceneBuilder<P> ?: error("Use polylineWithGap inside TileMap")
    builder.gappedLine(id, points, gap, color, width, zIndex)
}

internal fun <P : Any> MapScope<P>.lineHost() =
    this as? SceneBuilder<P> ?: error("Use projected lines inside TileMap")

internal class SceneBuilder<P : Any>(
    private val space: MapSpace<P>,
    override val style: TileMapStyle,
    private val previous: ProjectionCache?,
    private val cache: ProjectionCache,
    private val layers: SceneLayers
) : MapScope<P>, DraggableMarkers<P>, InteractiveLines<P>, RasterLayers, LineRendererHost, ShapeHost<P> {
    val strings get() = layers.strings
    private var unnamedMarkers = 0
    private var unnamedCircles = 0
    private var unnamedPolygons = 0
    val isMercator get() = space is WebMercatorSpace
    private val rasters get() = layers.rasters
    private var renderer: (() -> LineBatchRenderer)? = null

    private var canvas: (() -> LineBatchRenderer)? = null

    fun isVisible(range: ZoomRange): Boolean {
        checkNotNull(entries) { "Use MapScope only inside TileMap content" }
        return layers.isVisible(range)
    }

    override fun requestLineCanvas(cache: LineCanvasCachePolicy?) {
        checkNotNull(entries) { "Use MapScope only inside TileMap content" }
        if (cache != null) canvas = SharedLineRendererFactory(cache)
        else if (canvas == null) canvas = sharedLineRenderer
    }

    override fun useRenderer(factory: () -> LineBatchRenderer) {
        checkNotNull(entries) { "Use MapScope only inside TileMap content" }
        require(renderer == null || renderer == factory) { "Use one line renderer per map" }
        renderer = factory
    }

    private var lineCount = 0
    private var groups: MutableList<HitGroup>? = null
    private var grouping = false

    override fun indexLines(index: LineHitIndex, renderGroup: LineRenderGroup?, content: () -> Unit) {
        checkNotNull(entries) { "Use MapScope only inside TileMap content" }
        check(renderer != null) { "Register a line renderer before indexing lines" }
        check(!grouping) { "Line index groups cannot nest" }
        val start = lineCount
        grouping = true
        try { content() } finally { grouping = false }
        if (lineCount > start) {
            val ranges = groups ?: mutableListOf<HitGroup>().also { groups = it }
            ranges.add(HitGroup(start, lineCount, index, renderGroup))
        }
    }

    fun <T : Any> projected(
        items: List<T>, index: LineHitIndex, renderGroup: LineRenderGroup?, width: Dp, tolerance: Dp,
        key: (T) -> String, points: (T) -> List<UnitPoint>, color: (T) -> Color, zIndex: (T) -> Float,
        onClick: ((T, P) -> Unit)?
    ) {
        check(renderer != null && !grouping) { "Register a renderer and avoid nested line groups" }
        if (items.isEmpty()) return
        val prior = previous?.prepared
        val strokes = ArrayList<LineStroke>(items.size)
        for (item in items) {
            val id = key(item)
            reserve(id)
            hidden.add(id)
            val path = points(item)
            val tint = color(item)
            val z = zIndex(item)
            require(path.size >= 2 && z.isFinite()) { "Invalid projected line '$id'" }
            val old = prior?.getOrNull(lineCount + strokes.size)
            strokes.add(if (old != null && old.id == id && old.points === path && old.color == tint &&
                old.width == width && old.zIndex == z && old.renderGroup === renderGroup) old
                else LineStroke(id, path, tint, width, z, renderGroup))
        }
        val projection = space
        val prepared = PreparedLines(strokes, tolerance, onClick?.let { click ->
            { i, point -> click(items[i], projection.unproject(point)) }
        })
        val ranges = groups ?: mutableListOf<HitGroup>().also { groups = it }
        ranges.add(HitGroup(lineCount, lineCount + items.size, index, renderGroup, prepared))
        lineCount += items.size
    }

    var clusterZoom: Int? = null
    private var entries: MutableMap<String, SceneSpec>? = linkedMapOf()
    private val hidden = HashSet<String>()

    private fun reserve(id: String): MutableMap<String, SceneSpec> {
        val target = checkNotNull(entries) { "Use MapScope only inside TileMap content" }
        require(id.isNotBlank()) { "Map object id must not be blank" }
        require(id !in target && id !in hidden) { "Duplicate map object id '$id' in TileMap" }
        return target
    }

    fun addDrawing(id: String, draw: DrawScope.() -> Unit) {
        reserve(id)
        hidden.add(id)
        layers.addDrawing(draw)
    }

    fun addPicker(content: @Composable (TileMapState<*>, Window, MapSpace<P>) -> Unit) {
        checkNotNull(entries) { "Use MapScope only inside TileMap content" }
        require(layers.picker == null) { "Use one locationPicker per map" }
        val projection = space
        layers.picker = { state, frame -> content(state, frame, projection) }
    }

    override fun addShape(
        id: String, input: ShapeInput<P>, paint: ShapePaint, label: String?, click: ((P) -> Unit)?,
        preview: (() -> PolygonVertexPreview<P>?)?
    ) {
        reserve(id)
        require(click == null || paint.area != ShapeHitArea.Stroke ||
            paint.strokeRadius > 0.0 || paint.tolerance.value > 0f) {
            "Outline-only taps require a visible stroke or positive hitTolerance"
        }
        hidden.add(id)
        val geometry = cache.shape(id, input, space, previous) ?: return
        val reference = space
        val description = when {
            !label.isNullOrBlank() -> label
            click == null -> null
            input is PolygonInput -> strings.polygon(++unnamedPolygons).ifBlank { defaultMapStrings.polygon(unnamedPolygons) }
            else -> strings.circle(++unnamedCircles).ifBlank { defaultMapStrings.circle(unnamedCircles) }
        }
        layers.add(ShapeSpec(id, geometry, paint, description,
            click?.let { action -> { action(reference.unproject(it)) } },
            preview?.let { current -> {
                current()?.let { edit ->
                    PolygonVertexPreview(edit.index, reference.project(edit.position), edit.ring, edit.insert, edit.fillColor)
                }
            } }))
    }

    override fun addRaster(layer: RasterSpec, visible: Boolean) {
        reserve(layer.id)
        layer.validate(space)
        hidden.add(layer.id)
        if (!visible) return
        require(layer.state == null || rasters.none { it.state === layer.state }) {
            "Use a separate TileOverlayState for each visible overlay"
        }
        rasters.add(layer)
    }

    override fun polyline(id: String, points: List<P>, color: Color, width: Dp, zIndex: Float) {
        val target = reserve(id)
        require(width.value.isFinite() && width.value > 0f) { "Invalid line width for '$id'" }
        require(zIndex.isFinite()) { "Invalid zIndex for line '$id'" }
        val snapshot = if (points is androidx.compose.runtime.snapshots.SnapshotStateList<P>) points.toList() else points
        val projected = cache.project(id, space, snapshot, previous)
        if (projected.size < 2) hidden.add(id)
        else {
            target[id] = LineSpec(projected, color, width, zIndex, id = id)
            lineCount++
        }
    }

    override fun clickableLine(id: String, points: List<P>, color: Color, width: Dp, zIndex: Float,
                               tolerance: Dp, click: (P) -> Unit) {
        polyline(id, points, color, width, zIndex)
        val line = entries?.get(id) as? LineSpec ?: return
        val reference = space
        entries?.set(id, line.copy(tolerance = tolerance, click = { click(reference.unproject(it)) }))
    }

    private var hasGaps = false

    fun gappedLine(id: String, points: List<P>, gap: IntRange, color: Color, width: Dp, zIndex: Float) {
        require(!gap.isEmpty() && gap.first >= 0 && gap.last < points.lastIndex) { "Invalid segment gap" }
        polyline(id, points, color, width, zIndex)
        reserve("$id/tail")
        hidden.add("$id/tail")
        val target = checkNotNull(entries)
        val spec = target.getValue(id) as LineSpec
        target[id] = spec.copy(gap = LineGap(gap))
        hasGaps = true
        // Explicit renderers see ordinary visible fragments. Their hit group offsets
        // must be counted in that same order, even if a renderer is declared later.
        lineCount--
        if (gap.first > 0) lineCount++
        if (gap.last + 1 < points.lastIndex) lineCount++
    }

    private fun expandGaps(scene: DesiredScene): DesiredScene = buildMap {
        for ((id, spec) in scene) {
            val gap = (spec as? LineSpec)?.gap?.segments
            if (gap == null) {
                put(id, spec)
                continue
            }
            if (gap.first > 0) put(id, spec.copy(points = spec.points.subList(0, gap.first + 1), gap = null))
            if (gap.last + 1 < spec.points.lastIndex) {
                val tail = "$id/tail"
                put(tail, spec.copy(id = tail, points = spec.points.subList(gap.last + 1, spec.points.size), gap = null))
            }
        }
    }

    fun finish(): DesiredScene {
        val entries = checkNotNull(entries)
        this.entries = null
        layers.sortShapes()
        val selected = renderer ?: canvas
        val scene = if (hasGaps && selected !is SharedLineRendererFactory) expandGaps(entries) else entries
        val factory = selected ?: return scene
        // Partition after the DSL so ordinary lines declared before the first layer
        // share the same paint and tap order. Only markers enter the command queue.
        val batch = LineBatch(factory, groups.orEmpty())
        val markers = linkedMapOf<String, SceneSpec>()
        for ((id, spec) in scene) when (spec) {
            is LineSpec -> batch.add(id, spec)
            is MarkerSpec -> markers[id] = spec
        }
        batch.flushPrepared()
        var skipped = 0
        for (group in batch.groups) {
            group.measure(batch.lines, skipped)
            skipped += group.prepared?.strokes?.size ?: 0
        }
        if (skipped != 0) cache.prepared = batch.strokes
        layers.batch = batch
        return markers
    }

    override fun addDraggable(
        id: String, position: P, anchor: Offset, z: Float, label: String, click: (() -> Unit)?,
        content: @Composable () -> Unit, handlers: DragHandlers<P>
    ) = add(id, position, anchor, z, label, click, Icon.Single(content), DragBinding(space, position, handlers))

    override fun marker(
        id: String, position: P, anchor: Offset, zIndex: Float, contentDescription: String?,
        onClick: (() -> Unit)?, content: @Composable () -> Unit
    ) = add(id, position, anchor, zIndex, contentDescription, onClick, Icon.Single(content))

    override fun <T : Any> markers(
        items: List<T>, key: (T) -> String, position: (T) -> P, anchor: Offset,
        zIndex: (T) -> Float, contentDescription: (T) -> String?, onClick: ((T) -> Unit)?,
        content: @Composable (T) -> Unit
    ) {
        for (item in items) {
            add(key(item), position(item), anchor, zIndex(item), contentDescription(item),
                onClick?.let { click -> { click(item) } }, Icon.Item(item, content))
        }
    }

    private fun add(
        id: String, position: P, anchor: Offset, z: Float, description: String?,
        click: (() -> Unit)?, icon: Icon, drag: DragBinding<*>? = null
    ) {
        val target = reserve(id)
        require(anchor.x in 0f..1f && anchor.y in 0f..1f) { "Invalid anchor for marker '$id'" }
        require(z.isFinite()) { "Invalid zIndex for marker '$id'" }
        val label = when {
            !description.isNullOrBlank() -> description
            click == null && drag == null -> null
            else -> strings.marker(++unnamedMarkers).ifBlank { defaultMapStrings.marker(unnamedMarkers) }
        }
        val placement = Placement(drag?.origin ?: space.project(position), anchor, z)
        target[id] = MarkerSpec(placement, icon, label, click, clusterZoom, drag)
    }
}
