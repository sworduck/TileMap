# Shared map on Android

Open this directory separately in Android Studio. Select Gradle JDK 21, install Android SDK Platform 36 and sync online. Choose **app** and press **Run** on API 24 or later.

Zoom in to separate the stops, then tap one. [StopsMap.kt](shared/src/commonMain/kotlin/example/StopsMap.kt) renders the map and clusters in common Kotlin. [MainActivity.kt](app/src/main/kotlin/example/MainActivity.kt) displays the selected stop in an Android toast. The example uses online OpenStreetMap tiles.

`./gradlew :app:assembleDebug :shared:compileKotlinDesktop` checks the Android app and the shared Desktop JVM target. On Windows use `.\gradlew.bat`. The desktop target compiles the shared UI without a desktop launcher.
