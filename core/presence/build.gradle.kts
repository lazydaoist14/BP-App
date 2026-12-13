// Android's companion-device presence callback. Compiled against Android 16 (API 36) so it can
// handle onDevicePresenceEvent, while the app itself stays on SDK 35 (its snapshot tests can't
// render with the API 36 platform yet). Depends on nothing in the app.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "dev.bpsync.presence"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(libs.androidx.annotation)
}
