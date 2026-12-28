
// AGP 8 resolves Lint through a detached configuration outside the named tool classpaths.
subprojects {
    dependencies.components.withModule("com.android.tools.lint:lint-gradle") {
        allVariants {
            withDependencyConstraints {
                add("com.google.guava:guava:33.7.2-jre")
                add("org.bouncycastle:bcprov-jdk18on:1.86")
                add("org.bouncycastle:bcpkix-jdk18on:1.86")
                add("org.bouncycastle:bcutil-jdk18on:1.86")
                add("org.apache.commons:commons-lang3:3.20.0")
                add("org.apache.commons:commons-compress:1.27.1")
                add("org.apache.httpcomponents:httpclient:4.5.14")
            }
        }
    }
}
