plugins {
    id("module")
    id("generator")
}

dependencies {
    compileOnly(libs.kotlin.compilerEmbeddable)
    compileOnly(projects.defektApi)
    implementation(projects.defektFirUtils)

    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(projects.defektApi)
    testImplementation(projects.defektTest)
    testImplementation(projects.defektTestAssertj)
    testImplementation(projects.defektTestUtils)
    testImplementation(libs.assertj.core)
    testImplementation(libs.kotlinx.coroutinesTest)
}

defektGeneratorConfig.addConfigToResources = false
