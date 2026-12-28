# River Walk

Open the generated project in Android Studio with JDK 21 and Android SDK 36. Run the app on API 24 or newer. The project uses Jetpack Compose, Gradle 8 and AGP 8. It has no multiplatform plugin.

- **Route** uses 85 bundled XYZ tiles of a fictional town. Tap any numbered stop, tap a highlighted segment or use Next stop. The blue dot is a simulated position.
- **Offline** reads the same tiles from an MBTiles database. Try this tab in airplane mode.
- **Edit** lets you drag the route vertices and undo or redo a change. The draft lasts as long as this screen.
- **Live** opens an OpenStreetMap view over London and makes network requests. The app asks for approximate foreground location only if you tap Enable location. Some phones throttle approximate updates. This overview accepts the last 12 minutes and shows the fix age. For a second provider on Android 12 or later, tap Try fused. Tap Center on me after a reading arrives to request map tiles for the area around you. The app does not send location fixes to a backend. An online tile service receives the coordinates of requested tiles.

The first three screens are local. Gradle still needs network access for any uncached build dependencies. The optional Live tab is for light, interactive use subject to the [tile policy](https://operations.osmfoundation.org/policies/tiles/).

## From the TileMap source checkout

After publishing the six modules to the local repository, run this command from the checkout root. Use a new directory for each generated project.

~~~sh
python -B examples/showcase/prepare.py build/river-walk --repo android-only/repository
~~~

Open `build/river-walk`. The three Kotlin files live together in the app's `example` package. Use `:app:checkShowcase` to verify that all six Android artifacts resolve.
