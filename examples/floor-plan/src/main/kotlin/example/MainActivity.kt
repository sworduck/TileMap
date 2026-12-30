package example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tilemap.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val png by produceState<ByteArray?>(null) {
                value = withContext(Dispatchers.Default) { renderPlan(1024, 1f, 0, 0) }
            }
            val ready = png ?: return@setContent
            val reader = remember {
                val fn: suspend (String) -> ByteArray = { path ->
                    withContext(Dispatchers.IO) { assets.open(path).use { it.readBytes() } }
                }
                fn
            }
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
                var mode by remember { mutableIntStateOf(0) }
                Row(Modifier.fillMaxWidth().selectableGroup()) {
                    listOf("PNG", "4 × 4", "z0–1").forEachIndexed { i, title ->
                        val active = mode == i
                        Box(Modifier.weight(1f).background(Color(if (active) 0xFF0F6564 else 0xFFE0EFEA))
                            .selectable(active, role = Role.Tab, onClick = { mode = i })
                            .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                            BasicText(title, style = TextStyle(if (active) Color.White else Color.Black, 14.sp))
                        }
                    }
                }
                key(mode) {
                    val original = when (mode) {
                        0 -> rememberSinglePngFloor(ready)
                        1 -> rememberTiledFloor(reader)
                        else -> remember {
                            val space = PixelSpace("floor-ab-two", 1024, 1024, levels = 2, tileSize = 512)
                            TileSource(space.id, space) { tile ->
                                withContext(Dispatchers.Default) {
                                    renderPlan(512, if (tile.z == 0) 0.5f else 1f, tile.x, tile.y)
                                }
                            }
                        }
                    }
                    val addresses = remember { ConcurrentHashMap.newKeySet<TileId>() }
                    val source = remember(original) {
                        TileSource(original.id, original.space, original.revision) { id ->
                            addresses.add(id)
                            original.load(id)
                        }
                    }
                    val state = rememberTileMapState(source)
                    val progress = state.loadState
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().weight(1f).padding(bottom = 4.dp), contentAlignment = Alignment.Center) {
                        FloorMap(source, Modifier.aspectRatio(1f), state, singleImage = mode == 0)
                    }
                    Column(Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                        val z = String.format(Locale.ROOT, "%.3f", state.zoom)
                        BasicText("План 1024 × 1024  ·  z = $z", style = TextStyle(fontSize = 14.sp))
                        BasicText("Загружено ${progress.loaded}/${progress.visible}  ·  Ошибок ${progress.failed}", style = TextStyle(fontSize = 14.sp))
                        BasicText("Адресов ${addresses.size}  ·  Уровни ${addresses.map { it.z }.distinct().sorted()}", style = TextStyle(fontSize = 14.sp))
                    }
                }
            }
        }
    }
}

// Synthetic A/B test geometry from the supplied FloorPlanTest fixture.
private fun renderPlan(size: Int, scale: Float, x: Int, y: Int): ByteArray {
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    try {
        val c = Canvas(bmp)
        c.translate(-x * size.toFloat(), -y * size.toFloat())
        c.scale(scale, scale)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xfff2e6b7.toInt())
        paint.color = 0xffacd9c3.toInt()
        c.drawRect(12f, 12f, 500f, 880f, paint)
        paint.color = 0xff1e5470.toInt()
        c.drawRect(524f, 12f, 1012f, 880f, paint)
        paint.textSize = 250f
        c.drawText("A", 155f, 515f, paint)
        paint.color = 0xffffffff.toInt()
        c.drawText("B", 675f, 515f, paint)
        return ByteArrayOutputStream().use { output ->
            check(bmp.compress(Bitmap.CompressFormat.PNG, 100, output))
            output.toByteArray()
        }
    } finally {
        bmp.recycle()
    }
}
