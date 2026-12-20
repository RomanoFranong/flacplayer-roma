// Throwaway app for milestone 0 (see milestone0/README.md). Not part of the player.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "dev.flacplayer.probe"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "dev.flacplayer.probe"
        minSdk = 34
        targetSdk = 37
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
