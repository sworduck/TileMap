@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.state

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CloseableCoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.tilemap.internal.engine.core.ColorFilterProvider
import dev.tilemap.internal.engine.core.Layer
import dev.tilemap.internal.engine.core.SpaceKey
import dev.tilemap.internal.engine.core.Tile
import dev.tilemap.internal.engine.core.TileCollector
import dev.tilemap.internal.engine.core.TileDrawList
import dev.tilemap.internal.engine.core.TileFrame
import dev.tilemap.internal.engine.core.progress
import dev.tilemap.internal.engine.core.TileMatrix
import dev.tilemap.internal.engine.core.visitTiles
import dev.tilemap.internal.engine.core.TileSpec
import dev.tilemap.TileError
import dev.tilemap.internal.engine.core.Viewport
import dev.tilemap.internal.engine.core.VisibleTiles
import dev.tilemap.internal.engine.core.VisibleTilesResolver
import dev.tilemap.internal.engine.core.VisibleWindow
import dev.tilemap.internal.engine.core.debounce
import dev.tilemap.internal.engine.core.spaceKey
import dev.tilemap.internal.engine.core.throttle
import kotlin.math.pow
import kotlin.time.TimeSource

/**
 * This class contains all the logic related to [Tile] management.
 * It defers [Tile] loading to the [TileCollector].
 * All internal data manipulation are thread-confined to a single background thread. This is
 * guarantied by the [scope] and its custom dispatcher.
 * Ultimately, it exposes the list of tiles to render ([tilesToRender]) which is backed by a
 * [MutableState]. A composable using [tilesToRender] will be automatically recomposed when this
 * list changes.
 *
 * @since 04/06/2019
 */
