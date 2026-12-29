pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (providers.gradleProperty("tilemapLocal").isPresent) {
            exclusiveContent {
                val tileRepo = if (file("../tilemap/src").isDirectory) file("../android-only/repository")
                    else file("tilemap-repo")
                forRepository { maven { url = tileRepo.toURI() } }
                filter { includeGroup("dev.tilemap") }
            }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "tesmcomposemap"
include(":app")
 