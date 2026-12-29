# KMP and Desktop JVM

First check which targets the shared module actually builds. This candidate supports Android and Desktop JVM. For a host with additional targets, keep TileMap in a source set whose entire target set is supported. Use an Android app boundary when the shared code also builds for iOS or JS. Keep the user's existing target names and plugins.

For an Android + Desktop app sharing an OSM screen, merge the following into the shared module's Kotlin source sets. Use the [same repository and group](setup.md) as the host.

~~~kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("io.github.sworduck:tilemap-ktor:0.1.0")
        }
    }
}
~~~

- Shared code can use `tilemap`, `tilemap-ktor`, `tilemap-editor` and `tilemap-roads`. Add only the dependencies it uses. Use `api` when downstream code consumes types exposed by the module's public API.
- The Android host can open an archive or observe location, then pass a `TileSource<GeoPoint>` or `UserLocation?` to the shared UI. Put those add-ons in that host's `dependencies`, or in `androidMain.dependencies` if their callers live there. Keep `java.io.File`, activity results and Android permissions at that boundary.
- A JVM-only Compose Desktop application puts the shared artifacts in regular `dependencies`. Supply position from the host. Use the app identity and cache directory appropriate to the desktop distribution.
- With the test fixture's names run `./gradlew :app:assembleDebug :app:assembleRelease :shared:compileKotlinDesktop`. Check the Android runtime graph for desktop artifacts and the shared sources for Android imports.
