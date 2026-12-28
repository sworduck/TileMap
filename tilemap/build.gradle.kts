import java.io.ByteArrayOutputStream

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp)
    alias(libs.plugins.compose.compiler)
    `maven-publish`
}

kotlin {
    jvmToolchain(21)
    // Keep published Kotlin metadata readable by Kotlin 2.3 consumers.
    compilerOptions.languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation {}
    android {
        namespace = "dev.tilemap"
        compileSdk = 36
        minSdk = 24
        withHostTest {}
        compilerOptions.moduleName.set(project.name)
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    jvm("desktop") {
        compilerOptions.moduleName.set(project.name)
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlin.stdlib)
            api(libs.ui)
            api(libs.runtime)
            api(libs.layout)
            implementation(libs.foundation)
            implementation(libs.coroutines.core)
            implementation(libs.io)
        }
        androidMain.dependencies {
            api("androidx.compose.ui:ui:${libs.versions.jetpackCompose.get()}")
            implementation("androidx.compose.foundation:foundation:${libs.versions.jetpackCompose.get()}")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:${libs.versions.coroutines.get()}")
        }
        val desktopMain by getting {
            dependencies {
                api("org.jetbrains.compose.ui:ui:${libs.versions.composeDesktop.get()}")
                implementation("org.jetbrains.compose.foundation:foundation:${libs.versions.composeDesktop.get()}")
                implementation(libs.coroutines.swing)
            }
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        val desktopTest by getting {
            resources.srcDir("../sample/fixtures")
            dependencies {
                implementation(libs.foundation)
                implementation(libs.coroutines.swing)
                runtimeOnly("org.jetbrains.skiko:skiko-awt-runtime-windows-x64:${libs.versions.skiko.get()}")
            }
        }
    }
}

tasks.withType<Test>().configureEach {
    if (name == "desktopTest") {
        systemProperty("java.awt.headless", "true")
        systemProperty("tilemap.profile", providers.gradleProperty("profileMaps").getOrElse("false"))
        systemProperty("tilemap.cases", providers.gradleProperty("profileCases").getOrElse(""))
        providers.gradleProperty("profileRuns").orNull?.let { systemProperty("tilemap.runs", it) }
        providers.gradleProperty("profileJfr").orNull?.let {
            val recording = rootProject.file(it)
            recording.parentFile.mkdirs()
            jvmArgs("-XX:StartFlightRecording=filename=$recording,settings=profile,dumponexit=true")
        }
        outputs.dir(layout.buildDirectory.dir("profile"))
        outputs.dir(layout.buildDirectory.dir("audit"))
        providers.gradleProperty("realTrack").orNull?.let { path ->
            val track = rootProject.file(path)
            inputs.file(track)
            systemProperty("tilemap.track", track.absolutePath)
        }
        outputs.dir(layout.buildDirectory.dir("frames"))
    }
}

val typeCheckCompiler by configurations.creating
dependencies {
    typeCheckCompiler("org.jetbrains.kotlin:kotlin-compiler-embeddable:${libs.versions.kotlin.get()}")
}

// Compile as an outside caller against the actual artifact. Only a coordinate type error counts.
tasks.register<JavaExec>("checkCoordinateTypes") {
    group = "verification"
    val jar = tasks.named<Jar>("desktopJar")
    dependsOn(jar)
    classpath(typeCheckCompiler)
    mainClass.set("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler")
    val stderr = ByteArrayOutputStream()
    errorOutput = stderr
    isIgnoreExitValue = true
    val compilePath = files(jar, configurations.named("desktopCompileClasspath"))
    doFirst {
        args("-no-stdlib", "-no-reflect", "-jvm-target", "17", "-classpath", compilePath.asPath,
            "-d", layout.buildDirectory.dir("negative").get().asFile,
            file("src/negative/WrongCoordinates.kt"))
    }
    doLast {
        val message = stderr.toString(Charsets.UTF_8)
        val report = layout.buildDirectory.file("reports/negative.txt").get().asFile
        report.parentFile.mkdirs()
        report.writeText(message)
        val errors = message.lines().filter { "error:" in it }
        val rejected = file("src/negative/WrongCoordinates.kt").readLines()
            .mapIndexedNotNull { index, line -> if (line.startsWith("fun ")) index + 1 else null }
        check(executionResult.get().exitValue == 1 &&
            rejected.all { line -> errors.any { "WrongCoordinates.kt:$line:" in it } } &&
            errors.take(2).all { "GeoPoint" in it && "PixelPoint" in it } &&
            errors.none { "Unresolved reference" in it }) {
            "Expected coordinate and radius mismatches for each negative example. Compiler output:\n$message"
        }
    }
}
