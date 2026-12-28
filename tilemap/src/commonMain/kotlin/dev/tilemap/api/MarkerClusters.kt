package dev.tilemap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import dev.tilemap.internal.scene.*
import kotlinx.coroutines.*
import kotlin.math.*

/**
 * Distance to a group's seed at the current integer zoom. The cutoff is exclusive.
 *
 * @property radius Maximum grouping distance in density-independent pixels.
 * @property minSize Minimum number of items needed for a cluster. Must be at least two.
 * @property disableAtZoom Display items separately at this zoom level and above. Null removes the cutoff.
 * @property enabled Set to false to show individual markers at every zoom level.
 */
data class ClusterOptions(
    val radius: Dp = 48.dp,
    val minSize: Int = 2,
    val disableAtZoom: Int? = null,
    val enabled: Boolean = true
) {
    init {
        require(radius.value.isFinite() && radius.value > 0f)
        require(minSize >= 2)
        require(disableAtZoom == null || disableAtZoom >= 0)
    }
}

/**
 * One display group, including a single ungrouped item.
 *
 * @property id Key for drawing this group at the current zoom. Use item IDs for persistent selection.
 * @property position Icon coordinate at the projected center of [bounds].
 * @property items Models represented by this icon.
 * @property bounds Extent in source coordinates. Coincident items have identical corners.
 */
class MarkerCluster<P : Any, T : Any> internal constructor(
    val id: String, val position: P, val items: List<T>, val bounds: MapBounds<P>
)

/**
 * Result of [rememberMarkerClusters]. Pass it to [clusteredMarkers] inside the same map.
 *
 * @property groups Current display groups, including single items. Grouping runs asynchronously.
 */
class MarkerClusters<P : Any, T : Any> internal constructor(
    val groups: List<MarkerCluster<P, T>>,
    internal val level: Int,
    internal val label: (T) -> String,
    internal val select: ((T) -> Unit)?,
    internal val expand: (MarkerCluster<P,T>) -> Unit
)

internal class ClusterPoint<T : Any>(val id: String, val item: T, val point: UnitPoint)
private data class Cell(val x: Long, val y: Long)

/** World anchored, so panning alone cannot change cluster membership. */
internal suspend fun <P : Any, T : Any> groupMarkers(
    points: List<ClusterPoint<T>>, space: MapSpace<P>, zoom: Int, radiusPx: Double, options: ClusterOptions
): List<MarkerCluster<P,T>> {
    val scale = 2.0.pow(zoom - space.grid.zoomRange.last)
    val width = space.grid.widthPx * scale / radiusPx
    val height = space.grid.heightPx * scale / radiusPx
    val enabled = options.enabled && (options.disableAtZoom == null || zoom < options.disableAtZoom)
    val cells = HashMap<Cell, MutableList<MutableList<ClusterPoint<T>>>>()
    val buckets = ArrayList<MutableList<ClusterPoint<T>>>()
    val context = currentCoroutineContext()
    for ((index, p) in points.withIndex()) {
        if (index % 128 == 0) context.ensureActive()
        if (!enabled) { buckets.add(mutableListOf(p)); continue }
        val x = floor(p.point.x * width).toLong()
        val y = floor(p.point.y * height).toLong()
        var best: MutableList<ClusterPoint<T>>? = null
        var distance = 1.0
        for (dx in -1..1) for (dy in -1..1) {
            val nearby = cells[Cell(x + dx, y + dy)] ?: continue
            for (group in nearby) {
                val seed = group.first().point
                val a = (p.point.x - seed.x) * width
                val b = (p.point.y - seed.y) * height
                val d = a*a + b*b
                if (d <= distance) { best = group; distance = d }
            }
        }
        if (best != null) best.add(p) else {
            val group = mutableListOf(p)
            buckets.add(group)
            cells.getOrPut(Cell(x,y)) { mutableListOf() }.add(group)
        }
    }
    val result = ArrayList<MarkerCluster<P,T>>(buckets.size)
    for (group in buckets) {
        context.ensureActive()
        if (group.size < options.minSize) {
            for (p in group) {
                val pos = space.unproject(p.point)
                result.add(MarkerCluster("p:" + p.id, pos, listOf(p.item), MapBounds(pos,pos)))
            }
        } else {
            var l = 1.0; var r = 0.0; var t = 1.0; var b = 0.0
            val members = group.map {
                l = min(l, it.point.x); r = max(r, it.point.x)
                t = min(t, it.point.y); b = max(b, it.point.y)
                it.item
            }
            val center = space.unproject(UnitPoint((l+r)/2, (t+b)/2))
            val bounds = MapBounds(space.unproject(UnitPoint(l,t)), space.unproject(UnitPoint(r,b)))
            result.add(MarkerCluster("g:" + group.first().id, center, members, bounds))
        }
    }
    return result
}

