plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dev.tilemap.demo"
    compileSdk = 37
    defaultConfig {
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "0.1-dev"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    buildTypes {
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            isDebuggable = false
        }
    }
    sourceSets["main"].assets.directories.add("../sample/fixtures")
}

dependencies {
    implementation(project(":tilemap"))
    implementation(project(":sample"))
    implementation(libs.activity)
}
