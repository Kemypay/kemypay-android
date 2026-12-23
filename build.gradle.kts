// Plugins are put on the build classpath here (not in a `plugins {}` block) so that the Android Gradle Plugin is only
// downloaded when an Android SDK is present: the JVM modules build and test without it.
buildscript {
    val kotlinVersion = "2.0.21"
    val androidGradlePluginVersion = "8.7.3"
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:$kotlinVersion")
        if (rootProject.findProject(":kemypay-android") != null) {
            classpath("com.android.tools.build:gradle:$androidGradlePluginVersion")
            classpath("org.jetbrains.kotlin:compose-compiler-gradle-plugin:$kotlinVersion")
        }
    }
}

allprojects {
    group = providers.gradleProperty("GROUP").get()
    version = providers.gradleProperty("VERSION_NAME").get()
}
