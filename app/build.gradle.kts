plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Set only by the Release workflow (GitHub Actions); see release.yml.
val releaseKeystore: String? = System.getenv("WRISTSTORE_KEYSTORE")

android {
    namespace = "io.github.insanesupersand9.wriststore"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.insanesupersand9.wriststore"
        minSdk = 30          // Wear OS 3+
        targetSdk = 34       // Wear OS 5 = Android 14
        versionCode = 7
        versionName = "0.5"

        // Self-update from GitHub Releases only in our own signed builds. F-Droid builds
        // (signed with F-Droid's key) and debug builds leave it off.
        buildConfigField("boolean", "SELF_UPDATE", (releaseKeystore != null).toString())
    }

    signingConfigs {
        // Only the Release workflow (GitHub Actions) sets these. Locally and on F-Droid
        // they are missing, so release builds stay unsigned (F-Droid signs with its own key).
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("WRISTSTORE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WRISTSTORE_KEY_ALIAS")
                keyPassword = System.getenv("WRISTSTORE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8: removes unused code and resources, so the APK is a fraction of the size.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            // Separate app next to the release one ("Wrist Store (debug)", see src/debug/res),
            // so Android Studio's Run never clashes with the signed release build.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")

    implementation("androidx.wear.compose:compose-material:1.4.0")
    implementation("androidx.wear.compose:compose-foundation:1.4.0")
    implementation("androidx.wear.compose:compose-navigation:1.4.0")

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
