// The Acme Shop merchant server: creates payment sessions with the SECRET key and verifies webhooks.
// Run it: KEMYPAY_SECRET_KEY=sk_test_… KEMYPAY_WEBHOOK_SECRET=whsec_… ./gradlew :examples:server:run
plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("com.example.acme.MainKt")
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test"))
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}
