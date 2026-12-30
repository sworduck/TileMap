# River Walk

In Android Studio open [examples/](../), select **showcase** and press **Run**. Use Gradle JDK 21, Android SDK 36 and a device on API 24 or newer. The project uses Jetpack Compose, Gradle 8 and AGP 8. It has no multiplatform plugin.

- **Route** uses 85 bundled XYZ tiles of a fictional town. Tap any numbered stop, tap a highlighted segment or use Next stop. The blue dot is a simulated position.
- **Offline** reads the same tiles from an MBTiles database. Try this tab in airplane mode.
- **Edit** lets you drag the route vertices and undo or redo a change. Use **Next vertex** to reach points that overlap. The in-memory draft survives tab changes. Recreating the activity starts a fresh draft.
- **Live** opens an OpenStreetMap view over London and makes network requests. The app asks for approximate foreground location only if you tap Enable location. Some phones throttle approximate updates. This overview accepts the last 12 minutes and shows the fix age. For a second provider on Android 12 or later, tap Try fused. Tap Center on me after a reading arrives to request map tiles for the area around you. The app does not send location fixes to a backend. An online tile service receives the coordinates of requested tiles.

### Continue after closing the app

Switching tabs keeps the River Walk draft in memory. Open [geometry-editor](../geometry-editor/README.md) to try persistence. Add a vertex, wait for the disk confirmation, stop and reopen the app, undo, redo and save. The [walkthrough](../geometry-editor/recovery.md) shows what should survive each restart and which code owns storage.

The first three screens are local. Gradle still needs network access for any uncached build dependencies. The optional Live tab is for light, interactive use subject to the [tile policy](https://operations.osmfoundation.org/policies/tiles/).

## Source

[MainActivity.kt](src/main/kotlin/example/MainActivity.kt) handles navigation. [Routes.kt](src/main/kotlin/example/Routes.kt) contains the route and stops. [Screens.kt](src/main/kotlin/example/Screens.kt) shows the offline archive, editing and live location. The [build script](build.gradle.kts) resolves all six modules through Maven Central.
