import java.util.zip.ZipFile
import java.io.InputStream
import java.security.MessageDigest
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult

plugins {
    kotlin("jvm")
    id("org.jetbrains.compose")
    kotlin("plugin.compose")
}
kotlin.sourceSets.getByName("main").kotlin.srcDir("../archive/src/main/kotlin")
tasks.processResources {
    from("../app/src/main/res/drawable-nodpi") {
        into("covers")
        include("topic_*.webp")
        exclude("*_card.webp")
    }
    from("../app/src/main/assets/notices") {
        into("notices")
        include("Apache-2.0.txt","jsoup.txt","zstd-jni.txt","xz.txt")
    }
}
// Keep the validator and its XML dependencies out of the desktop distribution.
val epubValidator = configurations.create("epubValidator") {
    isCanBeConsumed = false
}
dependencies {
    epubValidator("org.w3c:epubcheck:5.4.0")
}
val guideFixtures = layout.buildDirectory.dir("epub-check")
val exportGuides = tasks.register<Test>("exportGuides") {
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter { includeTestsMatching("NotebookExportTest") }
    systemProperty("folio.guideFixtures", guideFixtures.get().asFile.absolutePath)
    systemProperty("user.home", temporaryDir.resolve("home").absolutePath)
    outputs.dir(guideFixtures)
}
val checkGuides = listOf("unicode", "large", "reviewed").map { sample ->
    tasks.register<JavaExec>("validate" + sample.replaceFirstChar { it.uppercase() } + "Epub") {
        dependsOn(exportGuides)
        classpath = epubValidator
        mainClass.set("com.adobe.epubcheck.tool.Checker")
        args(guideFixtures.get().file("$sample.epub").asFile.absolutePath, "--failonwarnings")
    }
}
// The Android picker test writes this synthetic notebook through DocumentsUI.
tasks.register<JavaExec>("validateAndroidGuide") {
    group = "verification"
    val guide = rootProject.layout.buildDirectory.file("android-guide.epub")
    inputs.file(guide)
    classpath = epubValidator
    mainClass.set("com.adobe.epubcheck.tool.Checker")
    args(guide.get().asFile.absolutePath, "--failonwarnings")
    doFirst {
        ZipFile(guide.get().asFile).use { zip ->
            val xml = zip.entries().asSequence().joinToString("\n") { entry ->
                zip.getInputStream(entry).bufferedReader().use { it.readText() }
            }
            for (expected in listOf("Ocean &amp; ice", "Climate atlas", "Sea ice reflects sunlight.")) {
                check(expected in xml) { "Missing selected content: $expected" }
            }
            for (privateText in listOf("Confidential", "#private", "private/", "Omitted page")) {
                check(privateText !in xml) { "Unselected or private content in EPUB" }
            }
        }
    }
}

tasks.register("validateEpub") {
    group = "verification"
    description = "Validate Folio notebook exports with EPUBCheck"
    dependsOn(checkGuides)
}

