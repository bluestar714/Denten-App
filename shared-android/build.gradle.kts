plugins {
    id("com.android.library")
    kotlin("android")
}

android {
    namespace = "com.bluestar714.denten.shared"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    // personal/ があれば、よく使う駅と手入力の時刻表を取り込む(git 管理外)。配布用の release には入れない
    sourceSets["debug"].assets.srcDir(rootProject.file("personal"))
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
