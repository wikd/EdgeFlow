plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val buildNum = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0

android {
    namespace = "com.edgeflow.gestures"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.edgeflow.gestures"
        minSdk = 24
        targetSdk = 35
        versionCode = 162 + buildNum
        versionName = if (buildNum > 0) "1.62.$buildNum" else "1.62"
    }

    signingConfigs {
        create("release") {
            storeFile = file("edgeflow.keystore")
            storePassword = "edgeflow123"
            keyAlias = "edgeflow"
            keyPassword = "edgeflow123"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    testImplementation("junit:junit:4.13.2")
}
