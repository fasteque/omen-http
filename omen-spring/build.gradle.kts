plugins {
    id("omen.java-library")
}

description = "Omen for Spring: RestTemplate/RestClient interceptor and WebClient filter that run every response through Omen's rules."

dependencies {
    api(project(":omen-core"))
    // Optional: users bring their own Spring (and, for WebClient, Reactor).
    compileOnly(libs.spring.web)
    compileOnly(libs.spring.webflux)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.spring.web)
    testImplementation(libs.spring.webflux)
    testImplementation(libs.spring.test)
    testImplementation(libs.hamcrest) // MockRestServiceServer matchers; optional in spring-test
    testImplementation(libs.mockwebserver3)
    testImplementation(libs.mockwebserver3.junit5)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// Spring and Reactor ship only automatic modules, required as optional (static) modules on purpose:
// - requires-automatic: requiring an automatic module is intended.
// - exports: the adapters' signatures use Spring types without `requires transitive`, because consumers
//   that use an adapter require the Spring modules themselves.
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-Xlint:-requires-automatic", "-Xlint:-exports"))
}
