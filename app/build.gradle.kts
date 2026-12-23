plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.schiefer.files"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.schiefer.files"
        minSdk = 30
        targetSdk = 35
        versionCode = (System.getenv("FILES_VERSION_CODE") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("FILES_VERSION_CODE") ?: "0")
        // Ausweis der App bei der offiziellen HiDrive-Schnittstelle (GitHub-Secrets im Bau).
        val hdId = System.getenv("HIDRIVE_CLIENT_ID")?.takeIf { it.isNotBlank() } ?: "cb864a3bde5df5710bc829618cb7d339"
        val hdSecret = System.getenv("HIDRIVE_CLIENT_SECRET") ?: ""
        buildConfigField("String", "HIDRIVE_CLIENT_ID", "\"${hdId.trim()}\"")
        buildConfigField("String", "HIDRIVE_CLIENT_SECRET", "\"${hdSecret.trim()}\"")
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("FILES_KEYSTORE")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("FILES_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("FILES_KEY_ALIAS") ?: "files"
                keyPassword = System.getenv("FILES_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val ks = System.getenv("FILES_KEYSTORE")
            signingConfig = if (ks != null && file(ks).exists()) signingConfigs.getByName("release")
                            else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.security:security-crypto:1.0.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.print:print:1.0.0")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
}
