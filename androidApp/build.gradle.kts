import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Upload key for Play. It lives outside the repo; without it, release builds are unsigned.
val signingFile = file(
    (findProperty("krida.signing") as String?)
        ?: "${System.getProperty("user.home")}/.android-keystores/krida-upload.properties"
)
val signingProps = Properties().apply { if (signingFile.exists()) signingFile.inputStream().use(::load) }

android {
    namespace = "com.ardeman.krida"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ardeman.krida"
        minSdk = 26
        targetSdk = 36
        versionCode = 24
        versionName = "1.0.21"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (signingFile.exists()) {
            create("upload") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Sideload installs sit beside the Play app instead of replacing it.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            signingConfigs.findByName("upload")?.let { signingConfig = it }
            // Small install size: strip unused code and resources.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // Ship as an App Bundle: Play delivers only the device's ABI and density.
    // Keep both languages in the base APK. Language splits leave Indonesian off English
    // devices until Play downloads it; the in-app picker then falls back to English.
    bundle {
        abi { enableSplit = true }
        density { enableSplit = true }
        language { enableSplit = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)

    // 3D voxel rendering. Meshes are generated in code as glTF and drawn with gltfio's
    // built-in materials, so no material compiler (matc) and no filament-utils are needed.
    implementation(libs.filament.android)
    implementation(libs.filament.gltfio)

    // Ads (AdMob + UMP consent) and the "Hapus iklan" purchase that turns them off.
    implementation(libs.play.services.ads)
    implementation(libs.ump)
    implementation(libs.billing)
    // Play In-App Updates for "Check for update" on the menu (Play installs only).
    implementation(libs.app.update)
    // play-services-ads pulls in an old Fragment that breaks registerForActivityResult.
    implementation(libs.fragment)
    // QR join: Play services shows the scanner, so no camera permission and no ML model in the APK.
    implementation(libs.code.scanner)
    // WebSocket client for online rooms through the relay (docs/online.md).
    implementation(libs.okhttp)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.uiautomator)
}
