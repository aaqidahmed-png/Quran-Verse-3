plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.quranverses"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.quranverses"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    // One fixed key for the personal build, so a new APK installs over the old one
    // (keeping settings and verse position). Not for publishing on Google Play.
    signingConfigs {
        create("personal") {
            storeFile = file("personal.jks")
            storePassword = "quranverses"
            keyAlias = "personal"
            keyPassword = "quranverses"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("personal")
        }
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
}
