package com.cottoloed.tesmcomposemap

import android.os.Bundle
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cottoloed.tesmcomposemap.ui.theme.TesmcomposemapTheme
import dev.tilemap.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private val Ink = Color(0xFF153B35)
private val Accent = Color(0xFF006B59)
private val Paper = Color(0xFFF5F6F1)
private val Coral = Color(0xFFCA4B2D)
private val SurfaceShape = RoundedCornerShape(18.dp)
private val mapStyle = TileMapStyle(background = Color(0xFFE1EAE3),markerColor = Accent,lineColor = Accent)
private data class Pin(val label: String, val point: GeoPoint)
private val squares = listOf(
    Pin("Адмиралтейство", GeoPoint(59.9375,30.3084)),
    Pin("Дворцовая площадь", GeoPoint(59.9388,30.3158)),
    Pin("Эрмитаж", GeoPoint(59.9405,30.3149))
)
private val town = listOf(
    Pin("Сад",GeoPoint(19.0,-29.0)),Pin("Мост",GeoPoint(0.0,0.0)),Pin("Кафе",GeoPoint(-18.0,31.0))
)

class MainActivity : ComponentActivity() {
    private var session by mutableStateOf<RequestBudget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TesmcomposemapTheme {
                MaterialTheme(colorScheme = lightColorScheme(primary = Accent, onSurface = Ink, surface = Paper)) {
                    MapLab(session, connect = {
                        if (session == null) session = RequestBudget(File(noBackupFilesDir, "osm-v1"))
                    }, disconnect = ::disconnect)
                }
            }
        }
    }

    private fun disconnect() {
        session?.stop()
        session = null
    }

    override fun onStop() {
        disconnect()
        super.onStop()
    }
}

@Composable
internal fun MapLab(session: RequestBudget?, connect: () -> Unit, disconnect: () -> Unit,
                    tileSource: TileSource<GeoPoint>? = null) {
    val online = session != null
    val book = remember { Checkbook() }
    var guide by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("TileMap", fontWeight = FontWeight.Bold, fontSize = 24.sp, color = Ink)
                Text(if (online) "Санкт-Петербург" else "Локальная карта", color = Accent, fontSize = 13.sp)
            }
            TextButton(onClick = { guide = true }) { Text(book.active?.let { "${it.id} · Итог" } ?: "Сценарии") }
        }
        key(session) {
            DisposableEffect(Unit) {
                onDispose { book.clearActive(); guide = false }
            }
            MapPanel(session, Modifier.weight(1f), book, guide, tileSource) { guide = false }
        }
        Button(onClick = { if (online) disconnect() else confirm = true },
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).heightIn(min = 50.dp)) {
            Text(if (online) "Остановить и вернуться" else "Открыть OpenStreetMap")
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Открыть карту Петербурга?") },
        text = { Text("Понадобится интернет. До $MAX_CALLS запросов за сеанс, по одному, без автоматических повторов. Тайлы хранятся на устройстве семь дней. При сворачивании приложения сеанс завершится.") },
        confirmButton = { TextButton(onClick = { confirm = false; connect() }) { Text("Открыть карту") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } }
    )
}

