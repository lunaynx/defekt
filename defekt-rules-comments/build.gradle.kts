plugins {
    id("module")
    id("generator")
}

dependencies {
    compileOnly(projects.defektApi)
    compileOnly(projects.defektFirUtils)
    compileOnly(libs.kotlin.compilerEmbeddable)

    testImplementation(projects.defektApi)
    testImplementation(projects.defektFirUtils)
    testImplementation(projects.defektTest)
    testImplementation(projects.defektTestAssertj)
    testImplementation(libs.assertj.core)
    testImplementation(libs.kotlin.compilerEmbeddable)
    testCompileOnly(libs.jetbrains.annotations)
}

defektGeneratorConfig.addConfigToResources = false
