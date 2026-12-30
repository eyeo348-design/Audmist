import java.time.Duration

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.audmist.audio"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core"))
    testImplementation(libs.junit)
}

// A test that hangs must fail by name, not hold the build for hours
tasks.withType<Test>().configureEach {
    timeout.set(Duration.ofMinutes(3))
    testLogging { events("started", "failed") }
}
