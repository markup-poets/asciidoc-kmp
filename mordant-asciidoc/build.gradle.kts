import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.vanniktech.mavenPublish)
}

group = "org.markup-poet"
version = providers.gradleProperty("VERSION_NAME").get()

kotlin {
    jvmToolchain(17)
    // The targets that both Mordant and asciidoc-parser publish.
    jvm {
        // Mordant and the parser are Java 8 bytecode, so this module is too.
        // Kotest needs Java 11.
        compilations.configureEach {
            val bytecode = if (name == "main") JvmTarget.JVM_1_8 else JvmTarget.JVM_11
            compileTaskProvider.configure {
                compilerOptions {
                    jvmTarget.set(bytecode)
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
            // Widget, Terminal and Theme are part of this module's API
            api(libs.mordant)
            implementation(project(":asciidoc-parser"))
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotest.assertions.core)
        }
    }
}
