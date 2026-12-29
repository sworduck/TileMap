package example

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.editor.*
import dev.tilemap.location.AndroidLocationOptions
import dev.tilemap.location.AndroidLocationProvider
import dev.tilemap.location.LocationStatus
import kotlinx.coroutines.delay
import dev.tilemap.location.rememberAndroidLocation
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

@Composable
internal fun ArchiveScreen() {
    val context = LocalContext.current
    val archive by produceState<Result<File>?>(null, context) {
        value = withContext(Dispatchers.IO) {
            try {
                val file = File(context.filesDir, "plan.mbtiles")
                if (!file.exists()) {
                    val temp = File.createTempFile("walk", ".tmp", context.filesDir)
                    try {
                        context.assets.open("plan.mbtiles").use { src ->
                            temp.outputStream().use { dst -> src.copyTo(dst) }
                        }
                        if (!temp.renameTo(file)) throw IOException("Cannot install map")
                    } finally {
                        temp.delete()
                    }
                }
                Result.success(file)
            } catch (error: IOException) {
                Result.failure(error)
            }
        }
    }
    val installed = archive ?: return Label("Preparing the map…", 16)
    val file = installed.getOrNull() ?: return Label("Cannot copy the map", 16)
    when (val opened = rememberMbTiles(file)) {
        MbTilesState.Loading -> Label("Opening the map…", 16)
        is MbTilesState.Failed -> Label("Cannot open the map", 16)
        is MbTilesState.Ready -> Column {
            val camera = rememberTileMapState(overview, 2.1)
            TileMap(opened.archive.source, Modifier.fillMaxWidth().weight(1f), state = camera) {
                polygon("park", listOf(town(250, 265), town(452, 265), town(452, 372),
                    town(342, 416), town(250, 416)), fillColor = Mint.copy(alpha = .25f),
                    strokeColor = Mint)
                marker("entrance", town(345, 353), contentDescription = "Park entrance")
            }
            Panel("OFFLINE   /   MBTILES", "Cedar Park") {
                Label("85 tiles", 15, Mint, true)
            }
        }
    }
}

@Composable
internal fun EditScreen(draft: GeometryEditor<GeoPoint, Unit>) {
    val source = rememberTown()
    val camera = rememberTileMapState(overview, 2.35)
    val editing = rememberLineEditing(draft, camera)
    val scope = rememberCoroutineScope()
    Column {
        TileMap(source, Modifier.fillMaxWidth().weight(1f), state = camera) {
            lineEditor(editing, color = Violet, width = 5.dp, handle = { info, active ->
                WalkHandle(info.isMidpoint, info.index + 1, if (active) Mint else Violet)
            })
        }
        // This also reaches vertices omitted by the collision filter at the current zoom.
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Next vertex", editing.canAct) {
                if (editing.canAct) {
                    editing.selectAdjacent(true)
                    editing.path.vertices.firstOrNull { it.id == editing.selectedId }?.let { vertex ->
                        scope.launch { if (camera.isReady) camera.moveTo(vertex.point) }
                    }
                }
            }
            Chip("Undo", editing.canUndo) { editing.undo() }
            Chip("Redo", editing.canRedo) { editing.redo() }
        }
    }
}

// The published 0.1.0 handle slot supplies the 48 dp touch target and accessibility label.
@Composable
private fun WalkHandle(midpoint: Boolean, number: Int, tint: Color) {
    if (midpoint) {
        Canvas(Modifier.size(24.dp)) {
            drawCircle(tint)
            drawCircle(Color.White, radius = 10.dp.toPx())
            drawLine(tint, Offset(6.dp.toPx(), center.y), Offset(18.dp.toPx(), center.y), 2.dp.toPx())
            drawLine(tint, Offset(center.x, 6.dp.toPx()), Offset(center.x, 18.dp.toPx()), 2.dp.toPx())
        }
    } else {
        val large = LocalDensity.current.fontScale > 1f || number > 99
        Box(Modifier.size(if (large) 46.dp else 32.dp).background(Color.White, CircleShape)
            .padding(3.dp).background(tint, CircleShape), contentAlignment = Alignment.Center) {
            BasicText(number.toString(), Modifier.padding(horizontal = 2.dp),
                style = TextStyle(Color.White, 13.sp, FontWeight.Bold),
                maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(2.sp, 13.sp, .5.sp))
        }
    }
}

@Composable
internal fun LiveScreen() {
    val permission = Manifest.permission.ACCESS_COARSE_LOCATION
    var enabled by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        enabled = it
        denied = !it
    }
    // Approximate updates can be spaced many minutes apart. Show an explicitly
    // dated last-known fix on this overview screen. Navigation needs fresher data.
    var useFused by remember { mutableStateOf(false) }
    val options = remember(useFused) {
        AndroidLocationOptions(
            provider = if (useFused) AndroidLocationProvider.Fused else AndroidLocationProvider.Automatic,
            maxAgeMillis = 12 * 60_000L
        )
    }
    val reading = rememberAndroidLocation(enabled, options)
    val location = reading.location
    val camera = rememberTileMapState(GeoPoint(51.5074, -0.1278), 12.0, saveCamera = false)
    val scope = rememberCoroutineScope()
    Column {
        OsmMap(state = camera, modifier = Modifier.fillMaxWidth().weight(1f)) {
            userLocation(location)
        }
        val title = when {
            denied -> "Access denied"
            !enabled -> "Live map"
            reading.status == LocationStatus.Disabled -> "Location off"
            reading.status == LocationStatus.Unavailable -> "Unavailable"
            reading.status == LocationStatus.PermissionRequired -> "Access needed"
            reading.status == LocationStatus.Stale -> "Fix expired"
            location == null -> "Locating…"
            else -> "Last position"
        }
        Panel("OPENSTREETMAP", title) {
            when {
                !enabled || reading.status == LocationStatus.PermissionRequired ->
                    Chip("Enable location") { request.launch(permission) }
                location != null -> Chip("Center on me") {
                    if (camera.isReady) scope.launch { camera.animateTo(location.position, 12.0) }
                }
                else -> Chip("Stop") { enabled = false }
            }
        }
        if (enabled) {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (location != null) {
                    FixAge(location.timeMillis)
                    Label("Centering requests nearby tiles from OpenStreetMap.", 13, Muted)
                } else {
                    Label("Approximate fixes may take several minutes. Only the last 12 minutes are used.", 13, Muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (Build.VERSION.SDK_INT >= 31) {
                        Chip(if (useFused) "Use automatic" else "Try fused") { useFused = !useFused }
                    }
                    if (location != null) Chip("Stop") { enabled = false }
                }
            }
        }
    }
}

@Composable
private fun FixAge(timestamp: Long?) {
    val now by produceState(System.currentTimeMillis(), timestamp) {
        while (true) {
            delay(5_000)
            value = System.currentTimeMillis()
        }
    }
    val seconds = timestamp?.takeIf { it in 1..now }?.let { (now - it) / 1_000 }
    val age = when {
        seconds == null -> "Time unavailable"
        seconds < 60 -> "$seconds seconds ago"
        seconds < 120 -> "1 minute ago"
        else -> "${seconds / 60} minutes ago"
    }
    Label("Approximate · $age", 13, Muted, true)
}
