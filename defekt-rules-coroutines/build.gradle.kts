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
    testImplementation(libs.assertj.core)
    testImplementation(libs.kotlin.compilerEmbeddable)
    testRuntimeOnly(libs.kotlinx.coroutinesTest)
    testCompileOnly(libs.jetbrains.annotations)
}

defektGeneratorConfig.addConfigToResources = false
