package dev.tilemap

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.File

/** How rows are stored in the database. Callers always use absolute XYZ addresses. */
enum class MbTilesRows {
    /** Standard MBTiles, starting at the south edge. */
    Tms,
    /** Non-standard exports that number rows from the north edge. */
    Xyz
}

/** Raster formats accepted by this reader. */
enum class MbTilesFormat {
    /** PNG raster tiles. */
    Png,
    /** JPEG raster tiles. */
    Jpeg,
    /** WebP raster tiles. */
    WebP
}

/**
 * Limits for recovery after the fast header probes fail. A healthy first tile needs no extra query.
 * Each additional page contains at most 64 addresses. Reading stops at the first usable header.
 * Limits apply to recovery only. [MbTilesOptions.maxTileBytes] always applies to each individual tile.
 *
 * @property maxAdditionalTiles Number of additional addresses to inspect, or null for no row limit.
 * @property maxAdditionalBytes Combined encoded size allowed for additional reads, or null for no total limit.
 */
@Immutable
data class MbTilesSearch(
    val maxAdditionalTiles: Int? = 256,
    val maxAdditionalBytes: Long? = 8L * 1024 * 1024
) {
    init {
        require(maxAdditionalTiles == null || maxAdditionalTiles >= 0)
        require(maxAdditionalBytes == null || maxAdditionalBytes >= 0L)
    }

    /** Predefined budgets for inspecting a raster archive. */
    companion object {
        /** Fast probes followed by a bounded recovery pass. */
        val Default = MbTilesSearch()
        /** Only the original probes at the edges of the requested zoom levels. */
        val Quick = MbTilesSearch(0, 0)
        /** Explicitly permit searching the entire requested range. Large damaged archives can be slow. */
        val Exhaustive = MbTilesSearch(null, null)
    }
}

/**
 * Options for an immutable, local raster archive. Changing them reopens the file.
 *
 * @property rows Stored Y direction. Defaults to standard TMS, never guessed from a successful lookup.
 * @property zoomRange Explicit absolute levels to expose instead of those declared or inferred.
 *     May restrict a large archive. Opening uses [MbTilesSearch.Default] unless a different policy is supplied.
 * @property tileSize Expected square image edge in pixels. By default inferred from the image header.
 * @property id Public dataset identifier. Defaults to a unique ID per open, never a file path.
 *     Supply a stable ID for a shared memory cache. Do not put secrets in it.
 * @property revision Public content version. Change when replacing bytes for the same ID.
 *     Finish writing the replacement before switching files, never edit an open database.
 * @property maxTileBytes Maximum encoded bytes per tile. Over-limit data fails before transfer.
 */
data class MbTilesOptions(
    val rows: MbTilesRows = MbTilesRows.Tms,
    val zoomRange: IntRange? = null,
    val tileSize: Int? = null,
    val id: String? = null,
    val revision: String = "1",
    val maxTileBytes: Int = 1024 * 1024
) {
    init {
        require(zoomRange == null || (!zoomRange.isEmpty() && zoomRange.first >= 0 && zoomRange.last <= 30)) {
            "Invalid absolute zoom range"
        }
        require(tileSize == null || tileSize in 1..MAX_RASTER_EDGE) { "Invalid tile size" }
        require(id == null || id.isNotBlank()) { "Blank archive ID" }
        require(revision.isNotBlank()) { "Blank archive revision" }
        require(maxTileBytes > 0) { "maxTileBytes must be positive" }
    }
}

/**
 * Validated raster grid and optional display hints. Metadata is untrusted text.
 *
 * @property name Optional name supplied by the archive.
 * @property attribution Optional credit text from the archive. Display required credits in your UI.
 * @property bounds Optional coverage hint in Web Mercator limits. Does not restrict reads.
 * @property zoomRange Absolute XYZ levels exposed by the source.
 * @property tileSize Square image edge in physical pixels.
 * @property format Encoding detected in the first usable tile.
 * @property rows Stored row direction used by the adapter.
 */
class MbTilesInfo internal constructor(
    val name: String?,
    val attribution: String?,
    val bounds: MapBounds<GeoPoint>?,
    val zoomRange: IntRange,
    val tileSize: Int,
    val format: MbTilesFormat,
    val rows: MbTilesRows
)

/**
 * A scoped, read-only dataset. Use [source] with [TileMap] or [tileOverlay].
 *
 * @property source Concurrent tile loader valid only while its owning scope is open.
 * @property info Raster metadata and grid.
 * @property initialCenter Suggested camera center inside coverage, overridable by the application.
 * @property initialZoom Suggested display zoom for [initialCenter].
 */
class MbTilesArchive internal constructor(
    val source: TileSource<GeoPoint>,
    val info: MbTilesInfo,
    val initialCenter: GeoPoint,
    val initialZoom: Double
)

