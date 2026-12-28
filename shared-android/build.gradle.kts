import java.util.Properties

plugins {
    id("com.android.library")
    kotlin("android")
}

val local = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.bluestar714.denten.shared"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        // 自分用の設定。APK から取り出せるので、トークン入りの APK は人に渡さないこと。
        buildConfigField("String", "ODPT_TOKEN", "\"${local.getProperty("odpt.token", "")}\"")
        buildConfigField("String", "ODPT_UNTIL", "\"${local.getProperty("odpt.until", "")}\"")
    }
    buildFeatures { buildConfig = true }
    // personal/ があれば、よく使う駅と手入力の時刻表を取り込む(git 管理外)
    sourceSets["main"].assets.srcDir(rootProject.file("personal"))
    sourceSets["main"].assets.srcDir(rootProject.file("walkdata"))
}

kotlin { jvmToolchain(17) }

dependencies {
    api(project(":core"))
    api("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    api("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.android.gms:play-services-location:21.3.0")
}
