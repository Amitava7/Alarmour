plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing comes from environment variables (set by CI from repository
// secrets). Without them the release build falls back to the debug key so a
// local `assembleRelease` still produces an installable APK.
val releaseKeystore = System.getenv("ALARMOUR_KEYSTORE_PATH")

android {
    namespace = "com.alarmour"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.alarmour"
        // Galaxy S24 Ultra shipped with Android 14 (API 34); nothing older is supported.
        minSdk = 34
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // English only, xxhdpi-class screen: drop every other resource configuration.
    androidResources {
        localeFilters += listOf("en")
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("ALARMOUR_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ALARMOUR_KEY_ALIAS")
                keyPassword = System.getenv("ALARMOUR_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (releaseKeystore != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += listOf("kotlin/**", "META-INF/*.version", "META-INF/**/*.kotlin_module", "DebugProbesKt.bin")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = true
        // The app is sideloaded for a single device; Play-only checks don't apply.
        disable += listOf("ExpiredTargetSdkVersion", "OldTargetApi", "GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable")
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
    // No runtime libraries beyond the Kotlin stdlib: framework APIs only, to keep the APK tiny.
    testImplementation("junit:junit:4.13.2")
    // android.jar's org.json is a stub on the JVM; use the real implementation in unit tests.
    testImplementation("org.json:json:20250517")

    // End-to-end tests on an emulator (CI). Test APK only; nothing here ships in the app.
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
