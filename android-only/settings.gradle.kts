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
        if (providers.gradleProperty("tilemapLocal").isPresent) {
            exclusiveContent {
                forRepository { maven { url = uri("repository") } }
                filter { includeGroup("dev.tilemap") }
            }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "TileMapAndroid"
include(":app", ":network")
