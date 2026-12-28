plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.storylistener"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.storylistener"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.4"
        // Phones only: leaves out the translator's large x86 emulator libraries.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    // A personal signing key, kept out of the repository. With the same key, a rebuilt APK installs
    // over the old one and keeps your progress. Without it, Gradle's default debug key is used.
    val key = rootProject.file("debug.keystore")
    if (key.exists()) signingConfigs { getByName("debug") { storeFile = key } }
    buildFeatures { compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.anthropic:anthropic-java:3.24.0")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
