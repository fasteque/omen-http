// Shared conventions for every published Omen library module.
plugins {
    `java-library`
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
    withSourcesJar()
    withJavadocJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

val mainSources = sourceSets.main.get().java.srcDirs
tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).apply {
        encoding = "UTF-8"
        addBooleanOption("Xdoclint:all", true)
        addBooleanOption("Werror", true)
        // Internal packages stay resolvable through the source path but are not documented (see exclude below).
        addStringOption("-source-path", mainSources.joinToString(File.pathSeparator) { it.absolutePath })
    }
    exclude("**/internal/**")
}

// Tests run on the compile toolchain (JDK 25) unless -Pomen.testJavaVersion=<n> picks another JDK, as CI does to
// check the Java 17 bytecode on older runtimes.
val testJavaVersion = providers.gradleProperty("omen.testJavaVersion")
tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    if (testJavaVersion.isPresent) {
        javaLauncher = javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(testJavaVersion.get())
        }
    }
}

val licenseFile = rootProject.layout.projectDirectory.file("LICENSE")
tasks.withType<Jar>().configureEach {
    from(licenseFile) {
        into("META-INF")
    }
}
