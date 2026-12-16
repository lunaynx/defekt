plugins {
    id("module")
}

dependencies {
    compileOnly(libs.kotlin.compilerEmbeddable)
    api(projects.defektApi)
    implementation(projects.defektCore)
    implementation(projects.defektSuppressors)
    implementation(projects.defektUtils)
    runtimeOnly(projects.defektMetrics)
    runtimeOnly(projects.defektRules)

    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(projects.defektTest)
    testImplementation(projects.defektTestAssertj)
    testImplementation(libs.assertj.core)
}
