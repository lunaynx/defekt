import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    id("module")
    id("public-api")
}

dependencies {
    api(libs.kotlin.compilerEmbeddable)

    testImplementation(libs.assertj.core)
}

kotlin {
    // kotlin binary compatibility validation is experimental in kotlin 2.5
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {
        filters {
            exclude {
                byNames.add("dev.defekt.test.utils.internal.**")
            }
        }
    }
}
