import java.time.Duration

// Pure Kotlin: no Android dependencies allowed here
plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

// A test that hangs must fail by name, not hold the build for hours
tasks.withType<Test>().configureEach {
    timeout.set(Duration.ofMinutes(3))
    testLogging { events("started", "failed") }
}
