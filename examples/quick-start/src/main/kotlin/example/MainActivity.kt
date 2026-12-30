package example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MapWithStatus() }
    }
}

@Composable
private fun MapWithStatus() {
    val start = GeoPoint(55.7512, 37.6184)
    val camera = rememberTileMapState(start, 12.0)
    val scope = rememberCoroutineScope()
    val load = camera.loadState
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        OsmMap(state = camera)
        MapZoomButtons(camera, Modifier.align(Alignment.CenterEnd).padding(8.dp),
            zoomInLabel = "Приблизить карту", zoomOutLabel = "Отдалить карту")
        // Overlay the status so it cannot change the viewport or trigger new tile requests.
        val notice = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
        if (load.failed > 0) {
            TileErrorBanner(camera, notice, retryLabel = "Повторить", message = {
                when (it.kind) {
                    TileErrorKind.NETWORK -> if (it.retryable) "Проверьте подключение к сети"
                        else "Не удалось установить защищённое соединение"
                    TileErrorKind.HTTP_STATUS -> when (it.httpStatus) {
                        429 -> "Слишком много запросов. Повторите позже"
                        401, 403 -> "Сервер запретил доступ к карте"
                        else -> "Ошибка сервера карты (HTTP ${it.httpStatus})"
                    }
                    TileErrorKind.TIMEOUT -> "Сервер карты не ответил вовремя"
                    else -> "Не удалось загрузить часть карты"
                }
            })
        } else if (load.missing > 0 && load.pending == 0) {
            // A missing tile (HTTP 204 or 404) is not a failed request. Change the view instead.
            val empty = load.missing == load.visible
            val zoomOut = camera.zoom > 1.0
            val label = when {
                !empty -> "Неполное покрытие. Сдвиньте карту или уменьшите масштаб"
                zoomOut -> "Здесь нет данных. Уменьшить масштаб"
                else -> "Здесь нет данных. Вернуться к начальной точке"
            }
            val action = if (!empty) Modifier else Modifier.clickable(role = Role.Button) {
                scope.launch {
                    if (camera.isReady) {
                        if (zoomOut) camera.zoomOut() else camera.moveTo(start, 12.0)
                    }
                }
            }
            BasicText(label, notice.background(Color.White).then(action).heightIn(min = 48.dp).padding(12.dp))
        } else if (load.pending > 0) {
            MapLoadIndicator(load, Modifier.fillMaxWidth())
        }
    }
}
