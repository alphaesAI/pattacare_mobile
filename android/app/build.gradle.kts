plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

/**
 * The backend address for release builds, given at build time:
 *   ./gradlew assembleRelease -Ppattacare.apiBaseUrl=https://...
 * It must use https. Debug builds use the backend on the developer's computer.
 */
val releaseApiBaseUrl: String =
    providers.gradleProperty("pattacare.apiBaseUrl").getOrElse("https://api.example.invalid/")
require(releaseApiBaseUrl.startsWith("https://") && releaseApiBaseUrl.endsWith("/")) {
    "pattacare.apiBaseUrl must start with https:// and end with /"
}

/**
 * The backend address for debug builds. The default is the emulator's way to reach the computer.
 * For a real phone on a USB cable, run `adb reverse tcp:8010 tcp:8010` and build with
 *   ./gradlew assembleDebug -Ppattacare.debugApiBaseUrl=http://localhost:8010/
 * Only these two computer addresses are allowed, the same as the debug network security config.
 */
val debugApiBaseUrl: String =
    providers.gradleProperty("pattacare.debugApiBaseUrl").getOrElse("http://10.0.2.2:8010/")
require(Regex("http://(10\\.0\\.2\\.2|localhost)(:\\d+)?/").matches(debugApiBaseUrl)) {
    "pattacare.debugApiBaseUrl must be http://10.0.2.2:<port>/ or http://localhost:<port>/"
}

/**
 * The hospital's phone number for "Call the hospital", for example -Ppattacare.hospitalPhone=+91...
 * Until it is given, the call buttons are hidden.
 */
val hospitalPhone: String = providers.gradleProperty("pattacare.hospitalPhone").getOrElse("")
require(hospitalPhone.all { it.isDigit() || it == '+' }) { "pattacare.hospitalPhone may hold only digits and +" }

android {
    namespace = "com.pattacare.patient"
    compileSdk {
        version =
            release(
                libs.versions.compileSdk
                    .get()
                    .toInt(),
            ) {
                minorApiLevel =
                    libs.versions.compileSdkMinor
                        .get()
                        .toInt()
            }
    }

    defaultConfig {
        applicationId = "com.pattacare.patient"
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "HOSPITAL_PHONE", "\"$hospitalPhone\"")
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("String", "API_BASE_URL", "\"$debugApiBaseUrl\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "API_BASE_URL", "\"$releaseApiBaseUrl\"")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        warningsAsErrors = true
        abortOnError = true
        checkDependencies = true
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable")
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(project(":core:data"))
    implementation(project(":feature:signin"))
    implementation(project(":feature:today"))
    implementation(project(":feature:medicines"))
    implementation(project(":feature:readings"))
    implementation(project(":feature:checkin"))
    implementation(project(":core:reminders"))
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material.icons.core)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
