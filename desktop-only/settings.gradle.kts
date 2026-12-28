pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository { maven { url = uri("../android-only/repository") } }
            filter { includeGroup("dev.tilemap") }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "TileMapDesktopConsumers"
include(":local", ":network")
