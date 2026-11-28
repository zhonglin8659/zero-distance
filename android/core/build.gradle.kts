plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val apiBaseUrl = (project.findProperty("ZD_API_BASE_URL") as String?)
    ?: "http://10.0.2.2:8010/"

android {
    namespace = "com.zerodistance.core"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    api("androidx.core:core-ktx:1.15.0")
    api("androidx.appcompat:appcompat:1.7.0")
    api("com.google.android.material:material:1.12.0")
    api("androidx.constraintlayout:constraintlayout:2.2.1")
    api("androidx.recyclerview:recyclerview:1.4.0")
    api("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    api("androidx.activity:activity-ktx:1.10.1")
    api("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    api("com.squareup.retrofit2:retrofit:2.11.0")
    api("com.squareup.retrofit2:converter-gson:2.11.0")
    api("com.squareup.okhttp3:okhttp:4.12.0")
    api("com.squareup.okhttp3:logging-interceptor:4.12.0")

    api("io.coil-kt:coil:2.7.0")
    api("androidx.security:security-crypto:1.1.0-alpha06")
}