tasks.test {
    val liveReview = providers.environmentVariable("FOLIO_LIVE_REVIEW").orElse("0")
    inputs.property("liveReview", liveReview)
    if (liveReview.get() != "1") exclude("**/LiveRecoveryTest*")
    outputs.upToDateWhen { liveReview.get() != "1" }
    outputs.doNotCacheIf("Requires an interactive desktop") { liveReview.get() == "1" }
    val restoreBench = providers.environmentVariable("FOLIO_RESTORE_BENCH").orElse("0")
    inputs.property("restoreBenchmark", restoreBench)
    outputs.upToDateWhen { restoreBench.get() != "1" }
    systemProperty("user.home", temporaryDir.resolve("home").absolutePath)
    val fixtures = listOf("climate.zim","nopic15.zim","top.zim","catalog15.xml","gutenberg17.zim","map18.zim",
        "legacy-small.zim", "legacy-wikibooks_be_all_nopic_2017-02.zim",
        "legacy-wikipedia_en_climate_change_mini_2024-06.zim").map { rootProject.file("build/$it") }
    val replay = rootProject.file("build/catalog-replay20")
    inputs.files(rootProject.fileTree(replay) { include("*.xml") })
    inputs.files(fixtures.filter { it.isFile })
    val strict = providers.gradleProperty("requireArchives").orNull == "true"
    inputs.property("requireArchives", strict)
    doFirst {
        if (strict) check(replay.resolve("0.xml").isFile) { "Missing catalog replay. Run tools/test-archives.ps1 -Fetch" }
        if (strict) check(fixtures.all { it.isFile }) { "Missing archive fixtures: " + fixtures.filterNot { it.isFile }.joinToString() }
    }
}
tasks.register<JavaExec>("liveResume") {
    group = "verification"
    description = "Interrupt and resume pinned Gutenberg and Wikipedia ZIMs twice over HTTPS"
    dependsOn("testClasses")
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("LiveResume")
    args(temporaryDir.absolutePath)
}
tasks.register<JavaExec>("renderCovers") {
    dependsOn("classes")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("RenderCoversKt")
    args(rootProject.file("app/src/main/res/drawable-nodpi").absolutePath)
}
val arch=if(System.getProperty("os.arch") in listOf("aarch64","arm64")) "arm64" else "x86_64"
val os=System.getProperty("os.name").lowercase()
val host=(if(os.startsWith("windows"))"windows" else if(os.startsWith("mac"))"macosx" else "linux")+"-"+arch
// Ship only the driver for this distribution's OS. All driver Java classes live in the separate driver dependency.
val browserDrivers=configurations.create("browserDrivers"){ isTransitive=false }
val driverDirectory=when(os.substringBefore(" ")){
 "windows"->"win32_x64"
 "mac"->if(arch=="arm64") "mac-arm64" else "mac"
 else->if(arch=="arm64") "linux-arm64" else "linux"
}
val localBrowserDriver=tasks.register<Jar>("localBrowserDriver"){
    archiveBaseName.set("folio-driver-$driverDirectory")
    from({zipTree(browserDrivers.singleFile)}) {
        include("driver/$driverDirectory/**","META-INF/maven/**","META-INF/LICENSE*","META-INF/NOTICE*")
    }
}
// Repack only the verified Windows x64 variants. Keep upstream manifests, services,
// classes and notices, and reject signed archives rather than invalidating signatures.
val windowsLibraries = mutableMapOf<TaskProvider<Zip>, Pair<Configuration, String>>()
fun nativeLibrary(name: String, coordinate: String, keep: String) {
    if (host != "windows-x86_64") {
        dependencies.add("implementation", coordinate)
        return
    }
    val original = configurations.create("original$name") { isTransitive = false }
    dependencies.add(original.name, coordinate)
    val task = tasks.register<Zip>("windows$name") {
        archiveFileName.set("folio-$name-windows-x64.jar")
        destinationDirectory.set(layout.buildDirectory.dir("windows-libraries"))
        includeEmptyDirs = false
        duplicatesStrategy = DuplicatesStrategy.FAIL
        from({ zipTree(original.singleFile) }) {
            exclude { entry ->
                val path = entry.path
                check(!path.matches(Regex("(?i)META-INF/[^/]+[.](SF|RSA|DSA|EC)"))) {
                    "Cannot filter signed JAR: $coordinate"
                }
                path != keep && path.substringAfterLast('.') in setOf("dll", "so", "dylib", "jnilib")
            }
        }
    }
    windowsLibraries[task] = original to keep
    dependencies.add("implementation", files(task))
}
nativeLibrary("SQLite", "org.xerial:sqlite-jdbc:3.55.0.0", "org/sqlite/native/Windows/x86_64/sqlitejdbc.dll")
nativeLibrary("Zstd", "com.github.luben:zstd-jni:1.6.0-2", "win/amd64/libzstd-jni-1.6.0-2.dll")
dependencies {
    implementation("com.microsoft.playwright:playwright:1.66.0"){exclude(group="com.microsoft.playwright",module="driver-bundle")}
    add(browserDrivers.name,"com.microsoft.playwright:driver-bundle:1.66.0")
    runtimeOnly(files(localBrowserDriver))
    implementation("org.bytedeco:javacv:1.5.14"){isTransitive=false}
    implementation("org.bytedeco:javacpp:1.5.14")
    runtimeOnly("org.bytedeco:javacpp:1.5.14:$host")
    implementation("org.bytedeco:ffmpeg:8.1.2-1.5.14")
    runtimeOnly("org.bytedeco:ffmpeg:8.1.2-1.5.14:$host")
    implementation("com.google.zxing:core:3.5.4")
    implementation("org.apache.pdfbox:pdfbox:3.0.8")
    implementation("org.json:json:20250517")
    implementation("org.tukaani:xz:1.13")
    implementation("org.jsoup:jsoup:1.24.1")
    testImplementation(kotlin("test"))
    implementation(project(":shared"))
    implementation("org.jetbrains.compose.ui:ui:1.13.0")
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
    implementation("org.jetbrains.compose.material:material:1.13.0")
}
// Bind packaged JARs to resolved coordinates by content, including classifier artifacts.
val desktopRuntime = configurations.runtimeClasspath.get()
val desktopJar = tasks.jar
val pomQuery = dependencies.createArtifactResolutionQuery()
// Review-only metadata. Never add parent POMs to the runtime classpath.
val parentQuery = dependencies.createArtifactResolutionQuery()
val reviewParents = listOf(
    "org.apache.commons:commons-parent:102",
    "org.apache.pdfbox:pdfbox-parent:3.0.8",
    "org.apache:apache:38",
    "org.apache:apache:39",
    "com.google.zxing:zxing-parent:3.5.4",
    "com.microsoft.playwright:parent-pom:1.66.0",
    "org.bytedeco:javacpp-presets:1.5.14",
)
val provenance = tasks.register("desktopProvenance") {
    dependsOn(desktopRuntime, desktopJar)
    val report = layout.buildDirectory.dir("reports/provenance")
    outputs.dir(report)
    outputs.upToDateWhen { false }
    doLast {
        val folder = report.get().asFile.apply { mkdirs() }
        val artifacts = desktopRuntime.incoming.artifacts.artifacts
        val driver = browserDrivers.incoming.artifacts.artifacts.single().id.componentIdentifier
        val originals = windowsLibraries.entries.associate { (task, source) ->
            task.get().archiveFile.get().asFile to (source.first.incoming.artifacts.artifacts.single() to source.second)
        }
        val modules = (artifacts.map { it.id.componentIdentifier } + driver +
            originals.values.map { it.first.id.componentIdentifier })
            .filterIsInstance<ModuleComponentIdentifier>().distinct()
        val poms = pomQuery.forComponents(modules)
            .withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java)
            .execute().resolvedComponents.associate { result ->
                result.id to result.getArtifacts(MavenPomArtifact::class.java)
                    .filterIsInstance<ResolvedArtifactResult>().singleOrNull()?.file
            }
        fun digestStream(stream: InputStream): String {
            val sha = MessageDigest.getInstance("SHA-256")
            stream.buffered().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    sha.update(buffer, 0, n)
                }
            }
            return sha.digest().joinToString("") { "%02x".format(it) }
        }
        fun digest(file: File) = digestStream(file.inputStream())
        folder.resolve("windows-native.tsv").printWriter().use { out ->
            out.println("Coordinate\tOriginalSHA256\tPackagedSHA256\tNativeEntry\tNativeSHA256\tRemovedBytes")
            for ((filtered, source) in originals) {
                val (artifact, keep) = source
                ZipFile(artifact.file).use { original ->
                    ZipFile(filtered).use { packaged ->
                        val files = original.entries().asSequence().filterNot { it.isDirectory }.toList()
                        val removed = files.filter { it.name != keep && it.name.substringAfterLast('.') in
                            setOf("dll", "so", "dylib", "jnilib") }
                        val retained = files - removed.toSet()
                        check(retained.any { it.name == keep })
                        check(packaged.entries().asSequence().count { !it.isDirectory } == retained.size)
                        for (entry in retained) {
                            val other = requireNotNull(packaged.getEntry(entry.name))
                            check(digestStream(original.getInputStream(entry)) == digestStream(packaged.getInputStream(other)))
                        }
                        out.println(listOf(artifact.id.componentIdentifier.displayName, digest(artifact.file), digest(filtered),
                            keep, digestStream(original.getInputStream(original.getEntry(keep))),
                            removed.sumOf { it.size }).joinToString("\t"))
                    }
                }
            }
        }
        val skiko = artifacts.single { it.file.name.startsWith("skiko-awt-runtime-all-") }
        val cpu = if (arch == "arm64") arch else "x64"
        val native = when {
            os.startsWith("windows") -> "skiko-windows-$cpu.dll"
            os.startsWith("mac") -> "libskiko-macos-$cpu.dylib"
            else -> "libskiko-linux-$cpu.so"
        }
        ZipFile(skiko.file).use { zip ->
            folder.resolve("graphics.tsv").printWriter().use { out ->
                out.println("Entry\tSHA256")
                for (name in listOf("META-INF/MANIFEST.MF", native, "$native.sha256", "icudtl.dat")) {
                    val entry = requireNotNull(zip.getEntry(name)) { "Missing $name" }
                    if (name.endsWith(".dylib")) {
                        zip.getInputStream(entry).use { input ->
                            folder.resolve("original.dylib").outputStream().use { input.copyTo(it) }
                        }
                    }
                    out.println("$name\t" + digestStream(zip.getInputStream(entry)))
                }
            }
        }
        reviewParents.forEach {
            val (group, name, version) = it.split(':')
            parentQuery.forModule(group, name, version)
        }
        val parents = parentQuery.withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java)
            .execute().resolvedComponents.associate { result ->
                result.id.displayName to result.getArtifacts(MavenPomArtifact::class.java)
                    .filterIsInstance<ResolvedArtifactResult>().singleOrNull()?.file
            }
        folder.resolve("parents.tsv").printWriter().use { out ->
            out.println("Coordinate\tPom")
            for (coordinate in reviewParents) {
                val pom = parents[coordinate] ?: continue
                val filename = digest(pom) + ".pom"
                pom.copyTo(folder.resolve(filename), overwrite = true)
                out.println("$coordinate\t$filename")
            }
        }
        val driverJar = localBrowserDriver.get().archiveFile.get().asFile
        if (os.startsWith("mac")) {
            folder.resolve("originals.tsv").printWriter().use { out ->
                out.println("SHA256\tPath")
                for (file in artifacts.map { it.file } + desktopJar.get().archiveFile.get().asFile) {
                    out.println(digest(file) + "\t" + file.absolutePath)
                }
            }
        }
        val rows = artifacts.map { artifact ->
            val id = if (artifact.file == driverJar) driver else
                originals[artifact.file]?.first?.id?.componentIdentifier ?: artifact.id.componentIdentifier
            val pom = poms[id]
            val source = if (pom == null) "" else digest(pom) + ".pom"
            if (pom != null) pom.copyTo(folder.resolve(source), overwrite = true)
            listOf(digest(artifact.file), id.displayName, artifact.file.name, source)
        } + listOf(listOf(digest(desktopJar.get().archiveFile.get().asFile), "project :desktop", "desktop.jar", ""))
        folder.resolve("dependencies.tsv").printWriter().use { out ->
            out.println("SHA256\tCoordinate\tArtifact\tPom")
            rows.sortedBy { it.first() }.forEach { out.println(it.joinToString("\t")) }
        }
    }
}
tasks.matching { it.name == "createDistributable" }.configureEach { dependsOn(provenance) }

compose.desktop { application { mainClass = "MainKt"; nativeDistributions { packageName = "Folio"; packageVersion = "1.0.50"; modules("java.prefs","jdk.unsupported","jdk.crypto.ec","java.logging","java.xml","java.management","java.sql","java.net.http","jdk.zipfs","java.naming","java.instrument") } } }


