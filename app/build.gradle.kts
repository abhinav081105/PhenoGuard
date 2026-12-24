plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

// Applied only when the Firebase config is present, so the project still
// builds before you download google-services.json from the console.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.phenoguard.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.phenoguard.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        manifestPlaceholders["appLabel"] = "PhenoGuard"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    // Two independently installable APKs so both dashboards can be exercised on
    // ONE device. Each flavour owns its package, label, preset role and a shared
    // demo family key, so the child uplink and parent listener find each other.
    flavorDimensions += "edition"
    productFlavors {
        create("standard") {
            dimension = "edition"
            applicationId = "com.phenoguard.app"
            manifestPlaceholders["appLabel"] = "PhenoGuard"
            buildConfigField("String", "PRESET_ROLE", "\"NONE\"")
            buildConfigField("String", "DEMO_FAMILY_KEY", "\"\"")
        }
        create("parent") {
            dimension = "edition"
            applicationId = "com.phenoguard.parent"
            manifestPlaceholders["appLabel"] = "PhenoGuard Parent"
            buildConfigField("String", "PRESET_ROLE", "\"PARENT\"")
            buildConfigField("String", "DEMO_FAMILY_KEY", "\"\"")
        }
        create("child") {
            dimension = "edition"
            applicationId = "com.phenoguard.child"
            manifestPlaceholders["appLabel"] = "PhenoGuard Child"
            buildConfigField("String", "PRESET_ROLE", "\"CHILD\"")
            buildConfigField("String", "DEMO_FAMILY_KEY", "\"\"")
        }
    }

    buildTypes {
        debug {
            // Demo family key is for local two-device testing only. Never ship it in release.
            buildConfigField("String", "DEMO_FAMILY_KEY", "\"FiAgYgIcAnhmfqMwanKs6Q==\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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

    composeOptions {
        // Aligned with Kotlin 1.9.23 to resolve KSP/AGP resolution locks
        kotlinCompilerExtensionVersion = "1.5.11"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    // Modern DSL replacing deprecated aaptOptions
    androidResources {
        noCompress += "tflite"
    }
}

dependencies {
    // Jetpack Compose BOM (February 2024 Stable Release)
    val composeBom = platform("androidx.compose:compose-bom:2024.02.02")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    // AndroidX Core & Lifecycle
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.activity:activity-compose:1.8.2")

    // Jetpack Compose & Material 3
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Room Database (Offline SQLite)
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // WorkManager for Battery & Doze Friendly Background Task
    implementation("androidx.work:work-runtime-ktx:2.9.0")

    // TensorFlow Lite On-Device Inference
    implementation("org.tensorflow:tensorflow-lite:2.14.0")
    implementation("org.tensorflow:tensorflow-lite-support:0.4.4")

    // On-device posture signals (camera frame sampled in RAM only, never saved)
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // Firebase (online remote control)
    // BoM 34+ requires Kotlin 2.x; this project is Kotlin 1.9.23.
    implementation(platform("com.google.firebase:firebase-bom:33.1.2"))
    implementation("com.google.firebase:firebase-auth-ktx")
    implementation("com.google.firebase:firebase-database-ktx")

    // Debugging & Testing
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
}
