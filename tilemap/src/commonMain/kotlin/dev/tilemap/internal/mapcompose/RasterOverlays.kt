package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import dev.tilemap.*
import dev.tilemap.internal.LocalMapMetrics
import dev.tilemap.internal.MapMetrics
import dev.tilemap.internal.engine.core.*
import dev.tilemap.internal.engine.ui.view.TileCanvas
import dev.tilemap.internal.engine.utils.IODispatcher
import dev.tilemap.internal.scene.RasterSpec
import dev.tilemap.internal.session.TileErrors
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.io.buffered
import kotlin.math.pow

@Composable
internal fun RasterOverlays(adapter: MapComposeAdapter, base: TileGrid, layers: List<RasterSpec>) {
    for (layer in layers) key(layer.id) {
        val source = layer.source
        val callback by rememberUpdatedState(layer.onError)
        val metrics = LocalMapMetrics.current
        var generation by remember { mutableIntStateOf(0) }
        key(source.id, source.revision, source.space.grid, generation) {
            val run = remember { RasterRun(layer.id, source, metrics) { generation++ } }
            DisposableEffect(run) {
                onDispose { run.close() }
            }
            DisposableEffect(run, layer.state) {
                layer.state?.attach(run)
                onDispose { layer.state?.detach(run) }
            }
            SideEffect { run.provider.updateIfCompatible(source) }
            LaunchedEffect(run) { run.deliver { callback?.invoke(it) } }
            LaunchedEffect(run) { run.observe(adapter, base) }
            CompositionLocalProvider(LocalTilePlaceholders provides layer.placeholders) {
                val map = adapter.map
                TileCanvas(
                    modifier = Modifier,
                    zoomPRState = map.zoomPanRotateState,
                    visibleTilesResolver = map.visibleTilesResolver,
                    tileSize = map.tileSize,
                    imageSize = source.space.singleImageSize,
                    fadeInDuration = 0,
                    colorFilterProvider = null,
                    frame = if (layer.placeholders != null) run.frame else null,
                    tilesToRender = run.images,
                    isFilteringBitmap = map.isFilteringBitmap,
                    opacity = layer.opacity
                )
            }
        }
    }
}

/** One dataset revision. Only the current resolution is drawn, so transparent holes never
 * reveal a copy of the previous zoom. All mutable bookkeeping is confined to the UI thread. */
private class RasterRun(
    private val id: String, source: TileSource<*>, metrics: MapMetrics?, private val restart: () -> Unit
) : OverlayOwner {
    private val grid = source.space.grid
    private val errors = TileErrors()
    val provider = TileProviderAdapter(source, errors, metrics).also { errors.switchTo(it.token) }
    private val retryGeneration = MutableStateFlow(0)
    private val tiles = mutableStateMapOf<TileSpec, Tile>()
    private var window by mutableStateOf<VisibleTiles?>(null)
    val images by derivedStateOf { TileDrawList(tiles.values.toList()) }
    val frame by derivedStateOf { window?.progress(images.cells, id) }
    override val loadState: TileLoadState get() = frame?.state ?: TileLoadState()
    override var tileError by mutableStateOf<TileError?>(null)
        private set

    override fun dismiss() {
        errors.dismiss(tileError ?: return)
        tileError = null
    }

    override fun retry(predicate: (TileError) -> Boolean) {
        val selected = frame?.failures?.filter(predicate)?.associateBy { it.tile } ?: return
        if (selected.isEmpty()) return
        val retry = tiles.filterValues { tile ->
            tile.error?.let { selected[it.tile] === it } == true
        }.keys
        if (retry.isEmpty()) return
        for (spec in retry) tiles.remove(spec)
        retryGeneration.value++
    }

    override fun reload() {
        close()
        tileError = null
        restart()
    }

    fun close() {
        provider.invalidate()
        errors.close()
    }

    suspend fun deliver(callback: (TileError) -> Unit) =
        errors.deliver(updateState = { tileError = it }, callback = callback)

    suspend fun observe(adapter: MapComposeAdapter, base: TileGrid) = coroutineScope {
        val budget = adapter.budget
        val jobs = mutableMapOf<TileSpec, Job>()
        val queue = ArrayDeque<TileSpec>()
        val offset = base.zoomRange.first - grid.zoomRange.first
        fun schedule() {
            while (jobs.size < budget.overlayLimit && queue.isNotEmpty()) {
                val spec = queue.removeFirst()
                val job = launch(start = CoroutineStart.LAZY) {
                    val tile = budget.overlay {
                        withContext(IODispatcher) { load(spec, offset) }
                    }
                    ensureActive()
                    tile.alpha = 1f
                    tiles[spec] = tile
                    jobs.remove(spec)
                    schedule()
                }
                jobs[spec] = job
                job.start()
            }
        }

        // An explicit single-worker policy gives the base first turn, including after a pan.
        val allowed = if (budget.limit == 1) snapshotFlow {
            val state = adapter.loadState
            state.visible > 0 && state.pending == 0
        } else flowOf(true)
        combine(adapter.map.tileCanvasState.windows, allowed, retryGeneration) { view, ready, _ -> view to ready }
            .collect { (view, ready) ->
                val visible = view.visibleWindow as? VisibleWindow.BoundsConstrained
                val inRange = base.zoomRange.first + view.level in grid.zoomRange
                window = view.takeIf { inRange }
                val wanted = linkedSetOf<TileSpec>()
                if (visible != null && inRange) {
                    visible.tileMatrix.visitTiles(visible.focus) { row, col ->
                        wanted.add(TileSpec(view.level, row, col, view.subSample))
                    }
                }
                // A base retry pauses the queue. Preserve a still-visible request that already
                // owns the single permit, otherwise retrying the base would download it twice.
                for (spec in jobs.keys.toList()) {
                    if (spec !in wanted) jobs.remove(spec)?.cancel()
                }
                for (spec in tiles.keys.toList()) if (spec !in wanted) tiles.remove(spec)
                queue.clear()
                if (ready) {
                    for (spec in wanted) if (spec !in tiles && spec !in jobs) queue.addLast(spec)
                    schedule()
                }
            }
    }

    private suspend fun load(spec: TileSpec, offset: Int): Tile {
        // Keep base-relative coordinates for drawing, source-relative coordinates for the loader.
        val address = spec.copy(zoom = spec.zoom + offset)
        val result = Tile(spec.zoom, spec.row, spec.col, spec.subSample, listOf(id), listOf(1f))
        val outcome = ReadOutcome()
        val stream = provider.readTile(address, outcome) ?: return result.apply { error = outcome.error }
        result.bitmap = try {
            stream.buffered().use {
                it.decodeFirstLayer(false, false, 2.0.pow(spec.subSample).toInt(), makeWorkerData())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        currentCoroutineContext().ensureActive()
        if (result.bitmap == null) {
            provider.invalidImage(address, outcome)
            result.error = outcome.error
        }
        return result
    }
}
