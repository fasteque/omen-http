plugins {
    id("omen.java-library")
}

description = "Omen core: rules over HTTP response headers, with zero runtime dependencies."

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// omen-core must never ship a runtime dependency (library-build spec).
val verifyNoRuntimeDependencies = tasks.register("verifyNoRuntimeDependencies") {
    group = "verification"
    description = "Fails if omen-core resolves any external runtime dependency."
    val runtimeArtifacts = configurations.runtimeClasspath.map { cfg ->
        cfg.incoming.resolutionResult.allComponents
            .map { it.id }
            .filterIsInstance<ModuleComponentIdentifier>()
            .map { it.displayName }
    }
    inputs.property("runtimeArtifacts", runtimeArtifacts)
    doLast {
        val found = runtimeArtifacts.get()
        check(found.isEmpty()) { "omen-core must have zero runtime dependencies, found: $found" }
    }
}

tasks.named("check") {
    dependsOn(verifyNoRuntimeDependencies)
}