@Composable
private fun MapPanel(session: RequestBudget?, modifier: Modifier, book: Checkbook, guide: Boolean,
                     tileSource: TileSource<GeoPoint>?, close: () -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val online = session != null
    val places = if (online) squares else town
    val center = places[1].point
    val start = if (online) 16.0 else 3.0
    val state = rememberTileMapState(center, start)
    val scope = rememberCoroutineScope()
    val fault = remember { AtomicBoolean(false) }
    var showPins by remember { mutableStateOf(true) }
    var showPath by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<String?>(null) }
    val events = remember { Observations() }
    val current = book.active?.id
    var panel by remember(current) { mutableStateOf(false) }
    var swapped by remember(current) { mutableStateOf(false) }
    var window by remember { mutableStateOf(IntSize.Zero) }
    val inset = if (panel) 72.dp else 0.dp
    val bottom = with(androidx.compose.ui.platform.LocalDensity.current) { inset.roundToPx() }
    val overlap = current == "R08"
    val pins = remember(places, overlap) { if (overlap) places + Pin("Вторая", center) else places }
    fun read(): Reading {
        val anchor = state.pointToScreen(center)
        val delta = anchor?.minus(Offset(window.width / 2f, (window.height - bottom) / 2f))
        val distance = delta?.getDistance()
        val offset = distance?.let { String.format(Locale.ROOT,"%.1f px", it) } ?: "—"
        val view = String.format(Locale.ROOT, "z %.2f · %d×%d · низ %d · до креста %s · %s",
            state.zoom, window.width, window.height, bottom, offset, if (state.isViewportSettled) "покой" else "движение")
        return Reading(SystemClock.elapsedRealtime(), view, events.pins, events.background, events.idle,
            events.errors, events.stops, events.history, events.lastFailure, session?.traffic?.value)
    }
    if (guide) CheckDialog(book, session, ::read, close)
    val source = if (session == null) {
        remember(context) {
            xyzTileSource("sample-city", 0..3) { id ->
                if (fault.get()) throw IOException("Local test")
                withContext(Dispatchers.IO) {
                    context.assets.open("city/${id.z}/${id.x}/${id.y}.png").use { it.readBytes() }
                }
            }
        }
    } else {
        val remote = tileSource ?: rememberUrlTileSource(OSM_URL, zoomRange = 0..18,
            http = TileHttpOptions(maxConcurrentRequests = 1, maxRetries = 0)) {
            mapOf("User-Agent" to "TesmComposeMap/1.0 (Android; com.cottoloed.tesmcomposemap)")
        }
        remember(remote,session) { remote.intercept { id, next -> session.load(id,next) } }
    }
    var grouped by remember { mutableStateOf(false) }
    val clusters = if (grouped && showPins && current == null) {
        rememberMarkerClusters(state, places, Pin::label, Pin::point,
            options = ClusterOptions(radius = 96.dp), contentDescription = Pin::label,
            onItemClick = { events.pin(it.label); selected = it.label })
    } else null
    val art = remember {
        TilePlaceholders(loading = ColorPainter(Color(0xFFE5EEE9)),
            missing = ColorPainter(Color(0xFFCFD9DC)), error = ColorPainter(Color(0xFFFFD1C3)))
    }
    val path = remember(places) { places.map(Pin::point) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth().clip(SurfaceShape).testTag("map").onSizeChanged { window = it }) {
            TileMap(source, loading = TileLoading(parallelism = if (online) 1 else 4),
                placeholders = art, state = state, style = mapStyle, contentPadding = PaddingValues(bottom = inset),
                onViewportIdle = { events.idle++ },
                onTileError = {
                    events.errors++
                    events.lastFailure = "${it.kind} ${it.httpStatus ?: ""}".trim()
                },
                onMapClick = { events.background++; selected = null }) {
                if (showPath) {
                    if (current == null) polyline("guide", path, width = 3.dp) { selected = "Маршрут" }
                    else polyline("guide", path, width = 3.dp)
                }
                if (clusters != null) clusteredMarkers(clusters,
                    clusterDescription = { "Группа из ${it.items.size} меток" },
                    itemContent = { DefaultMapMarker(if (it.label == selected) Coral else Accent) })
                else if (showPins) markers(pins, key = { it.label }, position = { it.point },
                    contentDescription = { it.label }, zIndex = {
                        if (overlap) {
                            if ((it.label == "Вторая") != swapped) 2f else 0f
                        } else if (it.label == selected) 1f else 0f
                    },
                    onClick = { events.pin(it.label); selected = it.label }) { place ->
                    val highlight = if (overlap) place.label == "Вторая" else place.label == selected
                    DefaultMapMarker(if (highlight) Coral else Accent)
                }
            }
            if (current == "R01" || current == "R04") {
                Canvas(Modifier.matchParentSize()) {
                    val target = Offset(size.width / 2, (size.height - bottom) / 2)
                    val dx = Offset(10.dp.toPx(), 0f)
                    val dy = Offset(0f, dx.x)
                    drawLine(Coral, target - dx, target + dx, 2.dp.toPx())
                    drawLine(Coral, target - dy, target + dy, 2.dp.toPx())
                    state.pointToScreen(center)?.let {
                        drawCircle(Color(0xFF164FC8), 6.dp.toPx(), it, style = Stroke(2.dp.toPx()))
                    }
                }
            }
            if (panel) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(inset)
                .background(Ink).clickable { panel = false }.padding(10.dp)) {
                Text("Закрыть панель", color = Color.White)
            }
            val toolsAllowed = session == null || session.cacheOnly.collectAsState().value
            if (toolsAllowed) Box(Modifier.align(Alignment.TopStart).padding(10.dp)) {
                when (current) {
                    "R03" -> Button(enabled = state.isReady, onClick = {
                        scope.launch {
                            val flight = launch { state.animateTo(places[0].point) }
                            delay(75)
                            if (flight.isActive) {
                                state.stop()
                                events.stops++
                            }
                            flight.join()
                        }
                    }) { Text("Прервать полёт") }
                    "R04" -> Button(onClick = { panel = !panel }) { Text("Панель") }
                    "R06" -> Button(enabled = state.isReady, onClick = { state.reloadTiles() }) { Text("Перечитать") }
                    "R08" -> Button(onClick = { swapped = !swapped }) { Text("Сменить порядок") }
                }
            }
            MapZoomButtons(state, Modifier.align(Alignment.TopEnd).padding(10.dp), "Приблизить", "Отдалить")
            LoadingLine(state, Modifier.align(Alignment.TopCenter).padding(top = 5.dp))
            if (online) Text("© OpenStreetMap contributors", fontSize = 12.sp, color = Ink,
                modifier = Modifier.align(Alignment.BottomEnd).background(Color.White)
                    .clickable { uri.openUri("https://www.openstreetmap.org/copyright") }
                    .padding(horizontal = 10.dp,vertical = 6.dp))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = showPins, onClick = { showPins = !showPins; selected = null }, label = { Text("Метки") })
            FilterChip(selected = showPath, onClick = { showPath = !showPath }, label = { Text("Линия") })
            OutlinedButton(enabled = state.isReady, onClick = { scope.launch { state.moveTo(center, start) } }) {
                Text("К центру")
            }
            if (!online) OutlinedButton(enabled = state.isReady, onClick = {
                fault.set(true)
                state.reloadTiles()
            }) { Text("Сбой") }
            if (current == null) FilterChip(selected = grouped, enabled = showPins,
                onClick = { grouped = !grouped; selected = null }, label = { Text("Группы") })
        }
        Text(selected ?: "Нажмите на метку", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ink)
        Status(state,session) { fault.set(false) }
    }
}

