// KemyPay Android SDK.
//
//   kemypay-core      pure Kotlin/JVM: the whole client (keys, HTTP, models, errors, polling, hosted page check).
//                     Built and tested on any JVM, no Android SDK needed.
//   kemypay-android   thin Android layer: Custom Tabs launcher and app-language default. Needs the Android SDK.
//   examples/server   the Acme Shop merchant server (creates sessions with the secret key, verifies webhooks).
//   examples/android-app  the Acme Shop Jetpack Compose app. Needs the Android SDK.
//
// The Android modules are only included when an Android SDK is found (ANDROID_HOME, ANDROID_SDK_ROOT or sdk.dir in
// local.properties), so `./gradlew test` also works on a plain JVM (CI, Docker).

rootProject.name = "kemypay-android"

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

include(":kemypay-core")
include(":examples:server")

val localSdkDir: String? = file("local.properties").takeIf { it.isFile }?.let { file ->
    java.util.Properties().apply { file.inputStream().use { load(it) } }.getProperty("sdk.dir")
}
val androidSdk = listOfNotNull(System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"), localSdkDir)
    .firstOrNull { File(it).isDirectory }

if (androidSdk != null) {
    include(":kemypay-android")
    include(":examples:android-app")
} else {
    logger.lifecycle("No Android SDK found: building the JVM modules only (kemypay-core, examples/server).")
}
