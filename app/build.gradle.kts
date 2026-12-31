plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

fun env(name: String) = providers.environmentVariable(name).orNull.orEmpty()

android {
    namespace = "at.sprout.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "at.sprout.app"
        minSdk = 33
        targetSdk = 36
        versionCode = env("VERSION_CODE").toIntOrNull() ?: 1
        versionName = env("VERSION_NAME").ifEmpty { "0.0.0" }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "REPO", "\"Mario2712/Sprout\"")
    }

    signingConfigs {
        // Bewusst im Repo: nur so lassen sich Debug-APKs immer übereinander installieren.
        getByName("debug") {
            storeFile = rootProject.file("signing/debug.p12")
            storePassword = "android"
            keyAlias = "debug"
            keyPassword = "android"
        }
        create("release") {
            env("RELEASE_KEYSTORE_FILE").takeIf { it.isNotEmpty() }?.let {
                storeFile = file(it)
                storePassword = env("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = "sprout"
                keyPassword = env("RELEASE_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "DROPBOX_APP_KEY", "\"${env("DROPBOX_APP_KEY_DEBUG")}\"")
        }
        release {
            // Entfernt ungenutzten Code und optimiert den Rest: kleinere APK, schnellerer Start.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Ohne Schlüssel bleibt die APK unsigniert, statt still mit dem Debug-Schlüssel signiert zu werden.
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
            buildConfigField("String", "DROPBOX_APP_KEY", "\"${env("DROPBOX_APP_KEY_RELEASE")}\"")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { warningsAsErrors = false; abortOnError = true }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    val bom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(bom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    // Übergibt baseline-prof.txt an Android, auch wenn die App nicht aus dem Play Store kommt.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    androidTestImplementation(bom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
