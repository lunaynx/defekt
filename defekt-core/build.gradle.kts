plugins {
    id("module")
}

dependencies {
    api(projects.defektApi)
    implementation(projects.defektUtils)
    implementation(libs.snakeyaml.engine)
    implementation(libs.kotlin.reflect)

    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(testFixtures(projects.defektApi))
    testImplementation(libs.assertj.core)
}
