import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    id("org.jetbrains.dokka")
    kotlin("jvm")
}

dokka {
    dokkaPublications.configureEach {
        failOnWarning = true
    }
}

kotlin {
    // kotlin binary compatibility validation is experimental in kotlin 2.5
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation()
}
