plugins {
    id("com.android.application")
@kotlinAndroid
    id("org.jetbrains.kotlin.plugin.compose")
}

@kotlinTarget
val fixture = providers.gradleProperty("testResources")
android {
    namespace = "@id"
    if (providers.gradleProperty("sdk36Minor").isPresent) {
        compileSdk { version = release(36) { minorApiLevel = 1 } }
    } else {
        compileSdk = 36
    }
    defaultConfig {
        minSdk = if (providers.gradleProperty("sdk36Minor").isPresent) 26 else 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    if (fixture.isPresent) {
        defaultConfig.applicationId = "@id.lab"
        sourceSets["main"].res.@resMethod(fixture.get() + "/res")
        sourceSets["main"].manifest.srcFile(fixture.get() + "/AndroidManifest.xml")
        buildTypes["release"].signingConfig = signingConfigs.getByName("debug")
    }
}

dependencies {
    @map
    @http
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation:1.11.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}

tasks.register("checkConsumer") {
    doLast {
        check(!plugins.hasPlugin("org.jetbrains.kotlin.multiplatform"))
        for (name in listOf("debugRuntimeClasspath", "releaseRuntimeClasspath", "releaseCompileClasspath")) {
            val modules = configurations.getByName(name).incoming.resolutionResult.allComponents
                .mapNotNull { it.moduleVersion?.toString() }.toSortedSet()
            val file = layout.buildDirectory.file("graphs/$name.txt").get().asFile
            file.parentFile.mkdirs()
            file.writeText(modules.joinToString("\n"))
            check(modules.none { "skiko" in it || "desktop" in it || "ovh.plrapps" in it })
            if (name.endsWith("RuntimeClasspath")) {
                check(modules.any { it.startsWith("dev.tilemap:tilemap-android:") })
                check(modules.any { it.startsWith("dev.tilemap:tilemap-editor-android:") } == @editor)
                check(modules.any { it.startsWith("dev.tilemap:tilemap-roads-android:") } == @roads)
                check(modules.any { it.startsWith("dev.tilemap:tilemap-ktor-android:") } == @network)
                check(modules.any { it.startsWith("com.squareup.okhttp3:okhttp-android:") } == @network)
                check(modules.none { it.startsWith("com.squareup.okhttp3:okhttp-jvm:") })
                check(modules.any { it.startsWith("io.ktor:") } == @network)
            }
        }
    }
}
