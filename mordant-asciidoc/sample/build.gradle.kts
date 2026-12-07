plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

// A small command-line sample; not published.
kotlin {
    jvmToolchain(17)
    jvm {
        @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
        mainRun {
            mainClass.set("org.markup.poet.mordant.asciidoc.sample.MainKt")
        }
    }

    sourceSets {
        jvmMain.dependencies {
            implementation(project(":mordant-asciidoc"))
        }
    }
}
