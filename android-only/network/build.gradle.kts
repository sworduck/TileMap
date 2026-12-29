plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.tilemap.networkexample"
    compileSdk = 37
    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 37
        versionCode = 1
        versionName = "0.1-dev"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    sourceSets["main"].assets.directories.add("../notices")
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    sourceSets["main"].assets.directories.add("../app/src/main/assets")
}

val localTileMap = providers.gradleProperty("tilemapLocal").isPresent
val tileMapGroup = if (localTileMap) "dev.tilemap" else "io.github.sworduck"
dependencies {
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation(if (localTileMap) "dev.tilemap:tilemap-ktor:0.1.0-SNAPSHOT" else "io.github.sworduck:tilemap-ktor:0.1.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation:1.12.1")
}

tasks.register("checkNetworkVariant") {
    group = "verification"
    doLast {
        fun graph(name: String): Set<String> {
            val modules = configurations.getByName(name).incoming.resolutionResult.allComponents
                .mapNotNull { it.moduleVersion?.toString() }.toSortedSet()
            val report = layout.buildDirectory.file("graphs/$name.txt").get().asFile
            report.parentFile.mkdirs()
            report.writeText(modules.joinToString("\n"))
            return modules
        }
        val compile = graph("releaseCompileClasspath")
        val runtime = graph("releaseRuntimeClasspath")
        check(!plugins.hasPlugin("org.jetbrains.kotlin.multiplatform"))
        check(compile.any { it.startsWith("$tileMapGroup:tilemap-ktor-android:") })
        check(compile.any { it.startsWith("$tileMapGroup:tilemap-android:") })
        check(compile.none {
            it.startsWith("ovh.plrapps:") || it.startsWith("io.ktor:") || it.startsWith("com.squareup.okhttp3:")
        })
        check(runtime.any { it.startsWith("com.squareup.okhttp3:okhttp-android:") })
        check(runtime.none { it.startsWith("com.squareup.okhttp3:okhttp-jvm:") })
        check(runtime.any { it.startsWith("io.ktor:ktor-client-okhttp") })
        check(runtime.none { it.startsWith("ovh.plrapps:mapcompose-mp-android:") })
        check(runtime.none { "desktop" in it || "skiko" in it || "ui-tooling" in it })
    }
}
