// Keep security updates on the Android plugin classpath, outside published dependencies.
buildscript {
    dependencies {
        constraints {
            classpath("com.google.guava:guava:33.7.2-jre")
            classpath("org.apache.commons:commons-compress:1.28.0")
            classpath("io.netty:netty-codec-http2:4.1.142.Final")
            classpath("io.netty:netty-handler-proxy:4.1.142.Final")
            classpath("org.bouncycastle:bcprov-jdk18on:1.86")
            classpath("org.bouncycastle:bcpkix-jdk18on:1.86")
            classpath("org.bouncycastle:bcutil-jdk18on:1.86")
            classpath("org.jdom:jdom2:2.0.6.1")
            classpath("org.bitbucket.b_c:jose4j:0.9.6")
            classpath("org.apache.commons:commons-lang3:3.22.0")
        }
    }
}

plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.android.kmp) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
}

// Generated only in a release workspace. Normal builds retain local snapshot coordinates.
val releaseMetadata = java.util.Properties().apply {
    val path = rootProject.file("gradle/tilemap-release.properties")
    if (path.isFile) path.inputStream().use { load(it) }
}
allprojects {
    group = releaseMetadata.getProperty("group", "dev.tilemap")
    version = releaseMetadata.getProperty("version", "0.1.0-SNAPSHOT")
}

subprojects {
    plugins.withId("maven-publish") {
        // Keep per-module paths unique when several modules end up in one Android app.
        val module = project.name
        val embedded = module == "tilemap" || module == "tilemap-ktor"
        tasks.withType<Zip>().configureEach {
            if (name.endsWith("Jar") || name.endsWith("Aar")) {
                val base = "META-INF/dev.tilemap/$module"
                from(rootProject.file("LICENSE")) {
                    into(base)
                    rename { "MIT.txt" }
                }
                if (embedded) {
                    from(rootProject.file("LICENSES/Apache-2.0.txt")) { into(base) }
                    from(rootProject.file("NOTICE")) { into(base) }
                }
            }
        }
        extensions.configure<PublishingExtension> {
            publications.withType<MavenPublication>().configureEach {
                pom {
                    val (title, summary) = when (project.name) {
                        "tilemap-location" -> "TileMap Location" to "Optional foreground Android location for TileMap"
                        "tilemap-mbtiles" -> "TileMap MBTiles" to "Read-only raster MBTiles sources for TileMap on Android"
                        "tilemap-editor" -> "TileMap Editor" to "Optional Compose line and polygon editor for TileMap"
                        "tilemap-roads" -> "TileMap Roads" to "Viewport-based polyline collections for TileMap"
                        "tilemap-ktor" -> "TileMap Ktor" to "HTTPS XYZ tile sources for TileMap"
                        else -> "TileMap" to "Compose tile maps for Android and Desktop JVM"
                    }
                    name.set(title)
                    description.set(summary)
                    if (!releaseMetadata.isEmpty) {
                        val repo = releaseMetadata.getProperty("repository")
                        url.set(repo)
                        developers {
                            developer {
                                id.set(releaseMetadata.getProperty("owner"))
                                name.set(releaseMetadata.getProperty("developer"))
                                url.set(repo.substringBeforeLast('/'))
                            }
                        }
                        scm {
                            connection.set("scm:git:$repo.git")
                            developerConnection.set("scm:git:$repo.git")
                            url.set(repo)
                            tag.set("v" + project.version)
                        }
                    }
                    licenses {
                        license {
                            name.set("MIT License")
                            url.set("https://opensource.org/license/mit")
                            distribution.set("repo")
                            comments.set("Original TileMap code")
                        }
                        if (embedded) {
                            license {
                                name.set("Apache License, Version 2.0")
                                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                                distribution.set("repo")
                                comments.set(if (module == "tilemap") "Embedded MapComposeMP code" else "Adapted OkHttp code")
                            }
                        }
                    }
                }
            }
        }
    }
}

val checkEngineBoundary by tasks.registering {
    val sources = fileTree(".") {
        include("tilemap/src/**/*.kt", "tilemap-ktor/src/**/*.kt", "tilemap-roads/src/**/*.kt", "tilemap-editor/src/**/*.kt", "tilemap-mbtiles/src/**/*.kt", "tilemap-location/src/**/*.kt")
        exclude("tilemap/src/**/internal/mapcompose/**", "tilemap/src/**/internal/engine/**")
    }
    inputs.files(sources)
    doLast {
        val violations = sources.filter { "ovh.plrapps.mapcompose" in it.readText() || "dev.tilemap.internal.engine" in it.readText() }
        check(violations.isEmpty) { "MapComposeMP outside internal/mapcompose: ${violations.files}" }
    }
}

val checkRuntime by tasks.registering {
    doLast {
        fun modules(path: String, name: String): Set<String> {
            val config = project(path).configurations.getByName(name)
            return config.incoming.resolutionResult.allComponents.mapNotNull {
                it.moduleVersion?.let { id -> "${id.group}:${id.name}:${id.version}" }
            }.toSortedSet().also { ids ->
                val report = layout.buildDirectory.file("graphs/$name.txt").get().asFile
                report.parentFile.mkdirs()
                report.writeText(ids.joinToString("\n"))
            }
        }
        val android = modules(":androidApp", "releaseRuntimeClasspath")
        val desktop = modules(":sample", "desktopRuntimeClasspath")
        val consumer = modules(":androidApp", "releaseCompileClasspath")
        check(consumer.none { it.startsWith("ovh.plrapps:") }) { "Engine exposed to Android consumer" }
        check("ovh.plrapps:mapcompose-mp-android:1.1.7" in android)
        check("ovh.plrapps:mapcompose-mp-desktop:1.1.7" in desktop)
        check(android.any { ":kotlinx-coroutines-android:" in it })
        check(android.none { ":ui-tooling" in it })
        check(desktop.any { ":kotlinx-coroutines-swing:" in it })
        check(desktop.any { ":skiko-awt-runtime-windows-x64:" in it })
        check(desktop.none { "macos-arm64" in it })
        check((android + desktop).none { it.startsWith("io.ktor:") })
        check((android + desktop + consumer).none { it.startsWith("dev.tilemap:tilemap-editor") }) {
            "Editor must remain opt-in for applications that only use TileMap"
        }
    }
}

