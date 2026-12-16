plugins {
    id("module")
    id("application")
}

application {
    mainClass = "dev.defekt.generator.Main"
}

dependencies {
    implementation(projects.defektApi)
    implementation(projects.defektUtils)
    implementation(libs.kotlin.compilerEmbeddable)

    testImplementation(libs.assertj.core)
    testCompileOnly(libs.jetbrains.annotations)
}
