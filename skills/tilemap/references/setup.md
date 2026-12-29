# Installation and Android troubleshooting

## Locate the artifacts

Check the host settings, version catalog and the repository that actually contains the requested version before changing Gradle. Choose one source for a given release.

- The **0.1.0** uses `io.github.sworduck`. For offline integration, the Maven ZIP unpacks to a folder containing `repository/io/github/sworduck/`. A signed Central bundle instead starts at `io/github/sworduck/`. Point Gradle at the directory directly containing `io/`. Keep Gradle module metadata and relative paths. Check the requested module and Android variants exist. A ZIP, single AAR or source checkout is insufficient as a Maven directory.
- A development checkout normally publishes `dev.tilemap:<artifact>:0.1.0-SNAPSHOT` under `android-only/repository/dev/tilemap/`. Use the checkout's build instructions and that group in both filters and dependencies. Kotlin imports stay under `dev.tilemap` in either case.
- For a release confirmed on Central use the existing `mavenCentral()` and remove any obsolete exclusive local filter for these modules. If no usable repository exists, identify the missing bundle or repository instead of inventing a URL or claiming availability.

For the local candidate, merge this into the existing `dependencyResolutionManagement.repositories` in root `settings.gradle.kts`. Adapt the relative path. Keep `google()` and `mavenCentral()` for other dependencies. Where the same group also hosts other libraries, narrow the filter to the required TileMap modules and variants.

~~~kotlin
exclusiveContent {
    forRepository { maven { url = uri("repository") } }
    filter { includeGroup("io.github.sworduck") }
}
~~~

Use app dependencies, not plugin repositories. Preserve verification rules and any repository centralization policy. Verify local hashes from a trusted bundle if the host enforces dependency verification.

With strict Gradle verification the logical AAR name can differ from the file on disk. In the matching `.module` variant, `files[].name` may be `tilemap.aar` while `files[].url` points to `tilemap-android-0.1.0.aar`. Compare the bytes against the trusted release and its SHA-256, then use the verified digest for the exact artifact name Gradle requested. Never bypass verification or trust a whole group to resolve a mismatch.

## Android with Compose

For an interactive OSM screen add this inside `dependencies` in `app/build.gradle.kts`.

~~~kotlin
implementation("io.github.sworduck:tilemap-ktor:0.1.0")
~~~

Call the composable from the existing screen or `setContent`. The network module merges `INTERNET` into the app manifest. No API key or location permission is needed to view this map. [Source choices and usage limits](sources.md).

~~~kotlin
// CityMap.kt
import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.OsmMap

@Composable
fun CityMap() {
    OsmMap(center = GeoPoint(51.5074, -0.1278), zoom = 12.0)
}
~~~

## Check the host

- Tested app configuration for this candidate uses minSdk 24, compileSdk 36, Gradle 8.14.9, AGP 8.13.2, JDK 21, JVM target 17, Kotlin and Compose plugins 2.4.21 with Kotlin language 2.3. These are tested versions, not a reason to replace the host wrapper or change targetSdk. The library's own build uses a different wrapper.
- For unresolved imports, inspect `:app:dependencyInsight --dependency tilemap --configuration debugCompileClasspath`. Check package names, the consuming module, scope and sync errors. Published dependencies use unsuffixed artifact names. Let Gradle resolve variants.
- Run `./gradlew :app:assembleDebug :app:assembleRelease` or `.\gradlew.bat` with the same tasks on Windows. Use actual module and flavor names. Check the merged manifest and R8 warnings. A successful debug build alone cannot establish release compatibility.
- If AGP 8.13.2 reports Kotlin 2.4 metadata parsing problems in R8, the tested fallback is `compilerOptions.languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)` inside the module's `kotlin` block. Only use it when the code accepts that language level. Otherwise check compatible tooling. Keep host plugin and dependency choices unless a concrete incompatibility requires a change.
