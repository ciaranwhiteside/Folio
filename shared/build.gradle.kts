plugins {
    kotlin("multiplatform")
    id("com.android.kotlin.multiplatform.library")
    kotlin("plugin.compose")
}
kotlin {
    android { namespace = "io.folio.shared"; compileSdk { version = release(37) { minorApiLevel = 1 } }; minSdk = 26 }
    jvm()
    if (providers.gradleProperty("folioIos").orNull == "true") {
        listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
            target.binaries.framework {
                baseName = "FolioShared"
                isStatic = true
            }
        }
    }
    sourceSets {
        commonMain.dependencies {
            api("org.jetbrains.compose.material3:material3:1.13.0")
            api("org.jetbrains.compose.material:material-icons-extended:1.7.3")
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

