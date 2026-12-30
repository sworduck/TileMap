// Keep security updates on the Android plugin classpath, outside published dependencies.
buildscript {
    dependencies {
        constraints {
            classpath("com.google.guava:guava:33.7.2-jre")
            classpath("org.apache.commons:commons-compress:1.28.0")
            classpath("io.netty:netty-codec-http2:4.1.142.Final")
            classpath("io.netty:netty-handler-proxy:4.1.142.Final")
            classpath("org.bouncycastle:bcprov-jdk18on:1.86")
            classpath("org.bouncycastle:bcpkix-jdk18on:1.86")
            classpath("org.bouncycastle:bcutil-jdk18on:1.86")
            classpath("org.jdom:jdom2:2.0.6.1")
            classpath("org.bitbucket.b_c:jose4j:0.9.6")
            classpath("org.apache.commons:commons-lang3:3.22.0")
        }
    }
}

plugins {
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("org.jetbrains.kotlin.multiplatform") version "2.4.21" apply false
    id("com.android.kotlin.multiplatform.library") version "8.13.2" apply false
}

// Lint and Android's test platform resolve a separate set of build tools.
// Upgrade only the affected requests, never the application's configurations.
subprojects {
    configurations.configureEach {
        if (name == "androidLintTool" || name.removePrefix("_internal-").startsWith("unified-test-platform-")) {
            resolutionStrategy.eachDependency {
                when {
                    requested.group == "com.google.guava" && requested.name == "guava" ->
                        useVersion("33.7.2-jre")
                    requested.group == "io.netty" && requested.version in
                        setOf("4.1.93.Final", "4.1.110.Final") -> useVersion("4.1.142.Final")
                    requested.group == "com.google.protobuf" && requested.version == "3.24.4" ->
                        useVersion("3.25.5")
                    requested.group == "org.apache.httpcomponents" && requested.name == "httpclient" &&
                        requested.version == "4.5.6" -> useVersion("4.5.14")
                    requested.group == "org.bouncycastle" && requested.version == "1.79" ->
                        useVersion("1.86")
                    // The emulator controller and test worker also resolve IO without Compress.
                    requested.group == "commons-io" && requested.name == "commons-io" &&
                        requested.version == "2.16.1" -> useVersion("2.20.0")
                    // AGP 8 and 9 request different Commons versions in their tool configurations.
                    requested.group == "org.apache.commons" && requested.name == "commons-compress" &&
                        requested.version in setOf("1.21", "1.27.1") -> useVersion("1.28.0")
                    requested.group == "org.apache.commons" && requested.name == "commons-lang3" &&
                        requested.version in setOf("3.16.0", "3.18.0", "3.20.0") -> useVersion("3.22.0")
                }
            }
        }
    }
}

// AGP 8 resolves Lint through a detached configuration outside the named tool classpaths.
subprojects {
    dependencies.components.withModule("com.android.tools.lint:lint-gradle") {
        allVariants {
            withDependencyConstraints {
                add("com.google.guava:guava:33.7.2-jre")
                add("org.bouncycastle:bcprov-jdk18on:1.86")
                add("org.bouncycastle:bcpkix-jdk18on:1.86")
                add("org.bouncycastle:bcutil-jdk18on:1.86")
                add("org.apache.commons:commons-lang3:3.22.0")
                add("org.apache.commons:commons-compress:1.28.0")
                add("org.apache.httpcomponents:httpclient:4.5.14")
            }
        }
    }
}
