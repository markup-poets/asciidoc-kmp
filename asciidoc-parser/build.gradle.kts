import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.vanniktech.mavenPublish)
}

group = "org.markup-poet"
version = providers.gradleProperty("VERSION_NAME").get()

kotlin {
    jvmToolchain(17)
    jvm {
        // The parser has no dependencies, so it is published as Java 8 bytecode
        // for libraries that still support old JVMs. Kotest needs Java 11.
        compilations.configureEach {
            val bytecode = if (name == "main") JvmTarget.JVM_1_8 else JvmTarget.JVM_11
            compileTaskProvider.configure {
                compilerOptions {
                    jvmTarget.set(bytecode)
                }
            }
        }
    }
    android {
        namespace = "org.jetbrains.kotlinx.multiplatform.library.template"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        withJava() // enable java compilation support

        compilations.configureEach {
            compileTaskProvider.configure {
                compilerOptions {
                    jvmTarget.set(JvmTarget.JVM_11)
                }
            }
        }
    }
    iosArm64()
    iosSimulatorArm64()
    linuxX64()
    linuxArm64()
    macosArm64()
    mingwX64()
    js {
        browser()
        nodejs()
    }
    wasmJs {
        browser()
        nodejs()
    }

    sourceSets {
        commonMain.dependencies {
            //put your multiplatform dependencies here
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotest.framework.engine)
            implementation(libs.kotest.assertions.core)
            implementation(libs.kotest.property)
        }
    }
}

// --- TCK compatibility constant -------------------------------------------------------------
// Which official AsciiDoc TCK this build passes is part of the library, not of its version
// number: the TCK has no releases, only commits. The values come from the files that
// ./run-official-tck.sh checks against the real run, so they cannot drift from it.

abstract class GenerateTckCompatibility : DefaultTask() {
    @get:InputFile
    abstract val pinFile: RegularFileProperty

    @get:InputFile
    abstract val antoraFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val commit = pinFile.get().asFile.readText().trim()
        val antora = antoraFile.get().asFile.readLines()
        fun value(name: String): String =
            antora.firstNotNullOfOrNull { Regex("""^\s*$name:\s*'([^']*)'""").find(it)?.groupValues?.get(1) }
                ?: error("docs/antora.yml has no $name")
        check(value("tck-commit") == commit) { "docs/antora.yml tck-commit differs from tck-pin.txt" }
        val file = outputDir.get().asFile.resolve("org/markup/poet/asciidoc/TckCompatibility.kt")
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package org.markup.poet.asciidoc
            |
            |/**
            | * The official AsciiDoc TCK this version of the library was tested against.
            | *
            | * The TCK has no releases, so a version of it is a commit of
            | * https://gitlab.eclipse.org/eclipse/asciidoc-lang/asciidoc-tck.
            | * Generated at build time from the pin and the result that CI checks.
            | */
            |object TckCompatibility {
            |    /** The full hash of the TCK commit. */
            |    const val COMMIT: String = "$commit"
            |
            |    /** `git describe --tags` of that commit in the TCK repository. */
            |    const val VERSION: String = "${value("tck-version")}"
            |
            |    /** How many test cases the TCK has at that commit. */
            |    const val TOTAL: Int = ${value("tck-total").toInt()}
            |
            |    /** How many of them this library passes, with source locations compared. */
            |    const val PASSING: Int = ${value("tck-passing").toInt()}
            |}
            |
            """.trimMargin(),
        )
    }
}

val generateTckCompatibility = tasks.register<GenerateTckCompatibility>("generateTckCompatibility") {
    pinFile.set(rootProject.layout.projectDirectory.file("tck-quality-testing/official-tck/tck-pin.txt"))
    antoraFile.set(rootProject.layout.projectDirectory.file("docs/antora.yml"))
    outputDir.set(layout.buildDirectory.dir("generated/tckCompatibility/commonMain/kotlin"))
}

kotlin.sourceSets.commonMain {
    kotlin.srcDir(generateTckCompatibility.map { it.outputDir })
}

tasks.withType<Jar>().matching { it.name == "jvmJar" }.configureEach {
    val pin = rootProject.layout.projectDirectory.file("tck-quality-testing/official-tck/tck-pin.txt")
    manifest {
        attributes("AsciiDoc-TCK-Commit" to providers.fileContents(pin).asText.map { it.trim() })
    }
}
