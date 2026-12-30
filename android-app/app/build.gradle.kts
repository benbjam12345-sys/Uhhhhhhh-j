plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.gorilla.playfabadmin"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gorilla.playfabadmin"
        minSdk = 26
        // Quest headsets commonly use Android API 32; keep the app compatible.
        targetSdk = 32
        versionCode = 2
        versionName = "1.0.1"
    }

    signingConfigs {
        getByName("debug") {
            // Include both legacy JAR signing and APK Signature Scheme v2.
            // This improves compatibility with Android-based headset installers.
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
