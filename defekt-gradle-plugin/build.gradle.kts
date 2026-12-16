import org.gradle.plugin.compatibility.compatibility
import org.jetbrains.kotlin.buildtools.api.ExperimentalBuildToolsApi
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    id("module")
    id("public-api")
    id("java-gradle-plugin")
    id("com.gradle.plugin-publish") version "2.2.1"
    id("com.github.gmazzo.buildconfig") version "6.1.2"
}

group = "dev.defekt"
version = Versions.currentOrSnapshot()

buildConfig {
    packageName("dev.defekt.gradle.internal")
    buildConfigField("DEFEKT_VERSION", project.version.toString())
}

dokka {
    dokkaSourceSets.configureEach {
        apiVersion = "2.0"

        externalDocumentationLinks {
            create("gradle") {
                url("https://docs.gradle.org/current/javadoc/")
                packageListUrl("https://docs.gradle.org/current/javadoc/element-list")
            }
        }
    }

    dokkaPublications.html {
        suppressInheritedMembers = true
    }
}

val testKitRuntimeOnly = configurations.dependencyScope("testKitRuntimeOnly")
val testKitRuntimeClasspath = configurations.resolvable("testKitRuntimeClasspath") {
    extendsFrom(testKitRuntimeOnly.get())
}

kotlin {
    // pin BTA compiler 2.4.21 so the Gradle plugin emits Kotlin 2.0 metadata compatible with Gradle 8.x and 9.x
    @OptIn(ExperimentalBuildToolsApi::class, ExperimentalKotlinGradlePluginApi::class)
    compilerVersion = "2.4.21"

    compilerOptions {
        apiVersion = KotlinVersion.KOTLIN_2_0
        languageVersion = KotlinVersion.KOTLIN_2_0
        freeCompilerArgs.add("-Xwarning-level=DEPRECATED_LANGUAGE_VERSION:disabled")
    }
}

dependencies {
    compileOnly(kotlin("stdlib"))
    compileOnly(libs.kotlin.gradlePluginApi)
    implementation(libs.sarif4k) {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    }

    testImplementation(kotlin("stdlib"))
    testImplementation(libs.assertj.core)
    testImplementation(libs.kotlin.gradle.plugin)
    testImplementation(gradleTestKit())
    testRuntimeOnly(gradleKotlinDsl())

    testKitRuntimeOnly(libs.kotlin.gradle.plugin)
}

gradlePlugin {
    website = "https://github.com/lunaynx/defekt"
    vcsUrl = "https://github.com/lunaynx/defekt"
    plugins {
        register("dev.defekt") {
            displayName = "defekt - Kotlin compiler plugin for static code analysis"
            description = "Kotlin 2.5.0 compiler plugin integration for static code analysis"
            implementationClass = "dev.defekt.gradle.DefektGradlePlugin"
            tags = listOf("kotlin", "defekt", "compiler-plugin", "static-analysis", "linter")
            compatibility {
                features.configurationCache = true
            }
        }
    }
}

tasks {
    pluginUnderTestMetadata {
        pluginClasspath.from(testKitRuntimeClasspath)
    }

    validatePlugins {
        enableStricterValidation = true
    }
}

dependencyAnalysis {
    issues {
        all {
            onAny {
                severity("fail")
            }
        }
    }
    structure {
        bundle("junit-jupiter") {
            includeDependency("org.junit.jupiter:junit-jupiter")
            includeDependency("org.junit.jupiter:junit-jupiter-api")
            includeDependency("org.junit.jupiter:junit-jupiter-params")
        }
    }
}
