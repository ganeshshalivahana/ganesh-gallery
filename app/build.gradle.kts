plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.ganesh.gallery"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.ganesh.gallery"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // Ship a non-debuggable release APK (signed with the personal debug
            // cert for sideload installs) instead of the debuggable debug build:
            // debuggable apps allow run-as extraction of all private data.
            signingConfig = signingConfigs.getByName("debug")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
                proguardFiles(
                    getDefaultProguardFile("proguard-android-optimize.txt"),
                    "proguard-rules.pro"
                )
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.profileinstaller)
    // ML Kit on-device (via Google Play services): OCR + image labeling for Ask Photos
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.2")
    implementation("com.google.android.gms:play-services-mlkit-image-labeling:16.0.8")
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    implementation("com.google.mlkit:object-detection:17.0.2")
    // ML Kit face detection (eyes-open/smile/bounding boxes): People quality + Best Shots + face blur
    implementation("com.google.android.gms:play-services-mlkit-face-detection:17.1.0")
    // ML Kit document scanner (Play Services UI): edge-crop/enhance document capture
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1")
    // Nearby Connections: real phone-to-phone album/photo sharing without a server
    implementation("com.google.android.gms:play-services-nearby:19.0.0")
    // ML Kit on-device translation (Translate Photo Text) + source-language ID
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.4")
    // Real backdrop blur for Liquid Glass bars/sheets
    implementation("dev.chrisbanes.haze:haze-android:1.5.3")
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
