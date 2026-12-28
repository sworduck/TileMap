package dev.tilemap.demo

import androidx.compose.runtime.*
import dev.tilemap.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal data class Destination<P : Any>(val id: String, val title: String, val category: String, val point: P)
internal data class Filters(val text: String = "", val category: String? = null)
internal data class SearchKey<P : Any>(
    val access: String, val floor: String, val filters: Filters, val bounds: MapBounds<P>, val zoom: Double
)

/** Screen policy. Calls and publications are serialized on the UI dispatcher. */
internal class ViewportSearch<P : Any>(
    private val scope: CoroutineScope,
    private val find: suspend (SearchKey<P>) -> List<Destination<P>>
) {
    private var owner: Any? = null
    private var access = ""
    private var floor = ""
    private var stable: MapViewport<P>? = null
    private var sequence = 0L
    private var job: Job? = null
    private var requested: SearchKey<P>? = null

    var filters by mutableStateOf(Filters())
        private set
    var items by mutableStateOf(emptyList<Destination<P>>())
        private set
    var selectedId by mutableStateOf<String?>(null)
        private set
    val selected get() = items.firstOrNull { it.id == selectedId }
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    fun attach(token: Any, access: String, floor: String) {
        revoke()
        clearItems()
        stable = null
        owner = token
        this.access = access
        this.floor = floor
    }

    fun detach(token: Any) {
        if (owner !== token) return
        owner = null
        stable = null
        revoke()
        clearItems()
    }

    fun observe(token: Any, view: MapViewport<P>?, settled: Boolean) {
        if (owner !== token) return
        if (view == null || !settled) {
            if (stable != null) {
                stable = null
                revoke()
            }
            if (view == null) clearItems()
            return
        }
        stable = view
        load(token)
    }

    fun filter(next: Filters) {
        if (filters == next) return
        filters = next
        revoke()
        clearItems()
        owner?.let { load(it) }
    }

    fun select(id: String?) {
        selectedId = items.firstOrNull { it.id == id }?.id
    }

    fun retry() {
        val token = owner ?: return
        revoke()
        load(token)
    }

    private fun clearItems() {
        items = emptyList()
        selectedId = null
    }

    private fun revoke() {
        sequence++
        requested = null
        job?.cancel()
        job = null
        loading = false
        failed = false
    }

    private fun load(token: Any) {
        val view = stable ?: return
        val key = SearchKey(access, floor, filters, view.bounds, view.zoom)
        if (requested == key) return
        revoke()
        requested = key
        val ticket = sequence
        fun current() = owner === token && sequence == ticket && requested == key
        loading = true
        job = scope.launch {
            try {
                val results = find(key)
                if (!current()) return@launch
                items = results
                if (results.none { it.id == selectedId }) selectedId = null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (current()) failed = true
            } finally {
                if (current()) loading = false
            }
        }
    }
}

/** The owner also protects a reused screen model from a late response or detach. */
@Composable
internal fun <P : Any> BindSearch(
    state: TileMapState<P>, model: ViewportSearch<P>, access: String, floor: String
) {
    val token = remember(state, model, access, floor) { Any() }
    DisposableEffect(token) {
        model.attach(token, access, floor)
        onDispose { model.detach(token) }
    }
    LaunchedEffect(token) {
        snapshotFlow { state.viewport to state.isViewportSettled }.collect { (view, settled) ->
            model.observe(token, view, settled)
        }
    }
}

internal fun <P : Any> visiblePlaces(
    space: MapSpace<P>, key: SearchKey<P>, catalog: List<Destination<P>>
): List<Destination<P>> {
    val start = space.project(key.bounds.topLeft)
    val end = space.project(key.bounds.bottomRight)
    val filters = key.filters
    return catalog.filter { place ->
        val p = space.project(place.point)
        p.x in start.x..end.x && p.y in start.y..end.y &&
            (filters.category == null || place.category == filters.category) &&
            place.title.contains(filters.text.trim(), ignoreCase = true)
    }
}
