plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

tasks.register("verifyCampus") {
    group = "verification"
    description = "Run application and release tooling checks and build the debug APK."
    dependsOn(":app:testDebugUnitTest", ":release-tools:test", ":app:lintDebug", ":app:assembleDebug")
}
