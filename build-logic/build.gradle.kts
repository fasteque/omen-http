plugins {
    `kotlin-dsl`
}

dependencies {
    // Publishing to Maven Central through the Sonatype Central Portal (OSSRH is shut down).
    implementation("com.vanniktech.maven.publish:com.vanniktech.maven.publish.gradle.plugin:0.37.0")
}
