plugins {
    id("module")
}

dependencies {
    compileOnly(libs.kotlin.compilerEmbeddable)
    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(libs.assertj.core)
}
