plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

// Base URL of the LiveBags for Doppler API (Vercel functions in the repo's doppler folder). It reads
// Doppler pools on Base, builds unsigned trades and relays what the phone signed; it never holds a key.
// Override with -Plivebags.proxyUrl=https://... (CI points it at the branch's preview).
val proxyUrl: String = (findProperty("livebags.proxyUrl") as String?) ?: "https://livebags-doppler.vercel.app"
// Commit this APK was built from; CI sets it so the app can tell when a newer dev build exists.
val gitSha: String = (findProperty("livebags.gitSha") as String?) ?: "dev"

android {
    namespace = "com.castlemints.livebags"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.castlemints.livebags.doppler"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "PROXY_URL", "\"$proxyUrl\"")
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // A fixed, public debug key so every dev build installs over the previous one.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.bouncycastle)
    testImplementation(libs.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
