// kemypay-android: the thin Android layer on top of kemypay-core (Custom Tabs launcher, app language).
// Needs the Android SDK: this module is only part of the build when one is found (see settings.gradle.kts).
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    `maven-publish`
}

android {
    namespace = "com.kemypay.android"
    compileSdk = 35

    defaultConfig {
        // java.time is used by the models: API 26+, or any minSdk with core library desugaring in your app.
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar() // required by Maven Central
        }
    }
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

dependencies {
    api(project(":kemypay-core"))
    api(libs.androidx.browser) // CustomTabsIntent.Builder is part of KemyPayCustomTabs.launcher()
    implementation(libs.kotlinx.coroutines.android)
}

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                artifactId = "kemypay-android"
                pom {
                    name.set("KemyPay Android SDK")
                    description.set(
                        "Official KemyPay SDK for Android: accept crypto (worldwide) and mobile money in your app " +
                            "with a publishable key and a payment session created by your server.",
                    )
                    url.set("https://kemypay.com")
                    licenses {
                        license {
                            name.set("MIT")
                            url.set("https://github.com/Kemypay/kemypay-android/blob/main/LICENSE")
                        }
                    }
                    developers {
                        developer {
                            name.set("KemyPay Team")
                            email.set("hi@kemypay.com")
                            organization.set("Kemite Group, LLC")
                            organizationUrl.set("https://kemypay.com")
                        }
                    }
                    scm {
                        url.set("https://github.com/Kemypay/kemypay-android")
                        connection.set("scm:git:https://github.com/Kemypay/kemypay-android.git")
                        developerConnection.set("scm:git:ssh://git@github.com/Kemypay/kemypay-android.git")
                    }
                }
            }
        }
    }
}
