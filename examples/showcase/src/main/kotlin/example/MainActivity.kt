package example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tilemap.editor.rememberLineEditor

internal val Ink = Color(0xFF12293B)
internal val Muted = Color(0xFF526775)
internal val Violet = Color(0xFF593BE8)
internal val Mint = Color(0xFF0C795F)
internal val Lilac = Color(0xFFEFECFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { WalkApp() }
    }
}

@Composable
internal fun Label(text: String, size: Int, color: Color = Ink, bold: Boolean = false) {
    BasicText(text, style = TextStyle(color = color, fontSize = size.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium))
}

@Composable
internal fun Chip(text: String, enabled: Boolean = true, action: () -> Unit) {
    val inset = if (LocalDensity.current.fontScale > 1.3f) 9.dp else 17.dp
    Box(Modifier.clip(RoundedCornerShape(16.dp)).background(if (enabled) Violet else Muted)
        .clickable(enabled = enabled, role = Role.Button, onClick = action)
        .heightIn(min = 48.dp).padding(horizontal = inset, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Label(text, 14, Color.White, true)
    }
}

@Composable
private fun Brand(online: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 19.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(32.dp)) {
            val u = size.width / 32
            listOf(20f to Ink, 14f to Violet, 8f to Color(0xFF37D5AF)).forEach { (cy, color) ->
                drawPath(Path().apply {
                    moveTo(u, cy*u)
                    lineTo(16*u, (cy-7)*u)
                    lineTo(31*u, cy*u)
                    lineTo(16*u, (cy+7)*u)
                    close()
                }, color)
            }
        }
        Spacer(Modifier.width(8.dp))
        Label("TileMap", 22, bold = true)
        Spacer(Modifier.weight(1f))
        Row(Modifier.clip(CircleShape).background(if (online) Lilac else Color(0xFFE4F7F1))
            .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            val tint = if (online) Violet else Mint
            Box(Modifier.size(7.dp).background(tint, CircleShape))
            Spacer(Modifier.width(6.dp))
            Label(if (online) "Online" else "On device", 12, tint, true)
        }
    }
}

@Composable
private fun NavIcon(index: Int, tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val u = size.width / 24f
        fun point(x: Int, y: Int) = Offset(x*u, y*u)
        fun line(x: Int, y: Int, x1: Int, y1: Int) =
            drawLine(tint, point(x,y), point(x1,y1), 2*u, StrokeCap.Round)
        val stroke = Stroke(2*u)
        when (index) {
            0 -> {
                drawCircle(tint, 3*u, point(5,18), style = stroke)
                drawCircle(tint, 3*u, point(19,6), style = stroke)
                line(8,18,13,18)
                line(13,18,11,6)
                line(11,6,16,6)
            }
            1 -> {
                line(12,3,12,15)
                line(7,10,12,15)
                line(12,15,17,10)
                line(4,16,4,20)
                line(4,20,20,20)
                line(20,20,20,16)
            }
            2 -> {
                line(4,15,16,3)
                line(16,3,21,8)
                line(21,8,9,20)
                line(9,20,3,21)
                line(3,21,4,15)
                line(13,6,18,11)
            }
            else -> {
                drawCircle(tint, 8*u, style = stroke)
                drawCircle(tint, 3*u)
                line(12,1,12,4)
                line(12,20,12,23)
                line(1,12,4,12)
                line(20,12,23,12)
            }
        }
    }
}

@Composable
private fun WalkApp() {
    var page by rememberSaveable { mutableIntStateOf(0) }
    // Keep the in-memory document and its undo stack across tab changes.
    val draft = rememberLineEditor("walk", route, rememberTown().space)
    Column(Modifier.fillMaxSize().background(Color.White).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Brand(page == 3)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            key(page) {
                when (page) {
                    0 -> RouteScreen()
                    1 -> ArchiveScreen()
                    2 -> EditScreen(draft)
                    else -> LiveScreen()
                }
            }
        }
        Box(Modifier.height(1.dp).fillMaxWidth().background(Color(0xFFE8EDF0)))
        Row(Modifier.selectableGroup().padding(horizontal = 7.dp, vertical = 8.dp)) {
            listOf("Route", "Offline", "Edit", "Live").forEachIndexed { i, label ->
                val tint = if (page == i) Violet else Muted
                Column(Modifier.weight(1f).clip(RoundedCornerShape(15.dp))
                    .background(if (page == i) Lilac else Color.Transparent)
                    .selectable(page == i, role = Role.Tab, onClick = { page = i }).padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    NavIcon(i, tint)
                    Spacer(Modifier.height(3.dp))
                    Label(label, 12, tint, true)
                }
            }
        }
    }
}
