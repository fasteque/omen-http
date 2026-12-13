plugins {
    id("omen.java-library")
}

description = "Omen for Micrometer: counts every rule match as the omen.matches counter, tagged with rule, level and host."

dependencies {
    api(project(":omen-core"))
    // Optional: applications supply their own Micrometer.
    compileOnly(libs.micrometer.core)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.micrometer.core)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// micrometer-core has no module-info (automatic module "micrometer.core"), and OmenMetrics takes a MeterRegistry in
// its public API while the module only "requires static" it: consumers that use this module require micrometer.core
// themselves. Same exceptions as omen-spring.
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-Xlint:-requires-automatic", "-Xlint:-exports"))
}

// omen-micrometer must publish omen-core only: Micrometer comes from the application.
val verifyRuntimeDependencies = tasks.register("verifyRuntimeDependencies") {
    group = "verification"
    description = "Fails if omen-micrometer resolves any runtime dependency other than omen-core."
    val allowed = setOf(":omen-core")
    val runtimeComponents = configurations.runtimeClasspath.map { cfg ->
        cfg.incoming.resolutionResult.allComponents
            .map { it.id }
            .filter { it !is ProjectComponentIdentifier || it.projectPath != project.path }
            .map { if (it is ProjectComponentIdentifier) it.projectPath else it.displayName }
    }
    inputs.property("runtimeComponents", runtimeComponents)
    doLast {
        val unexpected = runtimeComponents.get().filterNot { it in allowed }
        check(unexpected.isEmpty()) { "omen-micrometer may only depend on omen-core, found: $unexpected" }
    }
}

tasks.named("check") {
    dependsOn(verifyRuntimeDependencies)
}
