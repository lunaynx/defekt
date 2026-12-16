plugins {
    id("module")
    id("generator")
}

dependencies {
    compileOnly(projects.defektApi)
    compileOnly(projects.defektFirUtils)
    compileOnly(projects.defektMetrics)
    compileOnly(libs.kotlin.compilerEmbeddable)

    testImplementation(projects.defektApi)
    testImplementation(projects.defektFirUtils)
    testImplementation(projects.defektMetrics)
    testImplementation(projects.defektTest)
    testImplementation(projects.defektTestAssertj)
    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(libs.assertj.core)
}

defektGeneratorConfig.addConfigToResources = false
