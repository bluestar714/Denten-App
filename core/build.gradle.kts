import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

kotlin {
    jvmToolchain(17)
    jvm() // Android スマホと Wear OS
    val xcf = XCFramework("DentenCore") // iPhone と Apple Watch
    listOf(iosArm64(), iosSimulatorArm64(), watchosArm64(), watchosDeviceArm64(), watchosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "DentenCore"
            isStatic = true
            xcf.add(this)
        }
    }
    sourceSets {
        commonMain.dependencies { api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0") }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.withType<Test> {
    inputs.dir(rootProject.file("walkdata"))
    testLogging.showStandardStreams = true
}