/**
 * Call this composable before the map, with the same [state] that the map will use.
 * Pass [onItemClick] here and display the result with [clusteredMarkers] inside [MapScope].
 * Use immutable item snapshots with stable IDs. Projection and grouping run on Default.
 * While a replacement is being computed, the previous groups stay visible in the same map space.
 * An empty list clears the groups immediately. Taps resolve stable IDs against the latest input.
 * The chooser stays open while the same IDs remain grouped at the same projected positions.
 * Use the overload taking [ClusterInteraction] to observe taps or customize the chooser.
 * Use a new composition key when access changes.
 * Selectors must be pure. An explicit cluster click handler replaces zoom and the chooser.
 *
 * @param P Coordinate type of the map.
 * @param T Type of an item in the collection.
 * @param state State of the map that will display the clusters.
 * @param items Immutable snapshot of the items to group.
 * @param key Stable, unique ID for each item.
 * @param position Returns the item's coordinate in the source space.
 * @param options Grouping radius, minimum size, zoom cutoff and enabled flag.
 * @param contentDescription Localized label for individual markers and the selection dialog.
 *     Defaults to the key. Supply a human-readable label when keys are technical IDs.
 * @param onItemClick Receives a selected item from the map or dialog.
 * @param onClusterClick Replaces both default actions. Leave null to zoom in on a group or open
 *     a chooser for coincident items or a group at the highest source zoom.
 */
@Composable
fun <P : Any, T : Any> rememberMarkerClusters(
    state: TileMapState<P>,
    items: List<T>,
    key: (T) -> String,
    position: (T) -> P,
    options: ClusterOptions = ClusterOptions(),
    contentDescription: (T) -> String = { key(it) },
    onItemClick: ((T) -> Unit)? = null,
    onClusterClick: ((MarkerCluster<P,T>) -> Unit)? = null
): MarkerClusters<P,T> = rememberMarkerClusters(
    state, items, key, position, remember { ClusterInteraction<P, T>() },
    options, contentDescription, onItemClick, onClusterClick
)

/**
 * Groups markers with optional tap observation and custom selection UI.
 * Pass `interaction = ClusterInteraction(onTap = { ... })` to observe taps without replacing
 * the standard action. Supply [ClusterInteraction.chooser] to render a custom dialog or sheet.
 * Pass [onItemClick] here and display the result with [clusteredMarkers] inside [MapScope].
 * Use immutable item snapshots with stable IDs. Projection and grouping run on Default.
 * While a replacement is being computed, the previous groups stay visible in the same map space.
 * An empty list clears the groups immediately. Taps resolve stable IDs against the latest input.
 * The chooser stays open while the same IDs remain grouped at the same projected positions.
 * Use a new composition key when access changes.
 * Selectors must be pure. An explicit cluster click handler replaces zoom and the chooser.
 *
 * @param P Coordinate type of the map.
 * @param T Type of an item in the collection.
 * @param state State of the map that will display the clusters.
 * @param items Immutable snapshot of the items to group.
 * @param key Stable, unique ID for each item.
 * @param position Returns the item's coordinate in the source space.
 * @param interaction Group tap observer, dataset identity and optional chooser UI.
 * @param options Grouping radius, minimum size, zoom cutoff and enabled flag.
 * @param contentDescription Localized label for individual markers and the selection dialog.
 *     Defaults to the key. Supply a human-readable label when keys are technical IDs.
 * @param onItemClick Receives a selected item from the map or dialog.
 * @param onClusterClick Replaces both default actions. Leave null to zoom in on a group or open
 *     a chooser for coincident items or a group at the highest source zoom.
 */
