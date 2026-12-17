plugins {
    id("com.android.application") version "9.5.3" apply false
    id("com.android.kotlin.multiplatform.library") version "9.5.3" apply false
    kotlin("multiplatform") version "2.5.0" apply false
    kotlin("jvm") version "2.5.0" apply false
    kotlin("plugin.compose") version "2.5.0" apply false
    id("org.jetbrains.compose") version "1.13.0" apply false
}

val ktfmt = configurations.create("ktfmt") {
    attributes.attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.SHADOWED))
}
dependencies { ktfmt("com.facebook:ktfmt:0.59") }
tasks.register<JavaExec>("formatKotlin") {
    classpath = ktfmt
    mainClass.set("com.facebook.ktfmt.cli.Main")
    args("--kotlinlang-style", "app/src", "shared/src", "desktop/src","archive/src","benchmark/src")
}

