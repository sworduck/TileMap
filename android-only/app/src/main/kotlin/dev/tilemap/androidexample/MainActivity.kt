package dev.tilemap.androidexample

import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tilemap.GeoPoint
import dev.tilemap.TileId
import dev.tilemap.TileSource
import dev.tilemap.UnitPoint
import dev.tilemap.xyzTileSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tiles = xyzTileSource(id = "local", zoomRange = 2..2) { tile ->
            assets.open("${tile.z}/${tile.x}/${tile.y}.png").use { it.readBytes() }
        }
        setContent {
            var inspecting by rememberSaveable { mutableStateOf(false) }
            var exploring by rememberSaveable { mutableStateOf(false) }
            val screens = rememberSaveableStateHolder()
            if (exploring) {
                BackHandler { exploring = false }
                dev.tilemap.demo.RouteExplorer(
                    read = { path -> assets.open(path.removePrefix("A/")).use { it.readBytes() } }
                ) { exploring = false }
            } else if (inspecting) {
                BackHandler { inspecting = false }
                TileInspector(tiles)
            } else screens.SaveableStateProvider("map") {
                MapExample(explore = { exploring = true }, read = { path -> assets.open(path).use { it.readBytes() } }) {
                    inspecting = true
                }
            }
        }
    }
}

// A fixed 4 × 4 contact sheet for the sample data at z = 2.
@Composable
private fun TileInspector(source: TileSource<GeoPoint>) {
    val cells = remember { List(16) { TileId(2, it % 4, it / 4) } }
    val images by produceState<List<ImageBitmap>>(emptyList(), source) {
        value = withContext(Dispatchers.IO) {
            cells.map { tile ->
                val bytes = checkNotNull(source.load(tile))
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
            }
        }
    }
    var selected by rememberSaveable { mutableIntStateOf(7) }
    val tile = cells[selected]
    val center = source.space.unproject(UnitPoint((tile.x + 0.5) / 4, (tile.y + 0.5) / 4))
    val ink = Color(0xFF172D40)
    val accent = Color(0xFF126452)
    Column(
        Modifier.fillMaxSize().background(Color(0xFFFAF9F5)).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            BasicText("TileMap  /  XYZ", style = TextStyle(ink, 26.sp, FontWeight.Bold))
            BasicText("Выберите тайл, чтобы узнать координаты его центра.", style = TextStyle(ink, 16.sp))
            Column(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp))) {
                images.chunked(4).forEachIndexed { row, line ->
                    Row(Modifier.weight(1f)) {
                        line.forEachIndexed { col, bitmap ->
                            val i = row * 4 + col
                            val border = if (i == selected) Modifier.border(4.dp, accent) else Modifier
                            Image(bitmap, "Тайл 2/$col/$row", Modifier.weight(1f).fillMaxHeight()
                                .then(border).clickable { selected = i })
                        }
                    }
                }
            }
            BasicText("Тайл  ${tile.z}/${tile.x}/${tile.y}", style = TextStyle(accent, 22.sp, FontWeight.Bold))
            BasicText(
                String.format(Locale.ROOT, "Широта  %.5f°\nДолгота  %.5f°", center.latitude, center.longitude),
                style = TextStyle(ink, 18.sp, lineHeight = 28.sp)
            )
        }
    }
}
