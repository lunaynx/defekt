plugins {
    id("module")
    id("generator")
}

dependencies {
    compileOnly(libs.kotlin.compilerEmbeddable)
    api(projects.defektApi)
    implementation(projects.defektFirUtils)
    implementation(projects.defektMetrics)

    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(projects.defektTest)
    testImplementation(projects.defektTestAssertj)
    testImplementation(projects.defektTestUtils)
    testImplementation(libs.assertj.core)
    testCompileOnly(libs.jetbrains.annotations)
    testCompileOnly(libs.jsr305)
}

defektGeneratorConfig.addConfigToResources = false
