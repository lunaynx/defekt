plugins {
    id("module")
    id("public-api")
    id("java-test-fixtures")
}

dependencies {
    api(projects.defektApi)
    compileOnlyApi(libs.kotlin.compilerEmbeddable)

    testFixturesApi(projects.defektApi)
    testFixturesApi(libs.kotlin.compilerEmbeddable)

    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(libs.assertj.core)
    testImplementation(testFixtures(projects.defektApi))
}

val javaComponent = components["java"] as AdhocComponentWithVariants
listOf(configurations.testFixturesApiElements, configurations.testFixturesRuntimeElements).forEach { config ->
    config.configure {
        javaComponent.withVariantsFromConfiguration(this) {
            skip()
        }
    }
}
