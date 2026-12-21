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
        versionCode = 21
        versionName = "0.17.0"
    }
    // Release signing comes from environment variables (CI) or Gradle properties (~/.gradle/gradle.properties):
    // RELEASE_KEYSTORE_FILE, RELEASE_KEYSTORE_PASSWORD, RELEASE_KEY_ALIAS, RELEASE_KEY_PASSWORD.
    fun secret(name: String): String? = System.getenv(name) ?: providers.gradleProperty(name).orNull
    val releaseKeystore = secret("RELEASE_KEYSTORE_FILE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = secret("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = secret("RELEASE_KEY_ALIAS")
                keyPassword = secret("RELEASE_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            // Shrinks and optimises the code: less to load and less to interpret.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without a release key (local builds) fall back to the debug key; CI refuses to publish such an APK.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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
