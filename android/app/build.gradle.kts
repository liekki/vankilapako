import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// The signing key stays outside the repository. Without it, release builds are left unsigned.
val signingFile = File(System.getProperty("user.home"), ".android/vankilapako-signing.properties")
val signing = Properties().apply { if (signingFile.exists()) signingFile.inputStream().use(::load) }

// Set by the alpha workflow (-PalphaNumber=N). Each alpha needs a higher number to install over the last.
val alphaNumber = providers.gradleProperty("alphaNumber").orNull?.toInt()
// Set for the Google Play bundle, whose players shouldn't see an alpha version. It keeps the alpha's number.
val forPlay = providers.gradleProperty("forPlay").isPresent

android {
    namespace = "net.muhku.vankilapako"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "net.muhku.vankilapako"
        minSdk = 26
        targetSdk = 37
        versionCode = alphaNumber ?: 1
        versionName = "1.0.0" + (alphaNumber?.takeUnless { forPlay }?.let { "-alpha.$it" } ?: "")
        // From google-services.json. They only identify the app, and every installed copy holds them.
        // With an empty app ID, notifications are hidden.
        buildConfigField("String", "FIREBASE_APP_ID", "\"1:233915900260:android:d12605d39f7753c4e8da71\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"AIzaSyAjVBKZ95GEcYRT0YqHz5UNWY4I60ytZWM\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"vankilapako\"")
        buildConfigField("String", "FIREBASE_SENDER_ID", "\"233915900260\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    signingConfigs {
        if (signingFile.exists()) {
            create("release") {
                storeFile = file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("password")
                keyAlias = "vankilapako"
                keyPassword = signing.getProperty("password")
            }
        }
    }
    buildTypes {
        // 10.0.2.2 is the computer, seen from the emulator.
        debug {
            buildConfigField("String", "BASE_URL", "\"http://10.0.2.2:5055\"")
            // Hidden with -PhideReset for the store's screenshots.
            buildConfigField("boolean", "SHOW_RESET", "${!providers.gradleProperty("hideReset").isPresent}")
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            buildConfigField("String", "BASE_URL", "\"https://vankilapako.muhku.net\"")
            buildConfigField("boolean", "SHOW_RESET", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets {
        getByName("main").assets.directories += listOf("../../shared/assets", "../../shared/fonts")
        getByName("test").resources.directories += listOf("../../shared/api-examples", "../../shared/assets")
    }
    androidResources { noCompress += "filamat" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.13.1")
    // Keep in step with the compiled materials: see README.md.
    implementation("com.google.android.filament:filament-android:1.82.0")
    implementation("com.google.firebase:firebase-messaging:26.0.3")
    // Firebase brings a version too old for asking permissions, which fails the release build.
    constraints { implementation("androidx.fragment:fragment:1.9.2") }
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
