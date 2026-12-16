plugins {
    id("module")
    id("generator")
}

dependencies {
    api(projects.defektApi)
    implementation(projects.defektFirUtils)
    compileOnly(libs.kotlin.compilerEmbeddable)

    testImplementation(projects.defektTest)
    testImplementation(projects.defektTestAssertj)
    testImplementation(projects.defektTestUtils)
    testImplementation(libs.assertj.core)
    testImplementation(libs.kotlin.compilerEmbeddable)
}

defektGeneratorConfig.addConfigToResources = false
