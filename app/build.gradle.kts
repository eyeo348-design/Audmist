plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.audmist.app"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.audmist.app"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.0.1"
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
}
