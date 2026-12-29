package dev.tilemap.networkexample

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tilemap.*

private val paper = Color(0xFFFAF9F5)
private val pine = Color(0xFF126452)
private val ink = Color(0xFF172D40)
private val shape = RoundedCornerShape(14.dp)
private val label = TextStyle(ink, 15.sp, FontWeight.Medium)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val local = xyzTileSource("example", 0..2) {
            assets.open("${it.z}/${it.x}/${it.y}.png").use { file -> file.readBytes() }
        }
        setContent { NetworkExample(local) }
    }
}

@Composable
private fun NetworkExample(local: TileSource<GeoPoint>) {
    // Keep potentially private input out of saved instance state.
    var input by remember { mutableStateOf("") }
    var active by remember { mutableStateOf<String?>(null) }
    var invalid by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun connect() {
        val text = input.trim()
        invalid = !isValidTileUrlTemplate(text)
        if (!invalid) {
            focus.clearFocus()
            active = text
        }
    }

    Column(Modifier.fillMaxSize().background(paper).safeDrawingPadding().imePadding().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText("TileMap", Modifier.weight(1f), style = TextStyle(ink, 26.sp, FontWeight.Bold))
            BasicText(if (active == null) "Локальная карта" else "HTTPS  /  XYZ", style = label.copy(color = pine))
        }
        BasicTextField(input, { input = it; invalid = false }, singleLine = true, textStyle = label,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { connect() }),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Шаблон HTTPS" }
                .background(Color.White, shape).border(1.dp, if (invalid) Color.Red else pine, shape)
                .padding(14.dp),
            decorationBox = { field ->
                if (input.isEmpty()) BasicText("https://…/{z}/{x}/{y}.png", style = label.copy(color = Color.Gray))
                field()
            })
        if (invalid) BasicText("Укажите HTTPS-адрес с {z}, {x} и {y}", style = label.copy(color = Color(0xFF98270B)))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Открыть", ::connect)
            Action("Локально") {
                focus.clearFocus()
                invalid = false
                active = null
                input = ""
            }
        }
        val url = active
        key(url) {
            val state = rememberTileMapState(GeoPoint(0.0, 0.0), 2.0)
            val error = state.tileError
            Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFFE5ECE8), shape).clip(shape)) {
                if (url == null) TileMap(local, state = state)
                else TileMap(url = url, state = state)
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val status = error?.let {
                    when (it.kind) {
                        TileErrorKind.HTTP_STATUS -> "Ответ сервера · ${it.httpStatus}"
                        TileErrorKind.TIMEOUT -> "Истекло время ожидания"
                        TileErrorKind.RESPONSE_TOO_LARGE -> "Слишком большой ответ"
                        TileErrorKind.INVALID_IMAGE -> "Нужен PNG или JPEG 256 × 256"
                        TileErrorKind.NETWORK -> "Ошибка соединения"
                        TileErrorKind.PROVIDER -> "Ошибка источника"
                    }
                } ?: if (url == null) "Введите шаблон своего сервера. Без него карта работает из файлов."
                    else "Показана сетка XYZ · 256 px"
                BasicText(status, Modifier.weight(1f), style = label, maxLines = 3)
                if (error != null) Action("Скрыть", state::dismissTileError)
                if (url != null && state.isReady) {
                    if (state.loadState.failed > 0) {
                        Action("Повторить") { state.tryRetryFailedTiles() }
                    } else {
                        Action("Обновить") { state.tryReloadTiles() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Action(text: String, action: () -> Unit) {
    Box(Modifier.clip(shape).background(pine).clickable(role = Role.Button, onClick = action)
        .heightIn(min = 48.dp).padding(horizontal = 15.dp), contentAlignment = Alignment.Center) {
        BasicText(text, style = label.copy(color = Color.White))
    }
}
