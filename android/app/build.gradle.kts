plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// API-конфигурация: URL/pin приходят из gradle.properties / CI и попадают в BuildConfig,
// в Kotlin ничего не захардкожено (урок v1).
val apiBaseUrl: String = (project.findProperty("SVOTIL_API_BASE_URL") as? String)
    ?: "https://api.example.ru/api/v1/"
val apiHost: String = (project.findProperty("SVOTIL_API_HOST") as? String)
    ?: "api.example.ru"
val certPinSha256: String = (project.findProperty("SVOTIL_CERT_PIN_SHA256") as? String) ?: ""

android {
    namespace = "ru.svoytil.v2"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.svoytil.v2"
        minSdk = 29
        targetSdk = 35
        versionCode = 36
        versionName = "2.3.29"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }

        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "API_HOST", "\"$apiHost\"")
        buildConfigField("String", "CERT_PIN_SHA256", "\"$certPinSha256\"")
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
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
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    // compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // navigation
    implementation(libs.androidx.navigation.compose)

    // room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // datastore
    implementation(libs.androidx.datastore.preferences)

    // network
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    // serialization / coroutines
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    // workmanager
    implementation(libs.androidx.work.runtime.ktx)

    // hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)

    // speech (offline wake word, Vosk)
    implementation(libs.vosk.android)

    // security (EncryptedSharedPreferences для токена/секретов)
    implementation(libs.security.crypto)

    // biometrics (вход в «Секреты» по отпечатку пальца)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment.ktx)

    // images
    implementation(libs.coil.compose)

    // glance (виджет календаря/дел)
    implementation(libs.glance.appwidget)

    // test
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
