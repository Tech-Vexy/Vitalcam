import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val localProperties = Properties().apply {
    val propertiesFile = rootProject.file("local.properties")
    if (propertiesFile.exists()) {
        propertiesFile.inputStream().use(::load)
    }
}
val smartSpectraApiKey = localProperties.getProperty("SMARTSPECTRA_API_KEY", "")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
val nimApiKey = localProperties.getProperty("NIM_API_KEY", "")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
val nimModel = localProperties.getProperty("NIM_MODEL", "meta/llama-3.1-8b-instruct")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

android {
    namespace = "com.vitalcam.app"
    compileSdk = 36
    compileSdkExtension = 1

    defaultConfig {
        applicationId = "com.vitalcam.app"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        buildConfigField("String", "SMARTSPECTRA_API_KEY", "\"$smartSpectraApiKey\"")
        buildConfigField("String", "NIM_API_KEY", "\"$nimApiKey\"")
        buildConfigField("String", "NIM_MODEL", "\"$nimModel\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // SmartSpectra ships a ~45 MB x86_64 native lib that physical devices
        // never load; shipping only arm64-v8a keeps the APK installable on
        // essentially all phones while roughly halving its size.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        create("release") {
            storeFile = System.getenv("VITALCAM_KEYSTORE_PATH")?.let { file(it) }
            storePassword = System.getenv("VITALCAM_STORE_PASSWORD")
            keyAlias = System.getenv("VITALCAM_KEY_ALIAS")
            keyPassword = System.getenv("VITALCAM_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            // Unsigned when the keystore env vars are absent (e.g. plain local builds).
            signingConfig = if (System.getenv("VITALCAM_KEYSTORE_PATH") != null) {
                signingConfigs.getByName("release")
            } else {
                null
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.guava)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.smartspectra)
    implementation(libs.koog.openai.client)
    implementation(libs.koog.http.client.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}