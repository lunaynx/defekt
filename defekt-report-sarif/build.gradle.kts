plugins {
    id("module")
}

dependencies {
    api(projects.defektApi)
    api(projects.defektCore)
    implementation(libs.sarif4k)

    testImplementation(testFixtures(projects.defektApi))
    testImplementation(libs.assertj.core)
}
