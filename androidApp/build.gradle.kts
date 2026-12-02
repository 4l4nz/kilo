import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "app.kilo.android"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "app.kilo"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 6
        versionName = "0.2.0"
        // The beta-only feedback button (KiloApp(feedback = …)); off in release builds.
        buildConfigField("boolean", "FEEDBACK", "false")
    }
    buildTypes {
        debug {
            buildConfigField("boolean", "FEEDBACK", "true")
        }
        // Release and beta APKs come out of Gradle unsigned: scripts/beta.sh signs them with
        // the release key and the rotation lineage from the old debug key, which AGP can't apply
        // (docs/release-signing.md).
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Phones are ARM; the x86 SQLite libraries only serve emulators, which use debug builds.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
        // What the GitHub prereleases ship: a release build with the feedback button.
        create("beta") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            versionNameSuffix = "-beta.5"
            buildConfigField("boolean", "FEEDBACK", "true")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.koin.android)
}
