plugins {
    alias(libs.plugins.android.test)
}

android {
    namespace = "dev.tilemap.benchmark"
    compileSdk = 37
    targetProjectPath = ":androidApp"
    defaultConfig {
        minSdk = 28
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        create("benchmark") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

androidComponents {
    beforeVariants { it.enable = it.buildType == "benchmark" }
}

dependencies {
    // AndroidX Benchmark brings Wire into the trace processor. Keep both KMP
    // coordinates aligned on the release fixing CVE-2026-45799.
    constraints {
        implementation("com.squareup.wire:wire-runtime:6.4.7")
        implementation("com.squareup.wire:wire-runtime-jvm:6.4.7")
    }
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0-alpha06")
    implementation("androidx.test.uiautomator:uiautomator:2.4.0-beta02")
    implementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.test:runner:1.7.0")
}
