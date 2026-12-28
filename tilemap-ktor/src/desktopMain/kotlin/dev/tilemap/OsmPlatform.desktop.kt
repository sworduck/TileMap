package dev.tilemap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.io.File

// Only the launcher name may be sent. Never include the path or command-line arguments.
internal fun desktopAppName(launcher: String?, command: String?): String {
    val name = launcher?.takeIf { it.isNotBlank() } ?: command.orEmpty().substringBefore(' ')
    return name.substringAfterLast('/').substringAfterLast('\\').removeSuffix(".exe")
        .replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
        .takeIf { it.any(Char::isLetterOrDigit) } ?: "TileMap-Desktop"
}

@Composable
internal actual fun rememberOsmPlatform(): OsmPlatform = remember {
    val app = desktopAppName(System.getProperty("jpackage.app-path"), System.getProperty("sun.java.command"))
    OsmPlatform("$app (TileMap)") {
        val dir = File(System.getProperty("user.home"), ".cache/tilemap/$app")
        TileDiskCache(dir.absolutePath, "osm")
    }
}
