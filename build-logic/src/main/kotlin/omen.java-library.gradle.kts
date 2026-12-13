// Shared conventions for every published Omen library module.
import com.vanniktech.maven.publish.JavaLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar

plugins {
    `java-library`
    id("com.vanniktech.maven.publish")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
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

// Maven Central via the Sonatype Central Portal. Credentials and the signing key come from ~/.gradle/gradle.properties
// or ORG_GRADLE_PROJECT_* environment variables, never from this repository (see RELEASING.md).
mavenPublishing {
    configure(JavaLibrary(javadocJar = JavadocJar.Javadoc(), sourcesJar = SourcesJar.Sources()))
    publishToMavenCentral()
    signAllPublications()

    coordinates(project.group.toString(), project.name, project.version.toString())

    pom {
        name = project.name
        description = provider { project.description }
        inceptionYear = "2026"
        url = "https://github.com/fasteque/omen-http"
        licenses {
            license {
                name = "The Apache License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                distribution = "repo"
            }
        }
        developers {
            developer {
                id = "fasteque"
                name = "Daniele Altomare"
                url = "https://github.com/fasteque"
            }
        }
        scm {
            url = "https://github.com/fasteque/omen-http"
            connection = "scm:git:git://github.com/fasteque/omen-http.git"
            developerConnection = "scm:git:ssh://git@github.com/fasteque/omen-http.git"
        }
    }
}
