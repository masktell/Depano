import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}

android {
    namespace = "depano.application"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "depano.application"
        minSdk = 29
        targetSdk = 37
        versionCode = 11
        versionName = "0.2.9"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    buildFeatures {
        compose = true
    }

    // La clé des versions publiées reste sur le PC qui les prépare. Sans elle, la clé d'essai sert à construire.
    val signature = File(System.getenv("LOCALAPPDATA") ?: rootDir.path, "Depano/signature.properties").takeIf { it.exists() }
        ?.let { fichier -> Properties().apply { fichier.reader().use(::load) } }
    if (signature != null) {
        signingConfigs.create("publication") {
            storeFile = File(signature.getProperty("fichier"))
            storePassword = signature.getProperty("motDePasse")
            keyAlias = "depano"
            keyPassword = signature.getProperty("motDePasse")
        }
    }

    buildTypes {
        // Sans les contrôles de mise au point, l'affichage est nettement plus fluide.
        release { signingConfig = signingConfigs.getByName(if (signature != null) "publication" else "debug") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging.resources.excludes += listOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF")
}

dependencies {
    implementation(project(":verification"))
    implementation(project(":commun"))
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.github.webrtc-sdk:android:150.7871.10")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
