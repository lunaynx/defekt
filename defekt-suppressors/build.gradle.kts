plugins {
    id("module")
}

dependencies {
    api(projects.defektApi)
    implementation(projects.defektFirUtils)
    compileOnlyApi(libs.kotlin.compilerEmbeddable)

    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(testFixtures(projects.defektApi))
    testImplementation(testFixtures(projects.defektFirUtils))
    testImplementation(libs.assertj.core)
}
