import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

// 配布用の署名鍵の置き場所(git 管理外)。無ければ署名せずにビルドする
val keys = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}.getProperty("signing.dir")?.let { file(it) }

android {
    namespace = "com.bluestar714.denten.mobile"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.bluestar714.denten"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    buildFeatures { compose = true }
    if (keys != null) {
        signingConfigs.create("release") {
            storeFile = keys.resolve("denten.p12")
            storePassword = keys.resolve("password.txt").readText()
            keyAlias = "denten"
            keyPassword = storePassword
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("release")
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":shared-android"))
    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
}
