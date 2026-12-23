// kemypay-core: the whole KemyPay client in pure Kotlin/JVM (no Android API), used by kemypay-android.
// Runtime dependencies: kotlinx-coroutines-core and kotlinx-serialization-json (JSON tree only, no compiler plugin).
plugins {
    id("org.jetbrains.kotlin.jvm")
    `java-library`
    `maven-publish`
}

kotlin {
    explicitApi()
    jvmToolchain(17)
    compilerOptions {
        // Java 11 bytecode: accepted by every Android Gradle Plugin 8 build, and by any JVM 11+.
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        freeCompilerArgs.add("-Xjdk-release=11")
    }
}

java {
    targetCompatibility = JavaVersion.VERSION_11
    sourceCompatibility = JavaVersion.VERSION_11
    withSourcesJar()
    withJavadocJar() // required by Maven Central (Dokka can fill it later)
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    // The repository checks (forbidden words, version) read the files of the repository.
    systemProperty("kemypay.repoRoot", rootDir.absolutePath)
    systemProperty("kemypay.version", project.version.toString())
    // The repository checks read README, examples… which are not inputs of this task: always run.
    outputs.upToDateWhen { false }
}

publishing {
    publications {
        create<MavenPublication>("release") {
            from(components["java"])
            artifactId = "kemypay-android-core"
            pom {
                name.set("KemyPay Android SDK (core)")
                description.set(
                    "Official KemyPay client SDK core for Kotlin: accept crypto (worldwide) and mobile money in your " +
                        "app with a publishable key and a payment session created by your server.",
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
                issueManagement {
                    system.set("GitHub")
                    url.set("https://github.com/Kemypay/kemypay-android/issues")
                }
            }
        }
    }
}
