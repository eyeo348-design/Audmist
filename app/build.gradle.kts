import java.time.Duration

plugins {
    alias(libs.plugins.android.application)
}

// Commit hash and subject line, recorded inside the APK
fun git(vararg args: String): String =
    providers.exec { commandLine("git", *args) }.standardOutput.asText.get().trim()

fun javaString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val commitHash = git("rev-parse", "--short", "HEAD")
val commitName = git("log", "-1", "--format=%s")
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "com.audmist.app"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.audmist.app"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = buildNumber
        versionName = "0.0.1"
        buildConfigField("String", "COMMIT_HASH", javaString(commitHash))
        buildConfigField("String", "COMMIT_NAME", javaString(commitName))
    }

    // Fixed debug key from CI secrets, so new APKs install over old ones
    val debugKeystore = System.getenv("DEBUG_KEYSTORE_PATH")
    if (debugKeystore != null) {
        signingConfigs {
            getByName("debug") {
                storeFile = file(debugKeystore)
                storePassword = System.getenv("DEBUG_KEYSTORE_PASSWORD")
                keyAlias = "audmist"
                keyPassword = System.getenv("DEBUG_KEYSTORE_PASSWORD")
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // The screens are laid out on the computer, by the tests
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.testLogging.showStandardStreams = true
            it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            // A test that hangs fails with its name instead of holding the build
            it.timeout.set(Duration.ofMinutes(8))
        }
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
    implementation(project(":audio"))
    implementation(project(":ui"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
