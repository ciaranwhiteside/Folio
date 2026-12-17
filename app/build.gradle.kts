import java.security.MessageDigest
import java.util.zip.ZipFile
import com.android.build.api.artifact.SingleArtifact

plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}
android {
    ndkVersion = "28.2.13676358"
    buildToolsVersion = "37.0.0"
    namespace = "io.folio.reader"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "io.folio.reader"
        minSdk = 26
        targetSdk = 37
        versionCode = 48
        versionName = "0.1.0-preview"
        testInstrumentationRunner = if (providers.gradleProperty("previewProbe").orNull == "true")
            "io.folio.reader.PreviewTransferProbe" else "androidx.test.runner.AndroidJUnitRunner"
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
    // Host-side archive fixtures need the JVM native binaries, separate from the Android AAR.
    testRuntimeOnly("com.github.luben:zstd-jni:1.6.0-2@jar")
    implementation("org.tukaani:xz:1.13")
    implementation("org.jsoup:jsoup:1.24.1")
    implementation(project(":shared"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("org.kiwix:libkiwix:2.7.0")
}
abstract class RuntimeVersions : DefaultTask() {
    @get:Input abstract val modules: ListProperty<String>
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction fun writeList() {
        val coordinates = modules.get()
        check(coordinates.isNotEmpty())
        val file = destination.file("notices/runtime.txt").get().asFile
        file.parentFile.mkdirs()
        file.writeText(buildString {
            appendLine("External Android dependencies before code shrinking. Each group lists the module and version.")
            for ((group, entries) in coordinates.groupBy { it.substringBefore(':') }) {
                appendLine()
                appendLine(group)
                for (entry in entries) appendLine("  " + entry.substringAfter(':').replace(':', ' '))
            }
        })
    }
}

androidComponents.onVariants { variant ->
    val dependencies = variant.runtimeConfiguration.incoming.artifactView {
        componentFilter { it is ModuleComponentIdentifier }
    }.artifacts.resolvedArtifacts
    val versions = tasks.register<RuntimeVersions>("${variant.name}RuntimeVersions") {
        modules.set(dependencies.map { artifacts ->
            artifacts.map { it.id.componentIdentifier.displayName }.distinct().sorted()
        })
    }
    variant.sources.assets!!.addGeneratedSourceDirectory(versions, RuntimeVersions::destination)
}

androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
val runtime = variant.runtimeConfiguration
val external = runtime.incoming.artifactView {
    componentFilter { it is ModuleComponentIdentifier }
}
val runtimeInventory = external.artifacts.resolvedArtifacts
val bundleFile = variant.artifacts.get(SingleArtifact.BUNDLE)
tasks.register("nativeInventory") {
    dependsOn("releaseInventory")
    val report = layout.buildDirectory.file("reports/native-inventory.tsv")
    inputs.files(external.files)
    inputs.file(bundleFile)
    outputs.file(report)
    outputs.upToDateWhen { false }
    doLast {
        fun ZipFile.digest(entry: java.util.zip.ZipEntry): String {
            val sha = MessageDigest.getInstance("SHA-256")
            getInputStream(entry).use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val size = input.read(buffer)
                    if (size < 0) break
                    sha.update(buffer, 0, size)
                }
            }
            return sha.digest().joinToString("") { "%02x".format(it) }
        }
        val origins = mutableMapOf<String, MutableList<Pair<String, String>>>()
        for (artifact in runtimeInventory.get()) {
            if (artifact.file.extension != "aar") continue
            ZipFile(artifact.file).use { aar ->
                for (entry in aar.entries()) {
                    if (!entry.name.startsWith("jni/") || !entry.name.endsWith(".so")) continue
                    origins.getOrPut(entry.name.removePrefix("jni/")) { mutableListOf() }
                        .add(artifact.id.componentIdentifier.displayName to aar.digest(entry))
                }
            }
        }
        val rows = sortedMapOf<String, String>()
        ZipFile(bundleFile.get().asFile).use { bundle ->
            for (entry in bundle.entries()) {
                if (!entry.name.endsWith(".so")) continue
                val key = entry.name.removePrefix("base/lib/")
                check(key !in rows) { "Duplicate native library: $key" }
                val source = origins[key]?.singleOrNull() ?: error("Missing or ambiguous AAR origin: $key")
                val hash = bundle.digest(entry)
                rows[key] = listOf(entry.name, source.first, source.second, hash,
                    if (source.second == hash) "identical" else "changed").joinToString("\t")
            }
        }
        check(rows.isNotEmpty()) { "No native libraries in release bundle" }
        report.get().asFile.writeText("path\tcomponent\taarEntrySha256\tbundleEntrySha256\tcomparison\n" +
            rows.values.joinToString("\n") + "\n")
        logger.lifecycle("Native inventory: ${rows.size} libraries, ${rows.values.count { it.endsWith("changed") }} changed")
    }
}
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
