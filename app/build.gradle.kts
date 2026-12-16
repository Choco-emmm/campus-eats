import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.test.retry)
}

// 单源版本配置：版本号、版本名与 minSdk 只维护在 app/version.properties，
// 构建与清单生成器都从这里读，避免发版时两处漂移（ADR-0005）。
val versionConfigFile = file("version.properties")
val versionConfig = versionConfigFile.readLines()
    .map { it.trim() }
    .filter { it.isNotEmpty() && !it.startsWith("#") }
    .associate { line ->
        val separator = line.indexOf('=')
        require(separator > 0) { "app/version.properties 行格式应为 KEY=VALUE：$line" }
        line.substring(0, separator).trim() to line.substring(separator + 1).trim()
    }
val appVersionCode = versionConfig.getValue("VERSION_CODE").toInt()
val appVersionName = versionConfig.getValue("VERSION_NAME")
val appMinSdk = versionConfig.getValue("MIN_SDK").toInt()

// 更新源默认指向个人子域名静态清单；Gradle 属性或环境变量可覆盖，显式置空即关闭端内网络检查。
val defaultUpdateManifestUrl = "https://jinchi.choconote.cn/latest.json"
val updateManifestUrl = (
    providers.gradleProperty("campusEatsUpdateManifestUrl").orNull
        ?: System.getenv("CAMPUS_EATS_UPDATE_MANIFEST_URL")
        ?: defaultUpdateManifestUrl
    ).trim()

// Release 签名只在 CI Secrets 注入的环境变量存在时生效；
// 本地无 keystore / 密码时 release 回退 debug 签名，assembleDebug 与单元测试不受影响。
// 仓库本身不提交任何 keystore、密码或个人数据（ADR-0001 / ADR-0002）。
val signingStoreFile = System.getenv("CAMPUS_EATS_KEYSTORE_FILE")?.let { File(it) }
val signingStorePassword = System.getenv("CAMPUS_EATS_STORE_PASSWORD")
val signingKeyAlias = System.getenv("CAMPUS_EATS_KEY_ALIAS")
val signingKeyPassword = System.getenv("CAMPUS_EATS_KEY_PASSWORD")
val hasReleaseSigning = signingStoreFile?.exists() == true &&
    !signingStorePassword.isNullOrEmpty() &&
    !signingKeyAlias.isNullOrEmpty() &&
    !signingKeyPassword.isNullOrEmpty()

// 发版流水线设置该开关后，缺任一签名凭证直接失败，绝不静默产出 debug 签名包。
val requireReleaseSigning = System.getenv("CAMPUS_EATS_REQUIRE_RELEASE_SIGNING")
    ?.equals("true", ignoreCase = true) == true
if (requireReleaseSigning && !hasReleaseSigning) {
    throw GradleException(
        "Release 签名凭证不完整：需要 CAMPUS_EATS_KEYSTORE_FILE / CAMPUS_EATS_STORE_PASSWORD / " +
            "CAMPUS_EATS_KEY_ALIAS / CAMPUS_EATS_KEY_PASSWORD 四项齐全。",
    )
}

android {
    namespace = "com.campuseats"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.campuseats"
        minSdk = appMinSdk
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$updateManifestUrl\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = signingStoreFile
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            ndk {
                abiFilters += "arm64-v8a"
            }
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    sourceSets {
        // Room MigrationTestHelper 从 debug 测试 assets 读取导出的 schema JSON（仅 debug 打包）。
        getByName("debug").assets.srcDir("$projectDir/schemas")
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

// Robolectric Compose tests share one worker on CI. Keep non-UI failures visible on the first run.
tasks.withType<Test>().configureEach {
    maxParallelForks = 1
    retry {
        filter {
            includeClasses.addAll(
                "com.campuseats.*UiTest",
                "com.campuseats.capture.AiRuleEditAndWindowAdjust261Test",
                "com.campuseats.capture.HostedSummaryAndGate260Test",
                "com.campuseats.capture.IrregularSourceUpgrade262Test",
                "com.campuseats.ui.eat.DailyRecommendationHostIntegrationTest",
                "com.campuseats.ui.groupbuy.LeadConvertPrefillIntegrationTest",
                "com.campuseats.ui.groupbuy.StopClosureLeadUiIntegrationTest",
                "com.campuseats.ui.ModelSettingsScreenTest",
                "com.campuseats.ui.PickupPointsScreenTest",
                "com.campuseats.ui.TrackedItemsSectionDirectTest",
                "com.campuseats.ui.theme.CampusEatsThemeTest",
            )
        }
        maxRetries.set(1)
        maxFailures.set(5)
        failOnPassedAfterRetry.set(false)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.mlkit.text.recognition.chinese)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.androidx.test.ext.junit.ktx)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.room.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
