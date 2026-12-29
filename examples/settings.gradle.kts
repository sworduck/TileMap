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
rootProject.name = "TileMapExamples"
include(
    ":quick-start",
    ":showcase",
    ":markers",
    ":drag",
    ":place-picker",
    ":roads",
    ":mbtiles",
    ":simple-editor",
    ":geometry-editor",
    ":user-location",
)
