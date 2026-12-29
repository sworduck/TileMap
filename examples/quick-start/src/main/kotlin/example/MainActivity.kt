package example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.tilemap.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MapWithStatus() }
    }
}

@Composable
private fun MapWithStatus() {
    val camera = rememberTileMapState(GeoPoint(55.7512, 37.6184), 12.0)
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
                    TileErrorKind.NETWORK -> "Проверьте подключение к сети"
                    TileErrorKind.TIMEOUT -> "Сервер карты не ответил вовремя"
                    else -> "Не удалось загрузить часть карты"
                }
            })
        } else if (load.missing > 0 && load.pending == 0) {
            BasicText(if (load.loaded == 0) "Здесь нет данных карты" else "Часть карты недоступна",
                notice.background(Color.White).padding(12.dp))
        } else if (load.pending > 0) {
            MapLoadIndicator(load, Modifier.fillMaxWidth())
        }
    }
}
