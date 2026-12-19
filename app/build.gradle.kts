plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.voicerecorder"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.yelin19.burmesevoicerecorder"
        minSdk = 29
        targetSdk = 35
        versionCode = 3
        versionName = "1.2"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.9.0")
    // LGPL variant; use Android's hardware H.264 encoder rather than GPL-only x264.
    implementation("dev.ffmpegkit-maintained:ffmpeg-kit-full:7.1.6")
}
