pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "TileMap"
include(":tilemap", ":tilemap-ktor", ":tilemap-roads", ":tilemap-editor", ":tilemap-mbtiles", ":tilemap-location", ":sample", ":androidApp", ":benchmark")