/** Failure categories without file paths, SQL or archive contents. */
enum class MbTilesError {
    /** File not found, not readable or could not be opened. */
    FileUnavailable,
    /** Damaged SQLite file or missing required tables, views or columns. */
    InvalidArchive,
    /** No raster tiles in the requested range. */
    Empty,
    /** Unsupported encoding, vector data or a conflicting format declaration. */
    UnsupportedFormat,
    /** Invalid tile coordinates, image dimensions or unsupported zoom range. */
    InvalidGrid,
    /** The encoded tile exceeded [MbTilesOptions.maxTileBytes]. */
    TileTooLarge,
    /** SQLite failed to read an opened source. */
    ReadFailed,
    /** The owning screen or block has released the archive. */
    Closed
}

/** Failure from [withMbTiles] or the underlying loader. [reason] is safe to expose in diagnostics. */
class MbTilesException internal constructor(
    val reason: MbTilesError,
    /** No usable header was found in the selected search. This alone does not prove corruption. */
    val sampleExhausted: Boolean = false
) : TileLoadException(TileLoadResult.Failure(
    if (reason == MbTilesError.TileTooLarge) TileErrorKind.RESPONSE_TOO_LARGE else TileErrorKind.PROVIDER,
    retryable = reason == MbTilesError.ReadFailed
)) {
    /** Human-readable diagnostic. Use [reason] for application logic. */
    override val message: String get() = reason.name
}

/** File opening state. Observe [TileMapState.loadState] separately for visible tiles. */
sealed interface MbTilesState {
    /** Currently opening and validating the file. */
    data object Loading : MbTilesState
    /** [archive] remains usable while this result belongs to the current screen. */
    class Ready internal constructor(val archive: MbTilesArchive) : MbTilesState
    /** [reason] describes the open failure. Call [retry] on the UI thread to reopen this file. */
    class Failed internal constructor(
        val reason: MbTilesError,
        /** See [MbTilesException.sampleExhausted]. Consider another zoom range or a larger search budget. */
        val sampleExhausted: Boolean,
        val retry: () -> Unit
    ) : MbTilesState
}

/**
 * Opens a trusted, immutable local MBTiles file off the main thread. Closes it on return,
 * exception or cancellation. File failures throw [MbTilesException]. Cancellation propagates.
 *
 * @param R Value produced by [block].
 * @param file Local SQLite file. Copy an asset or document to app storage before calling.
 * @param options Row order, grid overrides, content identity and encoded size limit.
 * @param block Runs in the caller's context. Keep it active while any map uses the source.
 *     Do not return a live source from this block.
 */
suspend fun <R> withMbTiles(
    file: File,
    options: MbTilesOptions = MbTilesOptions(),
    block: suspend (MbTilesArchive) -> R
): R = withMbTiles(file, MbTilesSearch.Default, options, block)

/**
 * Opens the archive with a custom recovery budget and closes it even on cancellation.
 * @param R Value returned by [block].
 * @param file Trusted local archive, immutable for the duration of [block].
 * @param search Header recovery policy after the normal fast probes.
 * @param options Grid, row order, identity and per-tile limits.
 * @param block Uses the open source in the caller's context. Do not return a live source.
 */
suspend fun <R> withMbTiles(
    file: File,
    search: MbTilesSearch,
    options: MbTilesOptions = MbTilesOptions(),
    block: suspend (MbTilesArchive) -> R
): R {
    // Assign inside the IO block so prompt cancellation on dispatch back cannot leak the handle.
    var reader: ArchiveReader? = null
    try {
        val archive = withContext(Dispatchers.IO) {
            val opened = ArchiveReader.open(file, options)
            reader = opened
            opened.prepare(search)
        }
        return block(archive)
    } finally {
        reader?.close()
    }
}

/**
 * Owns one archive for this composition. Recomposition with the same inputs retains the reader.
 * Changing files or options immediately hides the previous result and cancels its reads.
 *
 * @param file Trusted local raster MBTiles file, held read-only until disposal.
 * @param options Source settings compared by value. Change revision to reopen a replaced file.
 * @return [MbTilesState.Loading], [MbTilesState.Ready] or [MbTilesState.Failed] with a retry action.
 */
@Composable
fun rememberMbTiles(file: File, options: MbTilesOptions = MbTilesOptions()): MbTilesState =
    rememberMbTiles(file, MbTilesSearch.Default, options)

/**
 * Observes a local archive. A change of [search], [file] or [options] closes the previous reader.
 * @param file Trusted local raster archive.
 * @param search Header recovery policy. Switch to [MbTilesSearch.Exhaustive] on explicit user request.
 * @param options Grid, row order, identity and per-tile limits.
 */
@Composable
fun rememberMbTiles(
    file: File, search: MbTilesSearch, options: MbTilesOptions = MbTilesOptions()
): MbTilesState {
    var attempt by remember(file, search, options) { mutableIntStateOf(0) }
    val result = remember(file, search, options, attempt) { mutableStateOf<MbTilesState>(MbTilesState.Loading) }
    LaunchedEffect(result) {
        try {
            withMbTiles(file, search, options) { archive ->
                result.value = MbTilesState.Ready(archive)
                awaitCancellation()
            }
        } catch (error: MbTilesException) {
            currentCoroutineContext().ensureActive()
            val current = attempt
            result.value = MbTilesState.Failed(error.reason, error.sampleExhausted) {
                if (attempt == current) attempt++
            }
        }
    }
    return result.value
}
