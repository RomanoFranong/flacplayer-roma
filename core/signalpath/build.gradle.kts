plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.flacplayer.core.signalpath"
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
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
}
