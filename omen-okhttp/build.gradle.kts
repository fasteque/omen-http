plugins {
    id("omen.java-library")
}

description = "Omen for OkHttp: an Interceptor that runs every response through Omen's rules."

dependencies {
    api(project(":omen-core"))
    api(libs.okhttp)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.mockwebserver3)
    testImplementation(libs.mockwebserver3.junit5)
    testRuntimeOnly(libs.junit.platform.launcher)
}
