plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ar.smartdownloader"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ar.smartdownloader"
        minSdk = 29
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"

        // Sirf arm64 (zyada tar naye phones) taake APK ka size chhota rahe
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // yt-dlp ko chalane ke liye native libraries extract honi chahiyein
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")

    implementation("io.github.junkfood02.youtubedl-android:library:0.17.4")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.17.4")
}
