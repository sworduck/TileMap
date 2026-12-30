plugins {
    kotlin("jvm") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}

subprojects {
    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "org.jetbrains.kotlin.plugin.compose")
    val network = name == "network"
    val library = if (network) "tilemap-ktor" else "tilemap"
    val kotlin = extensions.getByType<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension>()
    kotlin.jvmToolchain(21)
    kotlin.sourceSets.getByName("main").kotlin.srcDir("../shared")
    val main = extensions.getByType<SourceSetContainer>().named("main").get()
    main.resources.srcDir("../../sample/fixtures")
    if (network) {
        // Compile the actual quick-start snippet from the repository alongside the examples.
        val snippets = layout.buildDirectory.dir("generated/readme")
        val readme = rootProject.file("../README.md")
        val extractReadme by tasks.registering {
            inputs.file(readme)
            outputs.dir(snippets)
            doLast {
                val block = readme.readText().split("~~~kotlin").drop(1)
                    .map { it.substringBefore("~~~") }.single { "fun PlacesMap(" in it }
                val source = snippets.get().file("QuickStart.kt").asFile
                source.parentFile.mkdirs()
                source.writeText("package quickstart\n" + block)
            }
        }
        kotlin.sourceSets.getByName("main").kotlin.srcDir(extractReadme)
    }
    val localTileMap = providers.gradleProperty("tilemapLocal").isPresent
    val tileMapGroup = if (localTileMap) "dev.tilemap" else "io.github.sworduck"
    dependencies {
        add("implementation", if (localTileMap) "dev.tilemap:$library:0.1.0-SNAPSHOT" else "io.github.sworduck:$library:0.2.0")
        add("implementation", "org.jetbrains.compose.foundation:foundation:1.12.2")
        add("implementation", "org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
        add("runtimeOnly", "org.jetbrains.skiko:skiko-awt-runtime-windows-x64:0.150.2")
    }
    tasks.register<JavaExec>("smoke") {
        dependsOn("classes")
        classpath(main.runtimeClasspath)
        mainClass.set("consumer.MainKt")
        systemProperty("java.awt.headless", "true")
        doFirst {
            fun graph(name: String): Set<String> {
                val ids = configurations.getByName(name).incoming.resolutionResult.allComponents
                    .mapNotNull { it.moduleVersion?.toString() }.toSortedSet()
                val file = layout.buildDirectory.file("graphs/$name.txt").get().asFile
                file.parentFile.mkdirs()
                file.writeText(ids.joinToString("\n"))
                return ids
            }
            val api = graph("compileClasspath")
            val runtime = graph("runtimeClasspath")
            check(api.none {
                it.startsWith("ovh.plrapps:") || it.startsWith("io.ktor:") || it.startsWith("com.squareup.okhttp3:")
            })
            check(runtime.any { it.startsWith("com.squareup.okhttp3:okhttp-jvm:") } == network)
            check(runtime.none { it.startsWith("com.squareup.okhttp3:okhttp-android:") })
            check(api.any { it.startsWith("$tileMapGroup:$library-desktop:") })
            check(runtime.none { it.startsWith("ovh.plrapps:mapcompose-mp-desktop:") })
            check(runtime.any { it.startsWith("io.ktor:") } == network)
            check(runtime.none { "macos-arm64" in it || "tilemap-android" in it })
            check(runtime.any { "skiko-awt-runtime-windows-x64" in it })
        }
    }
}
