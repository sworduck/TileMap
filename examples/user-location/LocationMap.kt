package example

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.tilemap.*

/** Shared Android and Desktop UI. A null source uses the normal OsmMap defaults. */
@Composable
fun LocationMap(location: UserLocation?, source: TileSource<GeoPoint>? = null, enabled: Boolean = true) {
    val camera = rememberTileMapState(GeoPoint(55.7512, 37.6184), 13.0)
    val follow = rememberMapFollowState(initiallyEnabled = false)
    var first by rememberSaveable(enabled) { mutableStateOf(enabled) }
    LaunchedEffect(enabled, camera.isReady, location != null) {
        if (!enabled) follow.pause()
        else if (first && camera.isReady && location != null) {
            first = false
            if (!follow.enabled) camera.moveTo(location.position)
        }
    }
    MapFollowEffect(camera, location?.position, follow)
    Column(Modifier.fillMaxSize()) {
        if (location != null) Row(verticalAlignment = Alignment.CenterVertically) {
            MapCenterButton(camera, location.position, label = "Показать мою позицию один раз")
            if (follow.enabled) {
                BasicText("Остановить слежение", Modifier.clickable(role = Role.Button) {
                    follow.pause()
                }.padding(16.dp))
            } else {
                BasicText("Следить за мной", Modifier.clickable(role = Role.Button) {
                    follow.resume()
                }.padding(16.dp))
            }
            val accuracy = location.accuracyMeters
            if (accuracy != null) BasicText("±" + accuracy.toInt() + " м")
        }
        OsmMap(state = camera, tileSource = source, modifier = Modifier.weight(1f),
            onGestureStart = { first = false }) {
            userLocation(location, contentDescription = "Моё местоположение")
        }
    }
}