tasks.register("stage1") {
    group = "verification"
    dependsOn(checkEngineBoundary, checkRuntime, ":tilemap:assemble", ":tilemap-ktor:assemble",
        ":sample:desktopTest", ":sample:testAndroidHostTest",
        ":androidApp:assembleDebug", ":androidApp:assembleRelease")
}

tasks.register("stage2") {
    group = "verification"
    dependsOn("stage1", ":tilemap:desktopTest", ":tilemap:testAndroidHostTest", ":tilemap:checkCoordinateTypes")
}

tasks.register("stage3") {
    group = "verification"
    description = "Run the public TileMap tests and earlier engine, grid and Android checks."
    dependsOn("stage2")
}

tasks.register("stage4") {
    group = "verification"
    description = "Run camera, viewport, input, restoration and earlier verification suites."
    dependsOn("stage3")
}

tasks.register("stage5") {
    group = "verification"
    description = "Verify marker scenes, input, cancellation and all prior stages."
    dependsOn("stage4")
}

tasks.register("stage6") {
    group = "verification"
    description = "Verify polylines, viewport search, samples and previous stages."
    dependsOn("stage5")
}

tasks.register("stage85") {
    group = "verification"
    description = "Verify the Compose marker layer, indexed input, Android and previous stages."
    dependsOn("stage8")
}

tasks.register("stage8") {
    group = "verification"
    description = "Verify themes, overlays, route playback, diagnostic counters and earlier stages."
    dependsOn("stage7", ":benchmark:assembleBenchmark", ":androidApp:assembleBenchmark")
}

tasks.register("stage7") {
    group = "verification"
    description = "Verify HTTP tile sources, their lifecycle and all previous stages."
    dependsOn("stage6", ":tilemap-ktor:desktopTest", ":tilemap-ktor:testAndroidHostTest")
}

val androidAbiTools by configurations.creating
dependencies {
    androidAbiTools("org.jetbrains.kotlin:abi-tools:${libs.versions.kotlin.get()}")
}

val checkAndroidAbi by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Check the Android AARs against the public Kotlin JVM signatures."
    dependsOn(":tilemap:assemble", ":tilemap-ktor:assemble", ":tilemap-roads:assemble", ":tilemap-editor:assemble", ":tilemap-mbtiles:assembleRelease", ":tilemap-location:assembleRelease")
    classpath(androidAbiTools)
    mainClass.set(file("tools/AndroidAbi.java").absolutePath)
    args("tilemap", "tilemap-ktor", "tilemap-roads", "tilemap-editor", "tilemap-mbtiles", "tilemap-location")
}

tasks.register("stage10") {
    group = "verification"
    description = "Run host audit probes and all stage 9 checks. Device tests run separately."
    dependsOn("stage9", ":tilemap-mbtiles:test", ":tilemap-mbtiles:lintRelease",
        ":tilemap-location:test", ":tilemap-location:lintRelease")
}

tasks.register("stage9") {
    group = "verification"
    description = "Check both library APIs, Android binaries and earlier stages."
    dependsOn("stage85", ":tilemap:checkKotlinAbi", ":tilemap-ktor:checkKotlinAbi", ":tilemap-roads:checkKotlinAbi",
        ":tilemap-roads:desktopTest", ":tilemap-roads:testAndroidHostTest",
        ":tilemap-editor:checkKotlinAbi", ":tilemap-editor:desktopTest", ":tilemap-editor:testAndroidHostTest",
        checkAndroidAbi)
}

// Lint and Android's test platform resolve a separate set of build tools.
// Upgrade only the affected requests, never the application's configurations.
subprojects {
    configurations.configureEach {
        if (name == "androidLintTool" || name.removePrefix("_internal-").startsWith("unified-test-platform-")) {
            resolutionStrategy.eachDependency {
                when {
                    requested.group == "com.google.guava" && requested.name == "guava" ->
                        useVersion("33.7.2-jre")
                    requested.group == "io.netty" && requested.version in
                        setOf("4.1.93.Final", "4.1.110.Final") -> useVersion("4.1.142.Final")
                    requested.group == "com.google.protobuf" && requested.version == "3.24.4" ->
                        useVersion("3.25.5")
                    requested.group == "org.apache.httpcomponents" && requested.name == "httpclient" &&
                        requested.version == "4.5.6" -> useVersion("4.5.14")
                    requested.group == "org.bouncycastle" && requested.version == "1.79" ->
                        useVersion("1.86")
                    // The emulator controller and test worker also resolve IO without Compress.
                    requested.group == "commons-io" && requested.name == "commons-io" &&
                        requested.version == "2.16.1" -> useVersion("2.20.0")
                    // AGP 8 and 9 request different Commons versions in their tool configurations.
                    requested.group == "org.apache.commons" && requested.name == "commons-compress" &&
                        requested.version in setOf("1.21", "1.27.1") -> useVersion("1.28.0")
                    requested.group == "org.apache.commons" && requested.name == "commons-lang3" &&
                        requested.version in setOf("3.16.0", "3.18.0", "3.20.0") -> useVersion("3.22.0")
                }
            }
        }
    }
}
