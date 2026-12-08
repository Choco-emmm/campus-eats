import java.io.File

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
}

/**
 * 生成本地静态分发目录：清单 latest.json、静态下载页 index.html、带版本号的 APK 与 Release 说明。
 * CI 用 `-PapkPath=... -PoutDir=...` 调用；本地可指向任意已构建 APK 复现同一产物。
 */
tasks.register<JavaExec>("generateDistribution") {
    group = "release"
    description = "Generate latest.json, index.html and versioned APK into a distribution directory."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.campuseats.release.MainKt")
    val rootDir = rootProject.projectDir
    fun resolved(propertyName: String, default: String): String {
        val raw = providers.gradleProperty(propertyName).getOrElse(default)
        val file = File(raw)
        return (if (file.isAbsolute) file else rootDir.resolve(raw)).path
    }
    args(
        "--version-properties", resolved("versionProperties", "app/version.properties"),
        "--changelog", resolved("changelog", "CHANGELOG.md"),
        "--site-page", resolved("sitePage", "release/site/index.html"),
        "--apk", resolved("apkPath", "app/build/outputs/apk/release/app-release.apk"),
        "--out", resolved("outDir", "build/release-dist"),
    )
}
