plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.freedomfighter.readersvideoeditor"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.freedomfighter.readersvideoeditor"
        minSdk = 29
        targetSdk = 36
        versionCode = 8
        versionName = "0.2.2"
    }

    flavorDimensions += "audience"
    productFlavors {
        // The private build is the one that fetches a video from YouTube or X: yt-dlp and the
        // Python it runs on come in as `priveImplementation`, so the public APK carries none of it.
        create("prive") {
            dimension = "audience"
            isDefault = true
            buildConfigField("boolean", "REMOTE", "true")
            // Same package and key as the public app, so it installs over it and keeps the
            // projects; the version code is lifted well above the public one so that F-Droid,
            // which only ever offers something newer, never quietly puts the public build back.
            versionCode = 1000 + (android.defaultConfig.versionCode ?: 1)
            versionNameSuffix = "-prive"
        }
        create("publique") {
            dimension = "audience"
            buildConfigField("boolean", "REMOTE", "false")
        }
    }

    defaultConfig {
        // whisper.cpp in :speech is built for these two: the phone and the emulator.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    buildTypes { release { isMinifyEnabled = false } }
    // :speech builds llama.cpp too, for the apps that summarise; this one never does.
    packaging { jniLibs { excludes += listOf("**/libllama*.so") } }
    // Named here as well as in :speech: this is where the native libraries get stripped on packaging.
    ndkVersion = "27.1.12297006"
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true }
}

val media3 = "1.11.1"

dependencies {
    implementation(project(":speech"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-transformer:$media3")
    implementation("androidx.media3:media3-effect:$media3")
    implementation("androidx.media3:media3-common:$media3")
    debugImplementation("androidx.compose.ui:ui-tooling")
    // yt-dlp and its Python, in the private build only: the public APK carries none of it.
    // GPLv3, which is why that build is never distributed — see README.
    "priveImplementation"("io.github.junkfood02.youtubedl-android:library:0.18.1")
    testImplementation("junit:junit:4.13.2")
    // The real org.json, in place of the empty stub the unit-test android.jar carries.
    testImplementation("org.json:json:20231013")
}
