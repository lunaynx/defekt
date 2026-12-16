plugins {
    id("module")
    id("public-api")
}

dependencies {
    compileOnly(projects.defektApi)
    compileOnly(libs.kotlin.compilerEmbeddable)
    api(libs.assertj.coreMinimum)

    testImplementation(projects.defektApi)
    testImplementation(projects.defektTest)
    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(libs.opentest4j)
}
