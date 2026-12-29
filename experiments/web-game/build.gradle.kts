plugins {
    // Same versions as gradle/libs.versions.toml.
    kotlin("multiplatform") version "2.2.21"
    kotlin("plugin.serialization") version "2.2.21"
}

repositories { mavenCentral() }

kotlin {
    js {
        browser()
        useEsModules()
        binaries.executable()
    }
    sourceSets {
        jsMain {
            // The rules, computer player and board shapes the apps use, compiled as they are.
            kotlin.srcDir("../../shared/src/commonMain/kotlin")
            dependencies { implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0") }
        }
    }
    compilerOptions { optIn.add("kotlin.js.ExperimentalJsExport") }
}
