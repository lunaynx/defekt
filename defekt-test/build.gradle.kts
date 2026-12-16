plugins {
    id("module")
    id("public-api")
}

dependencies {
    compileOnly(libs.jetbrains.annotations)
    api(projects.defektApi)
    api(projects.defektTestUtils)

    testImplementation(libs.assertj.core)
}
