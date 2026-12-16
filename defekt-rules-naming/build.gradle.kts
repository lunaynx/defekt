plugins {
    id("module")
    id("generator")
}

dependencies {
    compileOnly(projects.defektApi)
    compileOnly(projects.defektFirUtils)

    testImplementation(projects.defektApi)
    testRuntimeOnly(projects.defektFirUtils)
    testImplementation(projects.defektTest)
    testImplementation(projects.defektTestAssertj)
    testImplementation(projects.defektTestUtils)
    testImplementation(libs.assertj.core)
    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(libs.kotlinx.coroutinesTest)
}

defektGeneratorConfig.addConfigToResources = false
