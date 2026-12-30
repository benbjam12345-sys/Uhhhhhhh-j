plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val adminApiRoot = providers.gradleProperty("adminApiRoot").orElse("").get().replace("\"", "").replace("\n", "")
android {
    buildFeatures { buildConfig = true }
    namespace = "com.gorilla.playfabadmin"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gorilla.playfabadmin"
        minSdk = 26
        // Quest headsets commonly use Android API 32; keep the app compatible.
        targetSdk = 32
        versionCode = 3
        versionName = "1.1.0"
        buildConfigField("String", "ADMIN_API_ROOT", "\"$adminApiRoot\"")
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