@Composable
fun <P : Any, T : Any> rememberMarkerClusters(
    state: TileMapState<P>,
    items: List<T>,
    key: (T) -> String,
    position: (T) -> P,
    interaction: ClusterInteraction<P, T>,
    options: ClusterOptions = ClusterOptions(),
    contentDescription: (T) -> String = { key(it) },
    onItemClick: ((T) -> Unit)? = null,
    onClusterClick: ((MarkerCluster<P,T>) -> Unit)? = null
): MarkerClusters<P,T> {
    val space by remember(state) { derivedStateOf { state.currentSpace } }
    val level = remember(state) { derivedStateOf { floor(state.zoom + 1e-6).toInt() } }.value
    val radius = with(LocalDensity.current) { options.radius.toPx().toDouble() }
    val input = if (items is androidx.compose.runtime.snapshots.SnapshotStateList<T>) items.toList() else items
    val current = space
    val request = remember(input, key, position, interaction.dataKey) { ClusterInput(input, key, position) }
    val scale = ClusterScale(level, radius, options)
    // Do not retain data across a detach, coordinate change or explicit clear.
    val actions = remember(state, current, input.isEmpty(), interaction.dataKey) { ClusterActions<P,T>() }
    var frame by remember(actions) { mutableStateOf<ClusterFrame<P,T>?>(null) }
    LaunchedEffect(actions, request, scale) {
        if (current == null || request.items.isEmpty()) return@LaunchedEffect
        val previous = frame
        val next = withContext(Dispatchers.Default) { clusterFrame(request, current, scale, previous) }
        ensureActive()
        frame = next
    }
    val shown = frame
    val groups = shown?.groups.orEmpty()
    val shownKey = shown?.input?.key ?: key
    val scope = key(actions) { rememberCoroutineScope() }
    var chooser by remember(actions) { mutableStateOf<ClusterSelection?>(null) }
    val opened = chooser
    val selectedGroup = remember(opened, shown) {
        if (opened != null && shown != null) opened.resolve(shown) else null
    }
    DisposableEffect(actions) { onDispose { actions.clear() } }
    // Do not index the input on every UI update. Normally the completed worker index is ready.
    // Only a tap during a refresh needs an independent lookup of currently available IDs.
    val pending = remember(request) { lazy(LazyThreadSafetyMode.NONE) { request.items.associateBy(request.key) } }
    SideEffect {
        fun resolve(id: String): T? =
            if (shown?.input === request) shown.byId[id]?.item else pending.value[id]
        actions.select = onItemClick?.let { select ->
            { id -> if (current != null && state.currentSpace === current) resolve(id)?.let(select) }
        }
        // Resolve against the committed frame. While projection runs, keep the chooser mounted
        // and defer a row tap until the new membership and coordinates have been checked.
        actions.choose = choose@{ session, id ->
            if (session !== chooser || session !== opened) return@choose
            if (id == null) {
                chooser = null
                return@choose
            }
            if (current == null || state.currentSpace !== current || !session.contains(id) ||
                selectedGroup == null || onItemClick == null || onClusterClick != null) return@choose
            if (shown?.input !== request || shown.scale != scale) {
                if (session.pendingId == null) session.pendingId = id
                return@choose
            }
            chooser = null
            shown.byId[id]?.item?.let(onItemClick)
        }
        if (opened != null) {
            if (selectedGroup == null || onClusterClick != null) chooser = null
            if (onItemClick == null) opened.pendingId = null
        }
        actions.expand = expand@{ tapped ->
            if (current == null || state.currentSpace !== current) return@expand
            val visible = groups.firstOrNull { it.id == tapped.id } ?: return@expand
            val group = if (shown?.input === request) visible else {
                visible.rebind(shownKey) { id -> resolve(id) ?: return@expand }
            }
            interaction.onTap?.invoke(group)
            if (onClusterClick != null) onClusterClick(group)
            else if (group.bounds.topLeft == group.bounds.bottomRight || state.zoom >= current.grid.zoomRange.last - 1e-6) {
                chooser = ClusterSelection.open(visible, checkNotNull(shown))
            } else scope.launch {
                val view = state.geometry ?: return@launch
                if (state.currentSpace !== current) return@launch
                val frame = view.frame
                val margin = min(24f * frame.insets.density, min(frame.x.available, frame.y.available) / 4f)
                val a = current.project(group.bounds.topLeft)
                val b = current.project(group.bounds.bottomRight)
                // A group can be larger than the card. A tap must never zoom out.
                val canExpand = (b.x - a.x) * view.sx * 2 <= frame.x.available - margin * 2 &&
                    (b.y - a.y) * view.sy * 2 <= frame.y.available - margin * 2
                if (canExpand) state.fitBounds(group.bounds, (margin / frame.insets.density).dp)
                else state.animateTo(group.position, state.zoom + 1.0)
            }
        }
    }
    if (opened != null && selectedGroup != null && onClusterClick == null) {
        LaunchedEffect(opened, shown, request, scale) {
            if (shown?.input === request && shown.scale == scale) {
                opened.pendingId?.let { actions.choose?.invoke(opened, it) }
            }
        }
        val choice = ClusterChoice(
            group = selectedGroup,
            key = shownKey,
            contentDescription = contentDescription,
            onSelect = if (onItemClick == null) null else { item ->
                actions.choose?.invoke(opened, shownKey(item))
            },
            onDismiss = { actions.choose?.invoke(opened, null) }
        )
        val custom = interaction.chooser
        key(opened) {
            if (custom == null) DefaultClusterChooser(choice) else custom(choice)
        }
    }
    val select: ((T) -> Unit)? = if (onItemClick == null) null else { item ->
        actions.select?.invoke(shownKey(item))
    }
    return MarkerClusters(groups, shown?.scale?.level ?: level, contentDescription, select) { group ->
        actions.expand?.invoke(group)
    }
}

