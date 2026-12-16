import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    id("module")
    id("public-api")
    id("java-test-fixtures")
    id("dev.drewhamilton.poko") version "0.23.2"
    id("com.github.gmazzo.buildconfig") version "6.1.2"
}

dependencies {
    api(projects.defektUtils)
    compileOnlyApi(libs.kotlin.compilerEmbeddable)

    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(libs.assertj.core)

    testFixturesApi(libs.kotlin.compilerEmbeddable)
}

buildConfig {
    packageName("dev.defekt.api.internal")
    buildConfigField("DEFEKT_VERSION", Versions.DEFEKT)
    buildConfigField("KOTLIN_IMPLEMENTATION_VERSION", libs.versions.kotlin.get())
}

val javaComponent = components["java"] as AdhocComponentWithVariants
listOf(configurations.testFixturesApiElements, configurations.testFixturesRuntimeElements).forEach { config ->
    config.configure {
        javaComponent.withVariantsFromConfiguration(this) {
            skip()
        }
    }
}

kotlin {
    // kotlin binary compatibility validation is experimental in kotlin 2.5
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {
        filters {
            exclude {
                byNames.add("dev.defekt.api.internal.**")
            }
        }
    }
}