internal class TileCanvasState(
    parentScope: CoroutineScope, tileSize: Int,
    private val visibleTilesResolver: VisibleTilesResolver,
    workerCount: Int, highFidelityColors: Boolean
) {

    /* This view-model uses a dedicated background thread for its computations */
    private val singleThreadDispatcher = tileCanvasDispatcher()

    @Volatile
    private var isShutdown = false

    /* Once shut down, cancelled coroutines may still try to resume on the closed
     * singleThreadDispatcher. On Kotlin/Native, this throws while on the JVM the dispatcher silently
     * reroutes the task to Dispatchers.IO. */
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (!isShutdown) throw throwable
    }

    private val scope = CoroutineScope(
        parentScope.coroutineContext + singleThreadDispatcher + exceptionHandler
    )
    internal var tilesToRender by mutableStateOf(TileDrawList(emptyList()))
        private set
    private var tilesCollectedBySpace: Map<SpaceKey, Tile> = mapOf()

    private val _layerFlow = MutableStateFlow<List<Layer>>(listOf())
    internal val layerFlow = _layerFlow.asStateFlow()

    private val tilesOutput = Channel<Tile>(capacity = Channel.RENDEZVOUS)
    private val visibleStateFlow = MutableStateFlow<VisibleState?>(null)
    // Overlays follow the exact same resolved window, without waiting for base image downloads.
    internal val windows: Flow<VisibleTiles> = visibleStateFlow
        .mapNotNull { it?.takeIf { window -> window.layerIds.isNotEmpty() }?.visibleTiles }
        .distinctUntilChanged()
    internal var fadeInDuration by mutableIntStateOf(250)
        private set

    internal fun setFadeInDuration(value: Int) {
        fadeInDuration = value.coerceAtLeast(0)
    }
    internal var colorFilterProvider: ColorFilterProvider? by mutableStateOf(null)
    private val recycleChannel = Channel<Tile>(Channel.UNLIMITED)

    /**
     * So long as this debounced channel is offered a message, the lambda isn't called.
     */
    private val idleDebounced = scope.debounce<Unit>(400) {
        visibleStateFlow.value?.also { (visibleTiles, layerIds, opacities) ->
            evictTiles(visibleTiles, layerIds, opacities, aggressiveAttempt = true)
            renderTiles(visibleTiles, layerIds, opacities)
        }
    }

    private val renderTask = scope.throttle(wait = 34) {
        /* Evict, then render */
        val (lastVisible, ids, opacities) = visibleStateFlow.value ?: return@throttle
        evictTiles(lastVisible, ids, opacities)

        renderTiles(lastVisible, ids, opacities)
    }

    var frame by mutableStateOf(TileFrame(null, dev.tilemap.TileLoadState()))
        private set

    private fun renderTiles(
        visibleTiles: VisibleTiles,
        layerIds: List<String>,
        opacities: List<Float>
    ) {
        /* Right before sending tiles to the view, reorder them so that tiles from current level are
         * above others. */
        val tilesToRenderCopy = tilesCollected.sortedBy {
            /* As a side effect of sorting tiles, also set tile phases */
            if (visibleTiles.visibleWindow is VisibleWindow.InfiniteScrollX) {
                setTilePhases(it, visibleTiles.visibleWindow, visibleTiles.level, visibleTiles.visibleWindow.timeMark)
            }

            val priority =
                if (it.zoom == visibleTiles.level && it.subSample == visibleTiles.subSample) 100 else 0
            priority + if (layerIds == it.layerIds && opacities == it.opacities) 1 else 0
        }

        tilesToRender = TileDrawList(tilesToRenderCopy)
        frame = visibleTiles.progress(tilesToRenderCopy, layerIds.singleOrNull())
    }

    private val tilesCollected = mutableSetOf<Tile>()

    private val tileCollector: TileCollector

    init {
        /* Launch the TileCollector */
        tileCollector = TileCollector(
            workerCount = workerCount.coerceAtLeast(1),
            optimizeForLowEndDevices = !highFidelityColors,
            tileSize = tileSize
        )
        scope.launch {
            _layerFlow.collectLatest { layers ->
                if (layers.isEmpty()) return@collectLatest
                // The sender and receiver belong to the same layer generation. A suspended
                // send from the previous window must never become the new provider's first tile.
                coroutineScope {
                    val requests = Channel<TileSpec>(Channel.RENDEZVOUS)
                    launch { requests.collectNewTiles(layers) }
                    tileCollector.collectTiles(requests, tilesOutput, layers)
                }
            }
        }

        /* Launch a coroutine to consume the produced tiles */
        scope.launch {
            consumeTiles(tilesOutput)
        }

        /* This is very important to null a tile's bitmap on the main thread because this ensures
         * that on the next composition the bitmap won't be accessed.
         * In the future, if the Compose framework does multi-threaded rendering, another technique
         * will have to be used. Or, consider not using Bitmap.recycle() at all since it seems
         * not necessary for hardware bitmaps. */
        scope.launch(Dispatchers.Main) {
            for (t in recycleChannel) {
                val b = t.bitmap
                t.bitmap = null
                if (b != null) performRecycle(b)
            }
        }
    }

    fun setLayers(layers: List<Layer>) {
        _layerFlow.value = layers
    }

    /**
     * Forgets visible state and previously collected tiles.
     * To clear the canvas, call [forgetTiles], then [renderThrottled].
     */
    suspend fun forgetTiles() {
        scope.launch {
            visibleStateFlow.value = null
            tilesCollected.clear()
        }.join()
    }

    fun shutdown() {
        isShutdown = true
        scope.cancel()
        singleThreadDispatcher.close()
    }

    suspend fun setViewport(viewport: Viewport) {
        /* Thread-confine the tileResolver to the main thread */
        val visibleTiles = withContext(Dispatchers.Main) {
            visibleTilesResolver.getVisibleTiles(viewport)
        }

        withContext(scope.coroutineContext) {
            setVisibleTiles(visibleTiles)
        }
    }

    private fun setVisibleTiles(visibleTiles: VisibleTiles) {
        /* Feed the tile processing machinery */
        val layers = _layerFlow.value
        val layerIds = layers.map { it.id }
        val opacities = layers.map { it.alpha }
        val visibleTilesForLayers = VisibleState(visibleTiles, layerIds, opacities, retryGeneration)
        visibleStateFlow.value = visibleTilesForLayers

        renderThrottled()
    }

    private var retryGeneration = 0

    /** Re-open only failures from the displayed frame, on the same dispatcher as consumeTiles. */
    fun retryFailedTiles(layerId: String, selected: List<TileError>) {
        if (selected.isEmpty()) return
        scope.launch {
            val view = visibleStateFlow.value ?: return@launch
            if (view.layerIds.singleOrNull() != layerId || _layerFlow.value.singleOrNull()?.id != layerId) {
                return@launch
            }
            val requested = selected.associateBy { it.tile }
            val removed = tilesCollected.removeAll { tile ->
                val error = tile.error ?: return@removeAll false
                // An equal error from a later attempt must survive duplicate button presses.
                requested[error.tile] === error && tile.layerIds == view.layerIds && view.visibleTiles.contains(tile)
            }
            if (!removed) return@launch
            updateTileCollectedBySpace()
            renderTiles(view.visibleTiles, view.layerIds, view.opacities)
            // Reuse the normal ordering and worker limits. The overlay window stays unchanged.
            visibleStateFlow.value = view.copy(retryGeneration = ++retryGeneration)
        }
    }

    /** A new viewport cancels pending sends. Already decoded cells stay available. */
    private suspend fun SendChannel<TileSpec>.collectNewTiles(layers: List<Layer>) {
        val ids = layers.map { it.id }
        val opacities = layers.map { it.alpha }
        visibleStateFlow.collectLatest { visible ->
            if (visible == null || visible.layerIds != ids || visible.opacities != opacities) {
                return@collectLatest
            }
            when (val window = visible.visibleTiles.visibleWindow) {
                is VisibleWindow.BoundsConstrained -> sendSpecsForTileMatrix(visible, window.tileMatrix)
                is VisibleWindow.InfiniteScrollX -> {
                    sendSpecsForTileMatrix(visible, window.tileMatrix)
                    window.leftOverflow?.tileMatrix?.let { sendSpecsForTileMatrix(visible, it) }
                    window.rightOverflow?.tileMatrix?.let { sendSpecsForTileMatrix(visible, it) }
                }
            }
        }
    }

    private suspend fun SendChannel<TileSpec>.sendSpecsForTileMatrix(
        visibleState: VisibleState,
        tileMatrix: TileMatrix
    ) {
        val visibleTiles = visibleState.visibleTiles
        val focus = (visibleTiles.visibleWindow as? VisibleWindow.BoundsConstrained)?.focus
        tileMatrix.visitTiles(focus) { row, col ->
            val tile = Tile(
                zoom = visibleTiles.level,
                row = row,
                col = col,
                subSample = visibleTiles.subSample,
                layerIds = visibleState.layerIds,
                opacities = visibleState.opacities
            )
            val alreadyProcessed = tilesCollected.contains(tile)

            /* Only emit specs which haven't already been processed by the collector
             * Doing this now results in less object allocations than filtering the flow
             * afterwards */
            if (!alreadyProcessed) {
                send(
                    TileSpec(
                        visibleTiles.level,
                        row,
                        col,
                        visibleTiles.subSample
                    )
                )
            }
        }
    }

    /**
     * For each [Tile] received, add it to the list of collected tiles if it's visible. Otherwise,
     * recycle the tile.
     */
    private suspend fun consumeTiles(tileChannel: ReceiveChannel<Tile>) {
        for (tile in tileChannel) {
            val (lastVisible, layerIds, opacities) = visibleStateFlow.value ?: continue

            if (
                lastVisible.contains(tile)
                && !tilesCollected.contains(tile)
                && tile.layerIds == layerIds
                && tile.opacities == opacities
            ) {
                val tileWithSameSpace = tilesCollectedBySpace[tile.spaceKey()]
                if (tileWithSameSpace != null && (tileWithSameSpace.layerIds != tile.layerIds || tileWithSameSpace.opacities != tile.opacities)) {
                    // Only an image reaches the draw pass that clears overlaps. A chain of
                    // misses or errors must not keep prior layers (and their bitmaps) alive.
                    // partialEviction already drops older layers occupying this cell.
                    if (tile.bitmap != null && tileWithSameSpace.bitmap != null) {
                        tileWithSameSpace.overlaps = null
                        tile.overlaps = tileWithSameSpace
                    }
                    /* A tile already occupies the same space, so we don't need any fade-in */
                    tile.alpha = 1f
                } else {
                    tile.prepare()
                }
                tilesCollected.add(tile)
                renderThrottled()
            } else {
                tile.recycle()
            }
            fullEvictionDebounced()
        }
    }

    private fun fullEvictionDebounced() {
        idleDebounced.trySend(Unit)
    }

    /**
     * The alpha needs to be initialized to some arbitrary small value. If [fadeInDuration] is 0,
     * the alpha won't be updated and there won't be any fade-in effect.
     */
    private fun Tile.prepare() {
        alpha = if (fadeInDuration == 0) 1f else ALPHA_TICK_INIT
    }

    private fun VisibleTiles.contains(tile: Tile): Boolean {
        if (level != tile.zoom) return false
        return when (visibleWindow) {
            is VisibleWindow.BoundsConstrained -> {
                val colRange = visibleWindow.tileMatrix[tile.row] ?: return false
                subSample == tile.subSample && tile.col in colRange
            }

            is VisibleWindow.InfiniteScrollX -> {
                if (subSample != tile.subSample) return false
                visibleWindow.tileMatrix[tile.row]?.let { range ->
                    tile.col in range
                } == true ||
                        visibleWindow.leftOverflow?.tileMatrix?.get(tile.row)?.let { range ->
                            tile.col in range
                        } == true ||
                        visibleWindow.rightOverflow?.tileMatrix?.get(tile.row)?.let { range ->
                            tile.col in range
                        } == true
            }
        }
    }

    private fun VisibleTiles.intersects(tile: Tile): Boolean {
        fun checkIntersection(tileMatrix: TileMatrix, tile: Tile): Boolean {
            return if (level == tile.zoom) {
                val colRange = tileMatrix[tile.row] ?: return false
                tile.col in colRange
            } else {
                val curMinRow = tileMatrix.keys.minOrNull() ?: return false
                val curMaxRow = tileMatrix.keys.maxOrNull() ?: return false
                val curMinCol = tileMatrix.entries.firstOrNull()?.value?.first ?: return false
                val curMaxCol = tileMatrix.entries.firstOrNull()?.value?.last ?: return false

                if (tile.zoom > level) { // User is zooming out
                    val dLevel = tile.zoom - level
                    val minRowAtLvl = curMinRow.minAtGreaterLevel(dLevel)
                    val maxRowAtLvl = curMaxRow.maxAtGreaterLevel(dLevel)

                    val minColAtLvl = curMinCol.minAtGreaterLevel(dLevel)
                    val maxColAtLvl = curMaxCol.maxAtGreaterLevel(dLevel)
                    tile.row in minRowAtLvl..maxRowAtLvl && tile.col in minColAtLvl..maxColAtLvl
                } else { // User is zooming in
                    val dLevel = level - tile.zoom
                    val minRowAtLvl = tile.row.minAtGreaterLevel(dLevel)
                    val maxRowAtLvl = tile.row.maxAtGreaterLevel(dLevel)

                    val minColAtLvl = tile.col.minAtGreaterLevel(dLevel)
                    val maxColAtLvl = tile.col.maxAtGreaterLevel(dLevel)
                    curMinCol <= maxColAtLvl && minColAtLvl <= curMaxCol && curMinRow <= maxRowAtLvl &&
                            minRowAtLvl <= curMaxRow
                }
            }
        }

        return when (visibleWindow) {
            is VisibleWindow.BoundsConstrained -> checkIntersection(visibleWindow.tileMatrix, tile)
            is VisibleWindow.InfiniteScrollX -> {
                val mainIntersect = checkIntersection(visibleWindow.tileMatrix, tile)

                mainIntersect || (visibleWindow.leftOverflow != null && checkIntersection(
                    visibleWindow.leftOverflow.tileMatrix,
                    tile
                )) || (visibleWindow.rightOverflow != null && checkIntersection(
                    visibleWindow.rightOverflow.tileMatrix,
                    tile
                ))
            }
        }
    }

    private fun updateTileCollectedBySpace() {
        tilesCollectedBySpace = tilesCollected.associateBy {
            it.spaceKey()
        }
    }

    /**
     * Each time we get a new [VisibleTiles], remove all [Tile] from [tilesCollected] which aren't
     * visible or that aren't needed anymore and put their bitmap into the pool.
     */
    private fun evictTiles(
        visibleTiles: VisibleTiles,
        layerIds: List<String>,
        opacities: List<Float>,
        aggressiveAttempt: Boolean = false
    ) {
        val currentLevel = visibleTiles.level
        val currentSubSample = visibleTiles.subSample

        /* Always perform partial eviction */
        partialEviction(visibleTiles, layerIds, opacities)

        /* Only perform aggressive eviction when tile collector is idle */
        if (aggressiveAttempt && tileCollector.isIdle) {
            aggressiveEviction(currentLevel, currentSubSample, layerIds, opacities)
        }

        /* Now that tileCollected is cleaned up, update an internal data structure */
        updateTileCollectedBySpace()
    }

    /**
     * Evict:
     * * tiles of levels different than the current one, that aren't visible,
     * * tiles that aren't visible at current level, and tiles from current level which aren't made
     * of current layers
     */
    private fun partialEviction(
        visibleTiles: VisibleTiles,
        layerIds: List<String>,
        opacities: List<Float>
    ) {
        val currentLevel = visibleTiles.level
        val currentSubSample = visibleTiles.subSample
        val addedSet = mutableSetOf<SpaceKey>()

        val iterator = tilesCollected.iterator()
        while (iterator.hasNext()) {
            val tile = iterator.next()

            if (layerIds == tile.layerIds && opacities == tile.opacities) {
                val spaceHash = tile.spaceKey()
                addedSet.add(spaceHash)
            }

            if (layerIds.isEmpty() || tile.zoom != currentLevel && !visibleTiles.intersects(tile)) {
                iterator.remove()
                tile.recycle()
                continue
            }

            if (
                tile.zoom == currentLevel
                && tile.subSample == currentSubSample
                && (!visibleTiles.contains(tile) || tile.markedForSweep)
            ) {
                iterator.remove()
                tile.recycle()
            }
        }

        /* Now that we know all tiles with the latest layerIds and opacities, forget the other
         * tiles which occupy the same space. Don't recycle the associated bitmaps because some of
         * the latest tiles haven't been drawn yet. So we rely on garbage collection for these
         * bitmaps. */
        val secondPass = tilesCollected.iterator()
        while (secondPass.hasNext()) {
            val tile = secondPass.next()
            if (layerIds != tile.layerIds || opacities != tile.opacities) {
                val spaceHash = tile.spaceKey()
                if (addedSet.contains(spaceHash)) {
                    secondPass.remove()
                }
            }
        }
    }

    /**
     * Removes tiles of other levels, even if they are visible (although they should be drawn beneath
     * currently visible tiles).
     * Only triggered after the [idleDebounced] fires.
     */
    private fun aggressiveEviction(
        currentLevel: Int,
        currentSubSample: Int,
        layerIds: List<String>,
        opacities: List<Float>,
    ) {
        val iterator = tilesCollected.iterator()
        while (iterator.hasNext()) {
            val tile = iterator.next()

            /* Remove tiles at the same level but from other layers */
            if (
                tile.zoom == currentLevel
                && tile.subSample == currentSubSample
                && (tile.layerIds != layerIds || tile.opacities != opacities)
            ) {
                iterator.remove()
                tile.recycle()
            }

            /* Remove other tiles at different level and sub-sample */
            if ((tile.zoom != currentLevel && tile.subSample == 0)
                || (tile.zoom == 0 && tile.subSample != currentSubSample)
            ) {
                iterator.remove()
                tile.recycle()
            }
        }
    }

    /**
     * Post a new value to the observable. The view should update its UI.
     */
    private fun renderThrottled() {
        renderTask.trySend(Unit)
    }

    /**
     * After a [Tile] is no longer visible, recycle its Bitmap and Paint if possible, for later use.
     */
    private fun Tile.recycle() {
        sendToRecycle(recycleChannel)
    }

    private fun Int.minAtGreaterLevel(n: Int): Int {
        return this * 2.0.pow(n).toInt()
    }

    private fun Int.maxAtGreaterLevel(n: Int): Int {
        return (this + 1) * 2.0.pow(n).toInt() - 1
    }

    private fun setTilePhases(tile: Tile, visibleWindow: VisibleWindow.InfiniteScrollX, level: Int, timeMark: TimeSource.Monotonic.ValueTimeMark) {
        if (tile.zoom != level) return

        val left = visibleWindow.leftOverflow?.phase?.get(tile.col)
        val right = visibleWindow.rightOverflow?.phase?.get(tile.col)
        val inCenter = tile.col in (visibleWindow.tileMatrix[tile.row] ?: IntRange.EMPTY)
        tile.phases = if (left != null || right != null) {
            IntRange(
                start = left ?: (if (inCenter) 0 else 1),
                endInclusive = right ?: (if (inCenter) 0 else -1)
            )
        } else null
        tile.timeMark = timeMark
    }

    private data class VisibleState(
        val visibleTiles: VisibleTiles,
        val layerIds: List<String>,
        val opacities: List<Float>,
        val retryGeneration: Int
    )
}

internal const val ALPHA_TICK_INIT = 0.03f

internal expect fun Tile.sendToRecycle(recycleChannel: Channel<Tile>)
internal expect fun performRecycle(bitmap: ImageBitmap)
internal expect fun tileCanvasDispatcher(): CloseableCoroutineDispatcher
