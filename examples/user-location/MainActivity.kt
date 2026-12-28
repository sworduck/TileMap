package example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.location.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val source: TileSource<GeoPoint>? = null
            var enabled by rememberSaveable { mutableStateOf(false) }
            val request = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
                // Recheck the actual grant even after a denial or a partial grant.
                enabled = true
            }
            val reading = rememberAndroidLocation(enabled)
            val message = when (reading.status) {
                LocationStatus.Inactive -> "Геолокация выключена"
                LocationStatus.PermissionRequired -> "Нет доступа к геопозиции"
                LocationStatus.Disabled -> "Включите геолокацию в настройках устройства"
                LocationStatus.Waiting -> "Ожидаем координаты"
                LocationStatus.Available -> if (reading.access == LocationAccess.Approximate)
                    "Приблизительное местоположение" else "Позиция получена"
                LocationStatus.Stale -> "Позиция устарела. Ждём новую"
                LocationStatus.Unavailable -> "Источник недоступен"
            }
            Column(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding()) {
                BasicText(message, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                if (!enabled || reading.status == LocationStatus.PermissionRequired) {
                    Action(if (enabled) "Запросить снова" else "Показать мою позицию") {
                        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                            PackageManager.PERMISSION_GRANTED) enabled = true
                        else {
                            enabled = false
                            request.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,
                                Manifest.permission.ACCESS_FINE_LOCATION))
                        }
                    }
                }
                if (reading.status == LocationStatus.PermissionRequired) {
                    Action("Настройки доступа") {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", packageName, null)))
                    }
                }
                if (reading.status == LocationStatus.Disabled) {
                    Action("Настройки геолокации") { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                }
                if (enabled) Action("Отключить геолокацию") { enabled = false }
                Box(Modifier.weight(1f)) { LocationMap(reading.location, source, enabled) }
            }
        }
    }
}

@Composable
private fun Action(label: String, click: () -> Unit) {
    BasicText(label, Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = click)
        .padding(horizontal = 16.dp, vertical = 14.dp))
}
