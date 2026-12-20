plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.flacplayer.core.torrent"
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
    implementation(libs.libtorrent)
    // Native code: phones, and the emulator.
    runtimeOnly(libs.libtorrent.arm64)
    runtimeOnly(libs.libtorrent.x86)
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
}
