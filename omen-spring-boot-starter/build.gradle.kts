plugins {
    id("omen.java-library")
}

description = "Omen Spring Boot starter: configures Omen from omen.* properties and registers it on Spring Boot's RestClient, RestTemplate and WebClient builders."

dependencies {
    api(project(":omen-spring"))
    api(project(":omen-micrometer"))

    // Optional: the application's own Spring Boot 4 decides the Boot and Spring Framework versions.
    compileOnly(libs.spring.boot.autoconfigure)
    compileOnly(libs.spring.boot.restclient)
    compileOnly(libs.spring.boot.webclient)
    compileOnly(libs.spring.web)
    compileOnly(libs.spring.webflux)
    compileOnly(libs.micrometer.core)

    annotationProcessor(libs.spring.boot.configuration.processor)
    annotationProcessor(libs.spring.boot.autoconfigure.processor)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.spring.boot.autoconfigure)
    testImplementation(libs.spring.boot.test)
    testImplementation(libs.spring.boot.restclient)
    testImplementation(libs.spring.boot.webclient)
    testImplementation(libs.spring.boot.configuration.metadata)
    testImplementation(libs.spring.web)
    testImplementation(libs.spring.webflux)
    testImplementation(libs.mockwebserver3)
    testImplementation(libs.micrometer.core)
    testImplementation(libs.spring.boot.micrometer.metrics)
    testRuntimeOnly(libs.snakeyaml) // README example test: YAML property source
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.jar {
    manifest {
        attributes("Automatic-Module-Name" to "ch.fasteque.omen.spring.boot")
    }
}

// The starter must publish omen-spring and omen-micrometer (and, through them, omen-core) only: Spring Boot and
// Micrometer come from the application.
val verifyRuntimeDependencies = tasks.register("verifyRuntimeDependencies") {
    group = "verification"
    description = "Fails if the starter resolves any runtime dependency other than omen-spring, omen-micrometer and omen-core."
    val allowed = setOf(":omen-spring", ":omen-micrometer", ":omen-core")
    val runtimeComponents = configurations.runtimeClasspath.map { cfg ->
        cfg.incoming.resolutionResult.allComponents
            .map { it.id }
            .filter { it !is ProjectComponentIdentifier || it.projectPath != project.path }
            .map { if (it is ProjectComponentIdentifier) it.projectPath else it.displayName }
    }
    inputs.property("runtimeComponents", runtimeComponents)
    doLast {
        val unexpected = runtimeComponents.get().filterNot { it in allowed }
        check(unexpected.isEmpty()) { "omen-spring-boot-starter may only depend on omen-spring, omen-micrometer and omen-core, found: $unexpected" }
    }
}

tasks.named("check") {
    dependsOn(verifyRuntimeDependencies)
}

// Spring Boot's annotation processors read @ConfigurationProperties and the @Conditional* annotations without claiming
// them, so -Xlint:processing reports "No processor claimed any of these annotations". Only that key is disabled.
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:-processing")
}

// The configuration processor merges META-INF/additional-spring-configuration-metadata.json from the class output,
// so resources must be processed before compilation (Spring Boot reference, "Configuration Metadata").
tasks.compileJava {
    inputs.files(tasks.processResources)
}

// ReadmeExampleTest binds the application.yml example from the root README.
val readme = rootProject.layout.projectDirectory.file("README.md")
tasks.test {
    inputs.file(readme).withPathSensitivity(PathSensitivity.NONE).withPropertyName("readme")
    systemProperty("readme.path", readme.asFile.absolutePath)
}