/**
 * Import `dev.tilemap.clusteredMarkers` to draw groups in [MapScope].
 * Prepare them and supply item and group click handlers in [rememberMarkerClusters] before
 * entering the map. Use a different [prefix] for each collection.
 *
 * @param P Coordinate type of the map.
 * @param T Type of an item in a group.
 * @param clusters Result of [rememberMarkerClusters] for this map.
 * @param prefix Unique ID prefix for this collection on the map.
 * @param anchor Anchor for individual items. Cluster icons are centered.
 * @param zIndex Drawing priority relative to other markers.
 * @param clusterDescription Localized accessibility label for a group. Defaults to the count.
 *     Include the type of items in the label, for example `{ "Stops: " + it.items.size }`.
 * @param clusterContent Composable for a group of multiple items. Defaults to [DefaultClusterMarker].
 * @param itemContent Composable used to draw a single item.
 */
fun <P : Any, T : Any> MapScope<P>.clusteredMarkers(
    clusters: MarkerClusters<P,T>,
    prefix: String = "clusters",
    anchor: Offset = Offset(.5f,1f),
    zIndex: Float = 0f,
    clusterDescription: (MarkerCluster<P,T>) -> String = { sceneStrings.cluster(it.items.size) },
    clusterContent: @Composable (MarkerCluster<P,T>) -> Unit = { DefaultClusterMarker(it.items.size) },
    itemContent: @Composable (T) -> Unit = { ThemedMapMarker() }
) = withClusterLevel(clusters.level) {
    for (group in clusters.groups) {
        val id = "$prefix:${group.id}"
        if (group.items.size == 1) {
            val item = group.items.first()
            marker(id,group.position,anchor,zIndex,clusters.label(item),
                clusters.select?.let { select -> { select(item) } }) { itemContent(item) }
        } else {
            marker(id,group.position,Offset(.5f,.5f),zIndex,clusterDescription(group),
                { clusters.expand(group) }) { clusterContent(group) }
        }
    }
}

/**
 * Displays a circular badge in the current marker color.
 *
 * @param count Number of items shown in the badge.
 * @param modifier Applied to the badge before its default minimum size.
 */
@Composable
fun DefaultClusterMarker(count: Int, modifier: Modifier = Modifier) {
    Box(modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp)
        .background(TileMapDefaults.style.markerColor,CircleShape).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center) {
        BasicText(count.toString(), style = TextStyle(color = Color.White, fontSize = 15.sp))
    }
}