@Composable
private fun LoadingLine(state: TileMapState<GeoPoint>, modifier: Modifier) {
    MapLoadIndicator(state.loadState, modifier)
}

@Composable
private fun Status(state: TileMapState<GeoPoint>, session: RequestBudget?, resetFault: () -> Unit) {
    val scope = rememberCoroutineScope()
    val traffic = session?.traffic?.collectAsState()?.value
    val frozen = session?.cacheOnly?.collectAsState()?.value == true
    val failed = state.loadState.failed > 0
    val error = state.tileError
    val zoom = String.format(Locale.ROOT,"%.1f",state.zoom)
    val status = if (traffic == null) "Без сети" else if (frozen)
        "Только кэш · Сеть ${traffic.attempts} · Диск ${traffic.hits} · Блок ${traffic.blocked}"
    else
        "Запросы ${traffic.attempts}/$MAX_CALLS   ·   Кэш ${traffic.hits}   ·   ${traffic.bytes / 1024} КиБ"
    Text("z $zoom   ·   $status",fontSize = 12.sp, color = Ink)
    val exhausted = traffic != null && traffic.attempts >= MAX_CALLS
    val message = when {
        traffic?.cacheFailed == true -> "Не удалось записать кэш. Сеанс остановлен."
        exhausted -> "Лимит запросов исчерпан. Доступны только сохранённые тайлы."
        session == null && failed -> "Учебный сбой. Выберите «Повторить»."
        session == null -> null
        error?.kind == TileErrorKind.HTTP_STATUS -> "Сервер ответил HTTP ${error.httpStatus}. Загрузка приостановлена."
        error?.kind == TileErrorKind.TIMEOUT -> "Время ожидания истекло."
        error?.kind == TileErrorKind.NETWORK -> "Не удалось подключиться к серверу."
        error != null -> "Не удалось загрузить тайл."
        traffic?.paused == true -> "Загрузка приостановлена."
        else -> null
    }
    if (message != null) {
        Row(Modifier.fillMaxWidth().background(Color(0xFFFFE9DB),RoundedCornerShape(14.dp)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f),color = Color(0xFF7B3211),fontSize = 13.sp)
            if (session == null && failed) {
                TextButton(enabled = state.isReady, onClick = {
                    resetFault()
                    state.tryRetryFailedTiles()
                }) { Text("Повторить") }
            } else if (session != null && !frozen && !exhausted && traffic?.cacheFailed != true &&
                traffic?.paused == true && error?.kind in listOf(TileErrorKind.NETWORK, TileErrorKind.TIMEOUT)) {
                TextButton(enabled = state.isReady, onClick = {
                    scope.launch {
                        session.resume()
                        // The paused budget returned null for skipped tiles. Refresh those misses too.
                        state.tryReloadTiles()
                    }
                }) { Text("Возобновить") }
            }
        }
    }
}

