import java.security.MessageDigest

plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}
android {
    namespace = "io.folio.reader"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "io.folio.reader"
        minSdk = 26
        targetSdk = 37
        versionCode = 31
        versionName = "0.31.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    val releaseStore=providers.environmentVariable("FOLIO_KEYSTORE")
    if(releaseStore.isPresent) signingConfigs.create("production") {
        storeFile=file(releaseStore.get())
        storePassword=providers.environmentVariable("FOLIO_STORE_PASSWORD").get()
        keyAlias=providers.environmentVariable("FOLIO_KEY_ALIAS").get()
        keyPassword=providers.environmentVariable("FOLIO_KEY_PASSWORD").get()
    }
    buildTypes {
        release {
            if(releaseStore.isPresent) signingConfig=signingConfigs.getByName("production")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "keep.pro")
        }
        create("preview") {
            initWith(getByName("release"))
            providers.gradleProperty("qaAbi").orNull?.let { abi ->
                ndk { abiFilters.add(abi) }
            }
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    sourceSets.getByName("main").kotlin.srcDir("../archive/src/main/kotlin")
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation("com.google.zxing:core:3.5.4")
    implementation("androidx.work:work-runtime:2.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.1")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    implementation("com.github.luben:zstd-jni:1.6.0-2@aar")
    implementation("org.tukaani:xz:1.13")
    implementation("org.jsoup:jsoup:1.24.1")
    implementation(project(":shared"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("org.kiwix:libkiwix:2.7.0")
}
androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
val runtime = variant.runtimeConfiguration
val external = runtime.incoming.artifactView {
    componentFilter { it is ModuleComponentIdentifier }
}
val runtimeInventory = external.artifacts.resolvedArtifacts
tasks.register("releaseInventory") {
    val report = layout.buildDirectory.file("reports/release-inventory.tsv")
    val artifacts = runtimeInventory
    inputs.files(external.files)
    outputs.file(report)
    outputs.upToDateWhen { false }
    doLast {
        val rows = artifacts.get().map { artifact ->
            val hash = MessageDigest.getInstance("SHA-256")
            artifact.file.inputStream().buffered().use { input ->
                val buffer = ByteArray(65536)
                while(true) {
                    val n = input.read(buffer)
                    if(n < 0) break
                    hash.update(buffer, 0, n)
                }
            }
            listOf(artifact.id.componentIdentifier.displayName, artifact.file.name,
                hash.digest().joinToString("") { "%02x".format(it) }).joinToString("\t")
        }
        report.get().asFile.apply {
            parentFile.mkdirs()
            writeText("component\tfile\tsha256\n" + rows.sorted().joinToString("\n") + "\n")
        }
    }
}
}
