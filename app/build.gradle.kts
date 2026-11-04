plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.leitorpdf.mobile"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.leitorpdf.mobile"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "2.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    // Pastas escolhidas pelo usuário (Storage Access Framework)
    implementation("androidx.documentfile:documentfile:1.0.1")
    // Extração de texto (para voz e Modo texto). O PdfRenderer do Android só desenha as páginas.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
}
