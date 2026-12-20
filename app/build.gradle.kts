plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.flacplayer.app"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        // Placeholder id until the app has a name (see CLAUDE.md).
        applicationId = "dev.flacplayer.app"
        minSdk = 29
        targetSdk = 37
        versionCode = 19
        versionName = "0.15.0"
    }
    buildTypes {
        release {
            // Signed with the debug key so it installs over development builds. Replace before publishing.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":ui:wheel"))
    implementation(project(":ui:screen"))
    implementation(project(":core:library"))
    implementation(project(":core:playback"))
    implementation(project(":core:signalpath"))
    implementation(project(":core:torrent"))
    implementation(project(":core:spotify"))
    implementation(project(":core:transfer"))
    implementation(libs.androidx.window)
    implementation(libs.coil.compose)
    implementation(libs.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
}
