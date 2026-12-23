// The Acme Shop example app (Jetpack Compose). Needs the Android SDK: open the repository in Android Studio.
//
// Put your TEST publishable key and your merchant server in ~/.gradle/gradle.properties (never in Git):
//   KEMYPAY_PUBLISHABLE_KEY=pk_test_…
//   ACME_SERVER_URL=http://10.0.2.2:3000     (the emulator's address of your machine)
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.example.acmeshop"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.acmeshop"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        buildConfigField(
            "String",
            "KEMYPAY_PUBLISHABLE_KEY",
            "\"${providers.gradleProperty("KEMYPAY_PUBLISHABLE_KEY").getOrElse("pk_test_fake_replace_me")}\"",
        )
        buildConfigField(
            "String",
            "ACME_SERVER_URL",
            "\"${providers.gradleProperty("ACME_SERVER_URL").getOrElse("http://10.0.2.2:3000")}\"",
        )
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":kemypay-android"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.zxing.core) // draws the QR code of the crypto address
}
