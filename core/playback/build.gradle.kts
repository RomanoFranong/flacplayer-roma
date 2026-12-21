plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.flacplayer.core.playback"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig { minSdk = 29 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:library"))
    api(project(":core:signalpath"))
    implementation(libs.media3.exoplayer)
    api(libs.media3.session)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.guava)
    testImplementation(libs.junit)
}
